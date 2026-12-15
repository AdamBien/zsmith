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

/// Traces dreaming spec R5.1, R5.2, R5.3, R5.4, R5.5, R5.6 — see src/main/java/airhacks/zsmith/dreaming/package-info.java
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
    var base = Files.createTempDirectory("zunit-dreaming-report");
    try {
        var database = database(base);
        var none = new Dreams(database, answering("{}"), 20).reviewDream();
        assert none.isEmpty() : "%s: expected no report but got %s".formatted(label(R5_6), none);

        remember(database, "uses zb to build", MemoryType.project, "2026-01-01T10:00:00Z");
        remember(database, "the build tool is zb", MemoryType.project, "2026-01-02T10:00:00Z");
        remember(database, "the release is planned for March", MemoryType.project, "2026-01-03T10:00:00Z");
        remember(database, "the release moved to April", MemoryType.project, "2026-01-04T10:00:00Z");
        remember(database, "deploys by hand", MemoryType.project, "2026-01-05T10:00:00Z");
        record(database, "run-1", "first conversation", "2026-01-06T10:00:00Z");
        record(database, "run-2", "second conversation", "2026-01-07T10:00:00Z");
        var dreamt = new Dreams(database, answering("""
                {"merge": [{"sources": ["m1", "m2"], "statement": "the project builds with zb"}],
                 "supersede": [{"memory": "m3", "by_memory": "m4"}, {"memory": "m5", "by_run": "run-1"}],
                 "add": [{"statement": "the tests run with zunit", "type": "project", "run": "run-2"}],
                 "gaps": [{"artifact": "prompt", "observation": "does not say how to run the tests",
                           "trigger": "asked to run the tests", "runs": ["run-1", "run-2"]}]}"""), 20)
                .dreamAgentMemory(null);

        var reviewed = new Dreams(database, answering("{}"), 20).reviewDream();
        assert reviewed.isPresent() && reviewed.get().equals(dreamt)
                : "%s: expected the report of the waiting candidate store %s but got %s"
                        .formatted(label(R5_5), dreamt, reviewed);
        var report = reviewed.orElseThrow();

        var merged = report.changes(MemoryChange.Kind.merged);
        var superseded = report.changes(MemoryChange.Kind.superseded);
        var added = report.changes(MemoryChange.Kind.added);
        assert merged.size() == 1 && superseded.size() == 2 && added.size() == 1 && report.gapReports().size() == 1
                : "%s: expected 1 merged, 2 superseded, 1 added memory and 1 gap report but got %s and %s"
                        .formatted(label(R5_1), report.changes(), report.gapReports());
        assert merged.getFirst().sources().equals(List.of("uses zb to build", "the build tool is zb"))
                : "%s: expected the two source memories but got %s".formatted(label(R5_2), merged.getFirst().sources());
        var supersededBy = superseded.stream()
                .collect(Collectors.toMap(MemoryChange::statement, MemoryChange::supersededBy));
        assert supersededBy.equals(Map.of("the release is planned for March", "the release moved to April",
                "deploys by hand", "run run-1"))
                : "%s: expected the superseding memory and the superseding run but got %s"
                        .formatted(label(R5_3), supersededBy);
        assert "run-2".equals(added.getFirst().run())
                : "%s: expected run-2 but got %s".formatted(label(R5_4), added.getFirst().run());
    } finally {
        deleteRecursively(base);
    }
}
