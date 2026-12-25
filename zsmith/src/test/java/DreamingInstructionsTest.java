import static airhacks.zsmith.dreaming.Requirement.Rn.*;

import java.util.concurrent.CopyOnWriteArrayList;

import airhacks.zsmith.agent.entity.Harness;
import airhacks.zsmith.configuration.control.ZCfg;
import airhacks.zsmith.dreaming.Requirement;
import airhacks.zsmith.dreaming.boundary.Dreams;
import airhacks.zsmith.dreaming.control.Model;
import airhacks.zsmith.json.JSONArray;
import airhacks.zsmith.json.JSONObject;
import airhacks.zsmith.llm.entity.LLMResponse;
import airhacks.zsmith.transcripts.boundary.TranscriptLog;
import airhacks.zsmith.transcripts.entity.Rating;
import airhacks.zsmith.transcripts.entity.Transcript;

/// Traces dreaming spec R7.5, R7.6, R7.7 — see src/main/java/airhacks/zsmith/dreaming/package-info.java
/// The fake model records the material it was handed and proposes nothing.

static final List<String> MATERIAL = new CopyOnWriteArrayList<>();
static final Model RECORDING = (_, messages, _, _, _) -> {
    MATERIAL.add(messages.getJSONObject(0).getString("content"));
    return new LLMResponse(new JSONArray().put(new JSONObject().put("type", "text").put("text", "{}")), "end_turn");
};

/// Kept as the agent keeps them, so a renamed field shows here
static final Harness OLD = harness("Run the tests with Maven.");
static final Harness CURRENT = harness("Run the tests with \"zunit\".");
static final String NOT_KEPT = "0123456789abcdef";

/// `harnesses` are the ones run-1, run-2, … ran on, oldest first; a null `expectedPrompt` means that
/// no instructions may reach the model.
record Case(Requirement.Rn req, String description, List<String> harnesses, String expectedPrompt) {}

static Harness harness(String instructions) {
    return new Harness("1", "claude", "{\"model\":\"opus\"}", 100, instructions, "[{\"name\":\"echo\"}]", "# building");
}

static String label(Requirement.Rn req) {
    return req + " — " + req.statement();
}

static Transcript transcript(int run) {
    return new Transcript("run-" + run, "planner", "end_turn", 1, "conversation", "2026-01-0%dT10:00:00Z".formatted(run));
}

static JSONObject materialOf(Path database) {
    MATERIAL.clear();
    new Dreams(database, RECORDING, 20).dreamAgentMemory(null);
    return new JSONObject(MATERIAL.getFirst());
}

void main() throws IOException {
    ZCfg.loadBaseConfig("zsmith-test-" + ProcessHandle.current().pid());
    var base = Files.createTempDirectory("zunit-dreaming-instructions");
    try {
        handsOverTheLatestInstructions(base);
        handsOverHowEachRunEnded(Files.createTempDirectory(base, "agent"));
    } finally {
        deleteRecursively(base);
    }
}

void handsOverTheLatestInstructions(Path base) throws IOException {
    var cases = List.of(
            new Case(R7_5, "instructions that changed between two runs", List.of(OLD.id(), CURRENT.id()),
                    CURRENT.instructions()),
            new Case(R7_5, "a latest run whose harness is not known", List.of(OLD.id(), ""), OLD.instructions()),
            new Case(R7_5, "transcripts naming no harness", List.of("", ""), null),
            // older instructions would pass for the current ones
            new Case(R7_6, "a latest harness whose text is not kept", List.of(OLD.id(), NOT_KEPT), null));
    for (var c : cases) {
        var database = Files.createTempDirectory(base, "agent");
        var log = new TranscriptLog(database);
        List.of(OLD, CURRENT).forEach(harness -> log.saveHarness(harness.id(), harness.toFields()));
        for (var index = 0; index < c.harnesses().size(); index++) {
            log.save(transcript(index + 1).ranOn(c.harnesses().get(index)));
        }

        var material = materialOf(database);

        var expected = c.expectedPrompt() == null ? null : new JSONObject()
                .put("prompt", c.expectedPrompt()).put("tool", OLD.tools()).put("skill", OLD.skills());
        var instructions = material.optJSONObject("instructions");
        assert expected == null ? instructions == null : expected.similar(instructions)
                : "%s: %s: expected the instructions %s but got %s"
                        .formatted(label(c.req()), c.description(), expected, instructions);
        assert material.getJSONArray("transcripts").length() == 2 : "%s: %s: expected both transcripts but got %s"
                .formatted(label(c.req()), c.description(), material);
    }
}

void handsOverHowEachRunEnded(Path database) {
    var log = new TranscriptLog(database);
    log.save(transcript(1).rated(Rating.failed, "no such command"));
    log.save(new Transcript("run-2", "planner", "error", 1, "conversation", "2026-01-02T10:00:00Z"));

    var transcripts = materialOf(database).getJSONArray("transcripts");
    var unrated = transcripts.getJSONObject(0); // newest first
    var rated = transcripts.getJSONObject(1);
    assert "end_turn".equals(rated.optString("outcome")) && "failed".equals(rated.optString("rating"))
            && "no such command".equals(rated.optString("rating_reason"))
            : "%s: a run rated as failed: got %s".formatted(label(R7_7), rated);
    assert "error".equals(unrated.optString("outcome")) && !unrated.has("rating") && !unrated.has("rating_reason")
            : "%s: a run nobody rated: got %s".formatted(label(R7_7), unrated);
}

static void deleteRecursively(Path directory) throws IOException {
    try (var files = Files.walk(directory)) {
        files.sorted(Comparator.reverseOrder()).forEach(path -> path.toFile().delete());
    }
}
