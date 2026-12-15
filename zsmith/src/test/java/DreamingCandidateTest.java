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

/// Traces dreaming spec R6.1, R6.2, R6.3, R6.4, R6.5 — see src/main/java/airhacks/zsmith/dreaming/package-info.java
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

record Inapplicable(String description, String answer) {}

static final String FIRST = """
        {"merge": [{"sources": ["m1", "m2"], "statement": "first dream"}]}""";
static final String SECOND = """
        {"merge": [{"sources": ["m1", "m2"], "statement": "second dream"}]}""";

void main() throws IOException {
    ZCfg.loadBaseConfig("zsmith-test-" + ProcessHandle.current().pid());
    var base = Files.createTempDirectory("zunit-dreaming-candidate");
    try {
        replacesTheWaitingCandidate(seeded(base));
        producesNoCandidateWhenTheModelFails(seeded(base));
        var inapplicable = List.of(
                new Inapplicable("no JSON at all", "I merged the duplicates for you."),
                new Inapplicable("a memory that does not exist",
                        """
                        {"merge": [{"sources": ["m1", "m9"], "statement": "x"}]}"""),
                new Inapplicable("a merge of one source",
                        """
                        {"merge": [{"sources": ["m1"], "statement": "x"}]}"""),
                new Inapplicable("a merge across types",
                        """
                        {"merge": [{"sources": ["m1", "m3"], "statement": "x"}]}"""),
                new Inapplicable("a merge without a statement",
                        """
                        {"merge": [{"sources": ["m1", "m2"]}]}"""),
                new Inapplicable("a memory named by two changes",
                        """
                        {"merge": [{"sources": ["m1", "m2"], "statement": "x"}],
                         "supersede": [{"memory": "m1", "by_run": "run-1"}]}"""),
                new Inapplicable("a superseding run that was not read",
                        """
                        {"supersede": [{"memory": "m1", "by_run": "run-9"}]}"""),
                new Inapplicable("a memory superseding itself",
                        """
                        {"supersede": [{"memory": "m1", "by_memory": "m1"}]}"""),
                new Inapplicable("an added memory from a run that was not read",
                        """
                        {"add": [{"statement": "x", "type": "project", "run": "run-9"}]}"""),
                new Inapplicable("a gap report from a run that was not read",
                        """
                        {"gaps": [{"artifact": "prompt", "observation": "o", "trigger": "t", "runs": ["run-1", "run-9"]}]}"""));
        for (var c : inapplicable) {
            failsADreamWithAnInapplicableChange(c, seeded(base));
        }
        keepsAnEarlierCandidateWhenADreamFails(seeded(base));
    } finally {
        deleteRecursively(base);
    }
}

static Path seeded(Path base) throws IOException {
    var database = database(base);
    remember(database, "uses zb to build", MemoryType.project, "2026-01-01T10:00:00Z");
    remember(database, "the build tool is zb", MemoryType.project, "2026-01-02T10:00:00Z");
    remember(database, "the docs live at example.org/docs", MemoryType.reference, "2026-01-03T10:00:00Z");
    record(database, "run-1", "a conversation", "2026-01-04T10:00:00Z");
    return database;
}

void replacesTheWaitingCandidate(Path database) throws IOException {
    new Dreams(database, answering(FIRST), 20).dreamAgentMemory(null);
    var dreams = new Dreams(database, answering(SECOND), 20);
    dreams.dreamAgentMemory(null);

    var candidate = statements(candidateOf(dreams));
    assert candidate.contains("second dream") && !candidate.contains("first dream")
            : "%s: expected the candidate of the second dream alone but got %s".formatted(label(R6_2), candidate);
    List<String> beside;
    try (var siblings = Files.list(database.getParent())) {
        beside = siblings.map(path -> path.getFileName().toString()).sorted().toList();
    }
    assert beside.equals(List.of("memory", "memory.dream"))
            : "%s: expected one candidate store beside the memory store but got %s".formatted(label(R6_1), beside);
}

void producesNoCandidateWhenTheModelFails(Path database) {
    Model failing = (system, messages, tools, temperature, toolChoice) -> {
        throw new IllegalStateException("529 overloaded");
    };
    var dreams = new Dreams(database, failing, 20);
    IllegalStateException failure = null;
    try {
        dreams.dreamAgentMemory(null);
    } catch (IllegalStateException e) {
        failure = e;
    }
    assert failure != null && failure.getMessage().contains("529 overloaded")
            : "%s: expected the failure of the model reported but got %s".formatted(label(R6_3), failure);
    assert dreams.reviewDream().isEmpty() && !Files.exists(dreams.candidateRoot())
            : "%s: expected no candidate store".formatted(label(R6_3));
}

void failsADreamWithAnInapplicableChange(Inapplicable c, Path database) {
    var dreams = new Dreams(database, answering(c.answer()), 20);
    IllegalStateException failure = null;
    try {
        dreams.dreamAgentMemory(null);
    } catch (IllegalStateException e) {
        failure = e;
    }
    assert failure != null : "%s — %s: expected the dream to fail".formatted(label(R6_4), c.description());
    assert dreams.reviewDream().isEmpty() && !Files.exists(dreams.candidateRoot())
            : "%s — %s: expected no candidate store".formatted(label(R6_4), c.description());
}

void keepsAnEarlierCandidateWhenADreamFails(Path database) {
    new Dreams(database, answering(FIRST), 20).dreamAgentMemory(null);
    var dreams = new Dreams(database, answering("not an answer"), 20);
    var before = dreams.reviewDream();
    try {
        dreams.dreamAgentMemory(null);
        assert false : "%s: expected the second dream to fail".formatted(label(R6_5));
    } catch (IllegalStateException expected) {
    }
    assert before.isPresent() && before.equals(dreams.reviewDream())
            && statements(candidateOf(dreams)).contains("first dream")
            : "%s: expected the earlier candidate store unchanged but got %s"
                    .formatted(label(R6_5), statements(candidateOf(dreams)));
}
