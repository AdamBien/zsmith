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

/// Traces dreaming spec R1.1, R1.2, R1.3, R1.4, R1.5, R1.6, R1.7, R1.8 — see src/main/java/airhacks/zsmith/dreaming/package-info.java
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

static final String MERGE_FIRST_TWO = """
        {"merge": [{"sources": ["m1", "m2"], "statement": "the project builds with zb"}]}""";

void main() throws IOException {
    ZCfg.loadBaseConfig("zsmith-test-" + ProcessHandle.current().pid());
    var base = Files.createTempDirectory("zunit-dreaming-agent");
    try {
        producesACandidateFromMemoriesAndTranscripts(database(base));
        leavesTheDreamtStoreUnchanged(database(base));
        readsTheNewestTranscriptsUpToTheLimit(database(base));
        dreamsFromMemoriesAloneWithoutTranscripts(database(base));
        reportsNothingToDream(database(base));
        reportsADreamThatChangesNothing(database(base));
        keepsMemoriesAboutTheUserOut(database(base));
        skipsAnUnreadableTranscript(database(base));
    } finally {
        deleteRecursively(base);
    }
}

void producesACandidateFromMemoriesAndTranscripts(Path database) {
    remember(database, "uses zb to build", MemoryType.project, "2026-01-01T10:00:00Z");
    remember(database, "the build tool is zb", MemoryType.project, "2026-01-02T10:00:00Z");
    record(database, "run-1", "user says the tests run with zunit", "2026-01-03T10:00:00Z");
    TURNS.clear();
    var dreams = new Dreams(database, answering("""
            {"merge": [{"sources": ["m1", "m2"], "statement": "the project builds with zb"}],
             "add": [{"statement": "the tests run with zunit", "type": "project", "run": "run-1"}]}"""), 20);

    var report = dreams.dreamAgentMemory(null);

    assert report.outcome() == DreamReport.Outcome.candidate
            : "%s: expected a candidate but the dream ended as %s".formatted(label(R1_1), report.outcome());
    var material = TURNS.getFirst().material();
    assert material.contains("uses zb to build") && material.contains("the build tool is zb")
            && material.contains("user says the tests run with zunit")
            : "%s: expected the memories and the transcript in the material but got %s".formatted(label(R1_1), material);
    var candidate = statements(candidateOf(dreams));
    assert candidate.equals(List.of("the project builds with zb", "the tests run with zunit"))
            : "%s: expected the merged and the added memory in the candidate store but got %s"
                    .formatted(label(R1_1), candidate);
}

void leavesTheDreamtStoreUnchanged(Path database) throws IOException {
    remember(database, "uses zb to build", MemoryType.project, "2026-01-01T10:00:00Z");
    remember(database, "the build tool is zb", MemoryType.project, "2026-01-02T10:00:00Z");
    var before = pagesOf(database.resolve("episodes"));

    new Dreams(database, answering(MERGE_FIRST_TWO), 20).dreamAgentMemory(null);

    var after = pagesOf(database.resolve("episodes"));
    assert before.equals(after) : "%s: expected the pages of the dreamt store unchanged but got %s instead of %s"
            .formatted(label(R1_2), after.keySet(), before.keySet());
}

static Map<String, String> pagesOf(Path table) throws IOException {
    var pages = new TreeMap<String, String>();
    try (var files = Files.list(table)) {
        for (var page : files.toList()) {
            pages.put(page.getFileName().toString(), Files.readString(page));
        }
    }
    return pages;
}

void readsTheNewestTranscriptsUpToTheLimit(Path database) {
    record(database, "run-old", "oldest conversation", "2026-01-01T10:00:00Z");
    record(database, "run-mid", "middle conversation", "2026-01-02T10:00:00Z");
    record(database, "run-new", "newest conversation", "2026-01-03T10:00:00Z");
    TURNS.clear();

    var report = new Dreams(database, answering("""
            {"add": [{"statement": "a fact", "type": "project", "run": "run-new"}]}"""), 2).dreamAgentMemory(null);

    var material = TURNS.getFirst().material();
    assert material.contains("newest conversation") && material.contains("middle conversation")
            && !material.contains("oldest conversation")
            : "%s: expected the 2 newest of 3 transcripts in the material but got %s".formatted(label(R1_3), material);
    assert report.runs().stream().sorted().toList().equals(List.of("run-mid", "run-new"))
            : "%s: expected the runs run-mid and run-new but got %s".formatted(label(R1_3), report.runs());
}

void dreamsFromMemoriesAloneWithoutTranscripts(Path database) {
    remember(database, "uses zb to build", MemoryType.project, "2026-01-01T10:00:00Z");
    remember(database, "the build tool is zb", MemoryType.project, "2026-01-02T10:00:00Z");
    var dreams = new Dreams(database, answering(MERGE_FIRST_TWO), 20);

    var report = dreams.dreamAgentMemory(null);

    assert report.hasCandidate() && report.runs().isEmpty()
            : "%s: expected a candidate from no run but got %s from %s"
                    .formatted(label(R1_4), report.outcome(), report.runs());
    assert statements(candidateOf(dreams)).equals(List.of("the project builds with zb"))
            : "%s: expected the merged memory but got %s".formatted(label(R1_4), statements(candidateOf(dreams)));
}

void reportsNothingToDream(Path database) {
    TURNS.clear();
    var dreams = new Dreams(database, answering(MERGE_FIRST_TWO), 20);

    var report = dreams.dreamAgentMemory(null);

    assert report.outcome() == DreamReport.Outcome.nothingToDream
            : "%s: expected nothing to dream but got %s".formatted(label(R1_5), report.outcome());
    assert dreams.reviewDream().isEmpty() && !Files.exists(dreams.candidateRoot())
            : "%s: expected no candidate store".formatted(label(R1_5));
    assert TURNS.isEmpty() : "%s: expected no turn of the model but got %s".formatted(label(R1_5), TURNS);
}

void reportsADreamThatChangesNothing(Path database) {
    remember(database, "uses zb to build", MemoryType.project, "2026-01-01T10:00:00Z");
    var dreams = new Dreams(database, answering("{}"), 20);

    var report = dreams.dreamAgentMemory(null);

    assert report.outcome() == DreamReport.Outcome.noChange
            : "%s: expected no change but got %s".formatted(label(R1_6), report.outcome());
    assert dreams.reviewDream().isEmpty() && !Files.exists(dreams.candidateRoot())
            : "%s: expected no candidate store".formatted(label(R1_6));
}

void keepsMemoriesAboutTheUserOut(Path database) {
    remember(database, "the user prefers German", MemoryType.user, "2026-01-01T10:00:00Z");
    remember(database, "uses zb to build", MemoryType.project, "2026-01-02T10:00:00Z");
    record(database, "run-1", "a conversation", "2026-01-03T10:00:00Z");
    TURNS.clear();
    var dreams = new Dreams(database, answering("""
            {"add": [{"statement": "the user lives in Munich", "type": "user", "run": "run-1"},
                     {"statement": "the tests run with zunit", "type": "project", "run": "run-1"}]}"""), 20);

    dreams.dreamAgentMemory(null);

    assert !TURNS.getFirst().material().contains("the user prefers German")
            : "%s: expected the memory about the user kept out of the material".formatted(label(R1_7));
    var aboutTheUser = candidateOf(dreams).stream().filter(memory -> memory.hasType(MemoryType.user)).toList();
    assert aboutTheUser.isEmpty()
            : "%s: expected no memory about the user in the candidate store but got %s"
                    .formatted(label(R1_7), aboutTheUser);
    assert statements(candidateOf(dreams)).equals(List.of("the tests run with zunit", "uses zb to build"))
            : "%s: expected the two project memories but got %s".formatted(label(R1_7), statements(candidateOf(dreams)));
}

void skipsAnUnreadableTranscript(Path database) throws IOException {
    record(database, "run-good", "a readable conversation", "2026-01-01T10:00:00Z");
    record(database, "run-bad", "a damaged conversation", "2026-01-02T10:00:00Z");
    Files.writeString(database.resolve("transcripts").resolve("run-bad.html"), "<html><body>truncated");

    var report = new Dreams(database, answering("""
            {"add": [{"statement": "a fact", "type": "project", "run": "run-good"}]}"""), 20).dreamAgentMemory(null);

    assert report.hasCandidate() && report.runs().equals(List.of("run-good"))
            : "%s: expected a candidate from run-good alone but got %s from %s"
                    .formatted(label(R1_8), report.outcome(), report.runs());
}
