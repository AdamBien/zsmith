import static airhacks.zsmith.dreaming.Requirement.Rn.*;

import java.util.concurrent.CopyOnWriteArrayList;

import airhacks.zsmith.configuration.control.ZCfg;
import airhacks.zsmith.dreaming.Requirement;
import airhacks.zsmith.dreaming.boundary.Dreams;
import airhacks.zsmith.dreaming.control.Model;
import airhacks.zsmith.dreaming.entity.DreamReport;
import airhacks.zsmith.dreaming.entity.MemoryChange;
import airhacks.zsmith.episodicmemory.boundary.EpisodicMemoryStore;
import airhacks.zsmith.episodicmemory.entity.Episode;
import airhacks.zsmith.episodicmemory.entity.MemoryType;
import airhacks.zsmith.improvements.boundary.ImprovementLog;
import airhacks.zsmith.json.JSONArray;
import airhacks.zsmith.json.JSONObject;
import airhacks.zsmith.llm.entity.LLMResponse;
import airhacks.zsmith.transcripts.boundary.TranscriptLog;
import airhacks.zsmith.transcripts.entity.Transcript;

/// Traces dreaming spec R4.1, R4.2 — see src/main/java/airhacks/zsmith/dreaming/package-info.java
/// The fake model records the instructions and the material of every turn and gives a fixed answer.

record Turn(String instructions, String material) {}

static final List<Turn> TURNS = new CopyOnWriteArrayList<>();

static Model answering(String answer) {
    return (system, messages, tools, temperature, toolChoice) -> {
        TURNS.add(new Turn(system, messages.getJSONObject(0).getString("content")));
        var block = new JSONObject().put("type", "text").put("text", answer);
        return new LLMResponse(new JSONArray().put(block), "end_turn");
    };
}

static String label(Requirement.Rn req) {
    return req + " — " + req.statement();
}

static Path database(Path base) throws IOException {
    return Files.createTempDirectory(base, "agent").resolve("memory");
}

static void remember(Path database, String statement, MemoryType type, String time) {
    new EpisodicMemoryStore(database).store(new Episode(statement, time, type));
}

static void record(Path database, String runId, String conversation, String time) {
    new TranscriptLog(database).save(new Transcript(runId, "planner", "end_turn", 1, conversation, time));
}

static List<String> statements(List<Episode> memories) {
    return memories.stream().map(Episode::content).sorted().toList();
}

static List<Episode> candidateOf(Dreams dreams) {
    return new EpisodicMemoryStore(dreams.candidateRoot()).allEpisodes();
}

static void deleteRecursively(Path directory) throws IOException {
    try (var files = Files.walk(directory)) {
        files.sorted(Comparator.reverseOrder()).forEach(path -> path.toFile().delete());
    }
}

void main() throws IOException {
    ZCfg.loadBaseConfig("zsmith-test-" + ProcessHandle.current().pid());
    var base = Files.createTempDirectory("zunit-dreaming-shared");
    try {
        var database = database(base);
        remember(database, "the user prefers German", MemoryType.user, "2026-01-01T10:00:00Z");
        remember(database, "answer the user in German", MemoryType.user, "2026-01-02T10:00:00Z");
        remember(database, "uses zb to build", MemoryType.project, "2026-01-03T10:00:00Z");
        record(database, "run-1", "a conversation of some agent", "2026-01-04T10:00:00Z");
        var dreams = new Dreams(database, answering("""
                {"merge": [{"sources": ["m1", "m2"], "statement": "the user wants answers in German"}]}"""), 20);

        var report = dreams.dreamSharedMemory(null);

        var material = TURNS.getFirst().material();
        var candidate = candidateOf(dreams);
        assert report.scope() == DreamReport.Scope.shared && !material.contains("uses zb to build")
                && candidate.size() == 1 && candidate.getFirst().hasType(MemoryType.user)
                && candidate.getFirst().content().equals("the user wants answers in German")
                : "%s: expected one merged memory about the user, from the memories about the user alone, but got %s from %s"
                        .formatted(label(R4_1), candidate, material);
        assert !material.contains("a conversation of some agent") && report.runs().isEmpty()
                : "%s: expected no transcript read but got runs %s and material %s"
                        .formatted(label(R4_2), report.runs(), material);
    } finally {
        deleteRecursively(base);
    }
}
