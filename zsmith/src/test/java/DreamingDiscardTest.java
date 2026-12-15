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

/// Traces dreaming spec R9.1, R9.2, R9.3 — see src/main/java/airhacks/zsmith/dreaming/package-info.java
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
    var base = Files.createTempDirectory("zunit-dreaming-discard");
    try {
        var database = database(base);
        remember(database, "uses zb to build", MemoryType.project, "2026-01-01T10:00:00Z");
        record(database, "run-1", "first conversation", "2026-01-02T10:00:00Z");
        var answer = """
                {"add": [{"statement": "the tests run with zunit", "type": "project", "run": "run-1"}]}""";
        var dreams = new Dreams(database, answering(answer), 20);

        var nothing = dreams.discardDream();
        assert !nothing : "%s: expected the answer that nothing was discarded".formatted(label(R9_3));

        dreams.dreamAgentMemory(null);
        var discarded = dreams.discardDream();
        assert discarded && dreams.reviewDream().isEmpty() && !Files.exists(dreams.candidateRoot())
                : "%s: expected the candidate store and its dream report dropped".formatted(label(R9_1));
        var memories = statements(new EpisodicMemoryStore(database).allEpisodes());
        assert memories.equals(List.of("uses zb to build"))
                : "%s: expected the memory store untouched by the discard but got %s".formatted(label(R9_1), memories);

        TURNS.clear();
        var next = dreams.dreamAgentMemory(null);
        assert next.runs().equals(List.of("run-1")) && TURNS.getFirst().material().contains("first conversation")
                : "%s: expected the next dream to read run-1 again but it read %s".formatted(label(R9_2), next.runs());
    } finally {
        deleteRecursively(base);
    }
}
