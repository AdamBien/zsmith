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

/// Traces dreaming spec R8.1, R8.2, R8.3, R8.4, R8.5, R8.6 — see src/main/java/airhacks/zsmith/dreaming/package-info.java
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
    var base = Files.createTempDirectory("zunit-dreaming-adopt");
    try {
        var database = database(base);
        remember(database, "uses zb to build", MemoryType.project, "2026-01-01T10:00:00Z");
        remember(database, "the build tool is zb", MemoryType.project, "2026-01-02T10:00:00Z");
        remember(database, "the user prefers German", MemoryType.user, "2026-01-03T10:00:00Z");
        record(database, "run-1", "first conversation", "2026-01-04T10:00:00Z");
        record(database, "run-2", "second conversation", "2026-01-05T10:00:00Z");
        var dreams = new Dreams(database, answering("""
                {"merge": [{"sources": ["m1", "m2"], "statement": "the project builds with zb"}],
                 "add": [{"statement": "the tests run with zunit", "type": "project", "run": "run-1"}],
                 "gaps": [{"artifact": "prompt", "observation": "does not say how to run the tests",
                           "trigger": "asked to run the tests", "runs": ["run-1", "run-2"]}]}"""), 20);
        dreams.dreamAgentMemory(null);
        remember(database, "stored while the candidate waited", MemoryType.project, "2026-01-06T10:00:00Z");

        dreams.adoptDream();

        var adopted = statements(new EpisodicMemoryStore(database).allEpisodes());
        assert adopted.containsAll(List.of("the project builds with zb", "the tests run with zunit"))
                && !adopted.contains("uses zb to build") && !adopted.contains("the build tool is zb")
                : "%s: expected later sessions to read the candidate memories but got %s"
                        .formatted(label(R8_1), adopted);
        assert adopted.contains("the user prefers German") && adopted.size() == 4
                : "%s: expected the memory of the other scope kept and 4 memories in all but got %s"
                        .formatted(label(R8_1), adopted);

        List<Path> backups;
        try (var siblings = Files.list(database.getParent())) {
            backups = siblings.filter(path -> path.getFileName().toString().startsWith("memory.backup-")).toList();
        }
        assert backups.size() == 1 : "%s: expected one dated backup but got %s".formatted(label(R8_2), backups);
        var replaced = statements(new EpisodicMemoryStore(backups.getFirst()).allEpisodes());
        assert replaced.equals(List.of("stored while the candidate waited", "the build tool is zb",
                "the user prefers German", "uses zb to build"))
                : "%s: expected the replaced memory store in the backup but got %s".formatted(label(R8_2), replaced);

        assert adopted.contains("stored while the candidate waited")
                : "%s: expected the memory stored after the dream started but got %s".formatted(label(R8_3), adopted);

        var backlog = new ImprovementLog(database).all().stream().map(gap -> gap.observation()).toList();
        assert backlog.equals(List.of("does not say how to run the tests"))
                : "%s: expected the gap report in the improvements backlog but got %s".formatted(label(R8_4), backlog);

        TURNS.clear();
        var next = new Dreams(database, answering("{}"), 20).dreamAgentMemory(null);
        var material = TURNS.getFirst().material();
        assert next.runs().isEmpty() && !material.contains("first conversation")
                && !material.contains("second conversation")
                : "%s: expected both transcripts marked as read but the next dream read %s"
                        .formatted(label(R8_5), next.runs());

        IllegalStateException rejection = null;
        try {
            dreams.adoptDream();
        } catch (IllegalStateException e) {
            rejection = e;
        }
        assert rejection != null && !Files.exists(dreams.candidateRoot())
                : "%s: expected the adoption rejected while no candidate store waits".formatted(label(R8_6));
    } finally {
        deleteRecursively(base);
    }
}
