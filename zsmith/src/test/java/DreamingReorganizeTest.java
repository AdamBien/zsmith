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

/// Traces dreaming spec R2.1, R2.2, R2.3, R2.4, R2.5, R3.1 — see src/main/java/airhacks/zsmith/dreaming/package-info.java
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
    var base = Files.createTempDirectory("zunit-dreaming-reorganize");
    try {
        reorganizes(database(base));
        handsSteeringInstructionsToTheModel(database(base));
    } finally {
        deleteRecursively(base);
    }
}

/// m1 and m2 state one fact, m4 supersedes m3, run-1 supersedes m5, m6 is left alone.
void reorganizes(Path database) {
    remember(database, "uses zb to build", MemoryType.project, "2026-01-01T10:00:00Z");
    remember(database, "the build tool is zb", MemoryType.project, "2026-01-02T10:00:00Z");
    remember(database, "the release is planned for March", MemoryType.project, "2026-01-03T10:00:00Z");
    remember(database, "the release moved to April", MemoryType.project, "2026-01-04T10:00:00Z");
    remember(database, "deploys by hand", MemoryType.project, "2026-01-05T10:00:00Z");
    remember(database, "the docs live at example.org/docs", MemoryType.reference, "2026-01-06T10:00:00Z");
    record(database, "run-1", "user says deployment is automated now and tests run with zunit", "2026-01-07T10:00:00Z");
    var dreams = new Dreams(database, answering("""
            {"merge": [{"sources": ["m1", "m2"], "statement": "the project builds with zb"}],
             "supersede": [{"memory": "m3", "by_memory": "m4"}, {"memory": "m5", "by_run": "run-1"}],
             "add": [{"statement": "the tests run with zunit", "type": "project", "run": "run-1"}]}"""), 20);

    var before = Instant.now();
    dreams.dreamAgentMemory(null);
    var after = Instant.now();
    var candidate = candidateOf(dreams);

    var merged = candidate.stream().filter(memory -> memory.content().equals("the project builds with zb")).toList();
    assert merged.size() == 1 && merged.getFirst().hasType(MemoryType.project)
            && statements(candidate).stream().noneMatch(List.of("uses zb to build", "the build tool is zb")::contains)
            : "%s: expected one merged project memory in place of its sources but got %s"
                    .formatted(label(R2_1), candidate);
    assert "2026-01-02T10:00:00Z".equals(merged.getFirst().timestamp())
            : "%s: expected the time of the most recent source but got %s"
                    .formatted(label(R2_2), merged.getFirst().timestamp());
    assert !statements(candidate).contains("the release is planned for March")
            && !statements(candidate).contains("deploys by hand")
            : "%s: expected both superseded memories left out but got %s".formatted(label(R2_3), statements(candidate));
    assert candidate.contains(new Episode("the release moved to April", "2026-01-04T10:00:00Z", MemoryType.project))
            && candidate.contains(
                    new Episode("the docs live at example.org/docs", "2026-01-06T10:00:00Z", MemoryType.reference))
            : "%s: expected the untouched memories with statement, type and time unchanged but got %s"
                    .formatted(label(R2_4), candidate);
    var added = candidate.stream().filter(memory -> memory.content().equals("the tests run with zunit")).toList();
    assert added.size() == 1 : "%s: expected the added memory but got %s".formatted(label(R2_5), candidate);
    var time = Instant.parse(added.getFirst().timestamp());
    assert !time.isBefore(before) && !time.isAfter(after)
            : "%s: expected the time of the dream between %s and %s but got %s"
                    .formatted(label(R2_5), before, after, time);
    assert candidate.size() == 4 : "%s: expected 4 memories in the candidate store but got %s"
            .formatted(label(R2_4), candidate);
}

void handsSteeringInstructionsToTheModel(Path database) {
    remember(database, "uses zb to build", MemoryType.project, "2026-01-01T10:00:00Z");
    TURNS.clear();
    var dreams = new Dreams(database, answering("{}"), 20);

    dreams.dreamAgentMemory("focus on build conventions");
    dreams.dreamAgentMemory(null);

    assert TURNS.getFirst().instructions().contains("focus on build conventions")
            : "%s: expected the steering instructions in what the model is told but got %s"
                    .formatted(label(R3_1), TURNS.getFirst().instructions());
    assert !TURNS.getLast().instructions().contains("Guidance")
            : "%s: expected no guidance where none is supplied but got %s"
                    .formatted(label(R3_1), TURNS.getLast().instructions());
}
