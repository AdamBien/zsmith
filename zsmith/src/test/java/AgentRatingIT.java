import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import jdk.jfr.Recording;
import jdk.jfr.consumer.RecordingFile;

import airhacks.zsmith.agent.boundary.Agent;
import airhacks.zsmith.agent.entity.RatingEvent;
import airhacks.zsmith.configuration.control.ZCfg;
import airhacks.zsmith.json.JSONArray;
import airhacks.zsmith.json.JSONObject;
import airhacks.zsmith.transcripts.boundary.TranscriptLog;
import airhacks.zsmith.transcripts.entity.Rating;
import airhacks.zsmith.transcripts.entity.Transcript;

/// Traces agent spec R9.1, R9.2, R9.3, R9.4, R9.5 and R9.6 —
/// see src/main/java/airhacks/zsmith/agent/package-info.java

static final String FAILING = "rating-failing";
/// What a build prints: markup, line breaks and terminal colors
static final String REASON = "error: List<String> expected\n  \u001B[31mat line 7\u001B[0m & more";
static final String STORED_REASON = "error: List<String> expected\n  [31mat line 7[0m & more";

void main() throws Exception {
    var home = Files.createTempDirectory("zsmith-rating");
    System.setProperty("user.home", home.toString());

    var server = HttpServer.create(new InetSocketAddress(0), 0);
    server.createContext("/v1/messages", this::handle);
    server.start();
    configureStubbedLLM(server.getAddress().getPort());
    try {
        emitsARatingWithoutTranscripts(home);

        System.setProperty(TranscriptLog.ENABLED, "true");
        ZCfg.loadBaseConfig("zsmith");
        ratesTheLatestRunOnly();
        replacesAnEarlierRating();
        ratesThroughACopyOfTheAgent();
        ratesARunThatDied();
        rejectsARatingBeforeTheFirstRun();
        survivesARatingThatCannotBeStored();
    } finally {
        server.stop(0);
    }
}

// R9.1 — When a run is rated, the BC shall emit an observable rating event with the agent, the
// identifier of the agent's latest run, and whether that run succeeded.
void emitsARatingWithoutTranscripts(Path home) throws Exception {
    var file = home.resolve("rating.jfr");
    var agent = new Agent("events", "You are careful.");
    var runs = new ArrayList<String>();
    try (var recording = new Recording()) {
        recording.enable(RatingEvent.NAME);
        recording.start();
        for (var succeeded : List.of(true, false)) {
            agent.chat("hello");
            runs.add(agent.latestRun().get().runId());
            agent.rate(succeeded, REASON);
        }
        agent.chat("nobody judges this one");
        recording.stop();
        recording.dump(file);
    }
    var ratings = RecordingFile.readAllEvents(file).stream()
            .filter(event -> RatingEvent.NAME.equals(event.getEventType().getName()))
            .toList();
    assert ratings.size() == 2 : "R9.1 — two of three runs were rated, got " + ratings;
    assert !runs.get(0).equals(runs.get(1)) : "R9.1 — each chat is its own run";
    for (var index = 0; index < 2; index++) {
        var rating = ratings.get(index);
        assert "events".equals(rating.getString("agentName")) : "R9.1 — got " + rating;
        assert runs.get(index).equals(rating.getString("runId")) : "R9.1 — got " + rating;
        assert rating.getBoolean("succeeded") == (index == 0) : "R9.1 — got " + rating;
        assert !rating.toString().contains("List<String>") : "R9.2 — the reason reached the event: " + rating;
    }
    assert TranscriptLog.forAgent("events").runIds().isEmpty()
            : "R9.2 — nothing asked for transcripts, yet one was written";
}

// R9.2 — Where transcript storage is enabled, when a run is rated, the BC shall add the rating and
// its reason to that run's transcript.
// R9.4 — While a run is not rated, the BC shall keep its transcript without a rating.
void ratesTheLatestRunOnly() {
    var agent = new Agent("transcripts", "You are careful.");
    agent.chat("first <question>");
    var first = latest(agent);
    agent.chat("second & last \"question\"");
    var before = latest(agent);
    assert before.rating() == Rating.unrated : "R9.4 — got " + before.rating();

    agent.rate(false, REASON);

    var after = latest(agent);
    assert after.equals(before.rated(Rating.failed, STORED_REASON))
            : "R9.2 — only the rating may change, got " + after + " from " + before;
    var untouched = TranscriptLog.forAgent("transcripts").read(first.runId()).orElseThrow();
    assert untouched.equals(first) : "R9.4 — the earlier run was not rated, got " + untouched;
}

// R9.3 — When a run is rated again, the BC shall replace the earlier rating on the transcript.
void replacesAnEarlierRating() {
    var agent = new Agent("again", "You are careful.");
    agent.chat("hello");
    agent.rate(false, "looked wrong");
    agent.rate(true, null);
    var transcript = latest(agent);
    assert transcript.rating() == Rating.succeeded : "R9.3 — got " + transcript.rating();
    assert transcript.ratingReason().isEmpty() : "R9.3 — the old reason survived: " + transcript.ratingReason();
}

// R9.1 — the latest run is the agent's, whichever copy of it ran
void ratesThroughACopyOfTheAgent() {
    var agent = new Agent("copy", "You are careful.");
    agent.withMaxIterations(3).withSystemPrompt("Be brief.").chat("hello");
    agent.rate(true, "ok");
    assert latest(agent).rating() == Rating.succeeded : "R9.1 — got " + latest(agent).rating();
}

// R9.1 — a run that died is the latest run all the same, not the one before it
void ratesARunThatDied() {
    var agent = new Agent("died", "You are careful.");
    agent.chat("hello");
    var completed = latest(agent);
    agent.chat(FAILING);
    agent.rate(false, "no answer");
    assert !latest(agent).runId().equals(completed.runId()) : "R9.1 — the failed run is the latest";
    assert latest(agent).rating() == Rating.failed : "R9.1 — got " + latest(agent).rating();
}

// R9.5 — If a rating is requested before the agent's first run, then the BC shall reject the request.
void rejectsARatingBeforeTheFirstRun() {
    try {
        new Agent("never-ran", "You are careful.").rate(true, "ok");
    } catch (IllegalStateException e) {
        assert e.getMessage().contains("never-ran") : "R9.5 — got " + e.getMessage();
        return;
    }
    throw new AssertionError("R9.5 — there is no run to rate");
}

// R9.6 — If a rating cannot be stored, then the BC shall report the failure and return normally.
void survivesARatingThatCannotBeStored() throws IOException {
    var agent = new Agent("lost", "You are careful.");
    agent.chat("hello");
    var page = ZCfg.agentDatabase("lost").resolve("transcripts").resolve(agent.latestRun().get().runId() + ".html");
    Files.delete(page);
    agent.rate(true, "ok");
    assert !Files.exists(page) : "R9.6 — a rating alone is no transcript";

    agent.chat("hello again");
    var broken = ZCfg.agentDatabase("lost").resolve("transcripts").resolve(agent.latestRun().get().runId() + ".html");
    Files.writeString(broken, "<html>edited by hand");
    agent.rate(true, "ok");
    assert "<html>edited by hand".equals(Files.readString(broken)) : "R9.6 — an unreadable transcript was overwritten";
}

Transcript latest(Agent agent) {
    return TranscriptLog.forAgent(agent.name()).read(agent.latestRun().get().runId()).orElseThrow();
}

void handle(HttpExchange exchange) throws IOException {
    var request = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
    var status = request.contains(FAILING) ? 500 : 200;
    var content = new JSONArray().put(new JSONObject().put("type", "text").put("text", "done"));
    var bytes = new JSONObject().put("content", content).put("stop_reason", "end_turn").toString()
            .getBytes(StandardCharsets.UTF_8);
    exchange.sendResponseHeaders(status, bytes.length);
    try (var out = exchange.getResponseBody()) {
        out.write(bytes);
    }
}

void configureStubbedLLM(int port) {
    System.setProperty("llm.provider", "claude");
    System.setProperty("claude.scheme", "http");
    System.setProperty("claude.host", "localhost");
    System.setProperty("claude.port", String.valueOf(port));
    System.setProperty("claude.path", "/v1/messages");
    System.setProperty("anthropic.api.key", "test-key");
    System.setProperty("anthropic.version", "2023-06-01");
}
