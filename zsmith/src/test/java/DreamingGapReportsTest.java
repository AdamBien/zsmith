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

/// Traces dreaming spec R7.1, R7.2, R7.3 — see src/main/java/airhacks/zsmith/dreaming/package-info.java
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
    var base = Files.createTempDirectory("zunit-dreaming-gaps");
    try {
        var database = database(base);
        record(database, "run-1", "first conversation", "2026-01-01T10:00:00Z");
        record(database, "run-2", "second conversation", "2026-01-02T10:00:00Z");
        var dreams = new Dreams(database, answering("""
                {"gaps": [{"artifact": "prompt", "observation": "does not say how to run the tests",
                           "trigger": "asked to run the tests", "suggestion": "name zunit", "runs": ["run-1", "run-2"]},
                          {"artifact": "tool", "name": "fetch_url", "observation": "seen once only",
                           "trigger": "a redirect", "runs": ["run-2"]},
                          {"artifact": "build tool", "observation": "filed under no kind of instruction",
                           "trigger": "asked to build", "runs": ["run-1", "run-2"]}]}"""), 20);

        var report = dreams.dreamAgentMemory(null);

        var observations = report.gapReports().stream().map(gap -> gap.observation()).toList();
        assert observations.equals(List.of("does not say how to run the tests"))
                : "%s: expected the gap report for the mistake seen in 2 runs and filed under a known artifact alone but got %s"
                        .formatted(label(R7_1), observations);
        assert dreams.reviewDream().orElseThrow().gapReports().equals(report.gapReports())
                : "%s: expected the gap report kept with the candidate store".formatted(label(R7_1));
        var runs = dreams.reviewDream().orElseThrow().gapReports().getFirst().runs();
        assert runs.equals(List.of("run-1", "run-2"))
                : "%s: expected both runs named in the gap report but got %s".formatted(label(R7_3), runs);
        var backlog = new ImprovementLog(database).all();
        assert backlog.isEmpty()
                : "%s: expected an empty improvements backlog before adoption but got %s"
                        .formatted(label(R7_2), backlog);
    } finally {
        deleteRecursively(base);
    }
}
