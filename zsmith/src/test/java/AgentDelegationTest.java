import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import jdk.jfr.consumer.RecordedEvent;
import jdk.jfr.consumer.RecordingStream;

import airhacks.zsmith.json.JSONArray;
import airhacks.zsmith.json.JSONObject;

import airhacks.zsmith.agent.boundary.Agent;
import airhacks.zsmith.agent.control.SubAgentTool;
import airhacks.zsmith.agent.entity.AgentTurnEvent;
import airhacks.zsmith.agent.entity.SubAgentDispatchEvent;
import airhacks.zsmith.configuration.control.ZCfg;

/// Traces agent spec R8.1–R8.9 against a stubbed LLM endpoint —
/// see src/main/java/airhacks/zsmith/agent/package-info.java

record Dispatch(String runId, String childAgent, String mode, int depth, String outcome) {

    static Dispatch of(RecordedEvent event) {
        return new Dispatch(event.getString("runId"), event.getString("childAgent"), event.getString("mode"),
                event.getInt("depth"), event.getString("outcome"));
    }
}

record Turn(String agent, String runId, String parentRunId, int depth) {

    static Turn of(RecordedEvent event) {
        return new Turn(event.getString("agentName"), event.getString("runId"), event.getString("parentRunId"),
                event.getInt("depth"));
    }
}

/// One response per request, in order; a status other than 200 fails the call.
record Scripted(int status, String body) {
}

volatile List<Scripted> script = List.of();
AtomicInteger served = new AtomicInteger();

void main() throws Exception {
    var home = Files.createTempDirectory("zsmith-delegation");
    var originalHome = System.getProperty("user.home");
    System.setProperty("user.home", home.toString());
    var stub = HttpServer.create(new InetSocketAddress(0), 0);
    stub.createContext("/v1/messages", this::handle);
    stub.start();
    configureStubbedLLM(stub.getAddress().getPort());
    try {
        runsTheChildOneLevelDeeperAndReturnsItsReplies();
        refusesADelegationAtTheMaximumDepth();
        refusesADelegationWithoutATask();
        convertsAFailedChildConversationIntoAnErrorResult();
        returnsEverythingTheChildWrote();
        runsSequentiallyUntilTheFirstDelegationCompleted();
        emitsADispatchEventForEveryDelegation();
        recordsWhyAnUnfinishedChildEnded();
        aFailedChildHasNotCompletedItsFirstDelegation();
    } finally {
        stub.stop(0);
        System.setProperty("user.home", originalHome);
    }
}

void configureStubbedLLM(int port) {
    System.setProperty("llm.provider", "claude");
    System.setProperty("claude.model", "claude-opus-4-8");
    System.setProperty("claude.scheme", "http");
    System.setProperty("claude.host", "localhost");
    System.setProperty("claude.port", String.valueOf(port));
    System.setProperty("claude.path", "/v1/messages");
    System.setProperty("anthropic.api.key", "test-key");
    System.setProperty("anthropic.version", "2023-06-01");
    System.setProperty("tools.permissions.default", "allow");
}

void play(Scripted... responses) {
    this.script = List.of(responses);
    this.served.set(0);
}

void handle(HttpExchange exchange) throws IOException {
    exchange.getRequestBody().readAllBytes();
    var index = this.served.getAndIncrement();
    var current = this.script;
    var response = index < current.size() ? current.get(index) : text("script exhausted");
    var bytes = response.body().getBytes(StandardCharsets.UTF_8);
    exchange.getResponseHeaders().set("Content-Type", "application/json");
    exchange.sendResponseHeaders(response.status(), bytes.length);
    try (var out = exchange.getResponseBody()) {
        out.write(bytes);
    }
}

static Scripted text(String text) {
    return new Scripted(200, new JSONObject()
            .put("content", new JSONArray().put(new JSONObject().put("type", "text").put("text", text)))
            .put("stop_reason", "end_turn")
            .toString());
}

static Scripted textBesideToolUse(String text, String toolName, JSONObject input) {
    return new Scripted(200, new JSONObject()
            .put("content", new JSONArray()
                    .put(new JSONObject().put("type", "text").put("text", text))
                    .put(new JSONObject().put("type", "tool_use").put("id", "toolu_" + toolName)
                            .put("name", toolName).put("input", input)))
            .put("stop_reason", "tool_use")
            .toString());
}

static Scripted toolUse(String toolName, JSONObject input) {
    return new Scripted(200, new JSONObject()
            .put("content", new JSONArray()
                    .put(new JSONObject().put("type", "tool_use").put("id", "toolu_" + toolName)
                            .put("name", toolName).put("input", input)))
            .put("stop_reason", "tool_use")
            .toString());
}

static Scripted rejected() {
    return new Scripted(400, new JSONObject()
            .put("type", "error")
            .put("error", new JSONObject().put("type", "invalid_request_error").put("message", "rejected by stub"))
            .toString());
}

static Scripted stopped(String stopReason) {
    return new Scripted(200, new JSONObject()
            .put("content", new JSONArray().put(new JSONObject().put("type", "text").put("text", "half an")))
            .put("stop_reason", stopReason)
            .toString());
}

static JSONObject task(String task) {
    return new JSONObject().put("task", task);
}

/// The dispatch and turn events of one scenario, awaited rather than slept for.
final class Recorded implements AutoCloseable {

    final ConcurrentLinkedQueue<Dispatch> dispatches = new ConcurrentLinkedQueue<>();
    final ConcurrentLinkedQueue<Turn> turns = new ConcurrentLinkedQueue<>();
    final CountDownLatch expected;
    final RecordingStream stream = new RecordingStream();

    Recorded(int expectedEvents) throws Exception {
        this.expected = new CountDownLatch(expectedEvents);
        this.stream.enable(SubAgentDispatchEvent.NAME);
        this.stream.enable(AgentTurnEvent.NAME);
        this.stream.onEvent(SubAgentDispatchEvent.NAME, event -> {
            this.dispatches.add(Dispatch.of(event));
            this.expected.countDown();
        });
        this.stream.onEvent(AgentTurnEvent.NAME, event -> {
            this.turns.add(Turn.of(event));
            this.expected.countDown();
        });
        this.stream.startAsync();
        // events committed before the stream is running are never delivered
        Thread.sleep(1_000);
    }

    void awaitAll(String id) throws InterruptedException {
        if (!this.expected.await(15, TimeUnit.SECONDS))
            throw new AssertionError("%s — %d events still missing: dispatches=%s turns=%s"
                    .formatted(id, this.expected.getCount(), this.dispatches, this.turns));
    }

    @Override
    public void close() {
        this.stream.close();
    }
}

// R8.1 — When a delegation is requested, the BC shall run the child agent's conversation one
// level deeper under the delegating run and return the child's replies.
void runsTheChildOneLevelDeeperAndReturnsItsReplies() throws Exception {
    var child = new Agent("deeper-child", "prompt");
    var parent = new Agent("deeper-parent", "prompt").withSequentialSubAgent(child);
    play(toolUse("delegate_to_deeper-child", task("look into it")),
            text("child reply"),
            text("parent done"));

    try (var recorded = new Recorded(4)) {
        var answer = parent.chat("go");
        recorded.awaitAll("R8.1");

        var parentRun = recorded.turns.stream().filter(turn -> "deeper-parent".equals(turn.agent()))
                .findFirst().orElseThrow().runId();
        var childTurn = recorded.turns.stream().filter(turn -> "deeper-child".equals(turn.agent()))
                .findFirst().orElseThrow(() -> new AssertionError("R8.1 — the child never ran: " + recorded.turns));
        assert childTurn.depth() == 1 : "R8.1 — expected the child one level deeper but got: " + childTurn;
        assert parentRun.equals(childTurn.parentRunId())
                : "R8.1 — expected the child under run %s but got: %s".formatted(parentRun, childTurn);
        assert "parent done".equals(answer) : "R8.1 — expected the parent to finish but got: " + answer;
    }
    var replies = child.memory().messages().stream()
            .filter(message -> "assistant".equals(message.role()))
            .map(message -> message.text())
            .toList();
    assert List.of("child reply").equals(replies) : "R8.1 — expected the child's reply but got: " + replies;

    play(text("direct reply"));
    var returned = new SubAgentTool(new Agent("deeper-direct", "prompt"), false).execute(task("answer"));
    assert "direct reply".equals(returned) : "R8.1 — expected the child's replies returned but got: " + returned;
}

// R8.2 — If the delegating run is already at the configured maximum depth, then the BC shall
// refuse the delegation with an error result.
void refusesADelegationAtTheMaximumDepth() {
    play(text("must not be asked"));
    var tool = new SubAgentTool(new Agent("depth-child", "prompt"), "shallow", "test", 0);

    var result = tool.execute(task("anything"));

    assert result.startsWith("Error") && result.contains("depth")
            : "R8.2 — expected a depth error but got: " + result;
    assert this.served.get() == 0 : "R8.2 — a refused delegation must not run the child";
}

// R8.3 — If a delegation is requested without a task, then the BC shall refuse it with an error
// result naming the missing field.
void refusesADelegationWithoutATask() {
    play(text("must not be asked"));
    var tool = new SubAgentTool(new Agent("taskless-child", "prompt"), false);

    for (var input : List.of(new JSONObject(), new JSONObject().put("task", "  "),
            new JSONObject().put("prompt", "misnamed"))) {
        var result = tool.execute(input);
        assert result.startsWith("Error") && result.contains("'task'")
                : "R8.3 — expected an error naming 'task' for %s but got: %s".formatted(input, result);
    }
    assert this.served.get() == 0 : "R8.3 — a refused delegation must not run the child";
}

// R8.4 — If the child's conversation fails, then the BC shall convert the failure into an error
// result.
void convertsAFailedChildConversationIntoAnErrorResult() {
    play(rejected());
    var tool = new SubAgentTool(new Agent("failing-child", "prompt"), false);

    var result = tool.execute(task("fail"));

    assert result.startsWith("Error:") && result.contains("failing-child")
            : "R8.4 — expected the failure as an error result but got: " + result;
    assert !result.equals("script exhausted") : "R8.4 — the child must not have answered: " + result;

    // what the child wrote before it failed was paid for, it follows the failure
    play(textBesideToolUse("RESULT: 42", "probe", new JSONObject()), rejected());
    var halfway = new SubAgentTool(new Agent("halfway-child", "prompt")
            .withTool(airhacks.zsmith.tools.boundary.Tool.of("probe", "A no-op lookup.", _ -> "ok")), false)
            .execute(task("fail later"));
    assert halfway.startsWith("Error:") && halfway.endsWith("RESULT: 42")
            : "R8.4 — expected the failure followed by what was written but got: " + halfway;
}

// R8.5 — When a delegation completes, the BC shall return everything the child wrote during it,
// in order, closed by its answer where the answer is not already recorded.
void returnsEverythingTheChildWrote() {
    var child = new Agent("writing-child", "prompt").withMaxIterations(5)
            .withTool(airhacks.zsmith.tools.boundary.Tool.of("probe", "A no-op lookup.", _ -> "ok"));
    var tool = new SubAgentTool(child, false);
    play(textBesideToolUse("RESULT: 42", "probe", new JSONObject()),
            text("Done."));

    var result = tool.execute(task("compute"));

    assert "RESULT: 42\n\nDone.".equals(result)
            : "R8.5 — expected everything written, in order, but got: " + result;

    play(text("second closing"));
    var later = tool.execute(task("again"));
    assert "second closing".equals(later)
            : "R8.5 — expected the replies of the later delegation only but got: " + later;
}

// R8.6 — While a child agent has never completed a delegation in this installation, the BC shall
// run delegations to it sequentially, and once one has completed, the BC shall run them in
// parallel where the delegation permits it.
void runsSequentiallyUntilTheFirstDelegationCompleted() {
    var child = new Agent("first-run-child", "prompt");
    var tool = new SubAgentTool(child);
    var sequentialOnly = new SubAgentTool(child, false);

    assert !tool.parallel() : "R8.6 — expected a sequential first delegation";

    play(text("first done"));
    tool.execute(task("first"));

    assert tool.parallel() : "R8.6 — expected parallel delegations once one has completed";
    assert Files.exists(ZCfg.agentDirectory("first-run-child").resolve(".first_run_completed"))
            : "R8.6 — expected the completion remembered for this installation";
    assert !sequentialOnly.parallel() : "R8.6 — a delegation that does not permit it stays sequential";
}

// R8.7 — The BC shall emit an observable dispatch event for every delegation, carrying the
// delegating run, the child, the depth, the mode, and the outcome.
void emitsADispatchEventForEveryDelegation() throws Exception {
    var child = new Agent("observed-child", "prompt");
    var parent = new Agent("observed-parent", "prompt").withSequentialSubAgent(child);
    play(toolUse("delegate_to_observed-child", task("look into it")),
            text("child done"),
            toolUse("delegate_to_observed-child", new JSONObject()),
            text("parent done"));

    try (var recorded = new Recorded(6)) {
        parent.chat("go");
        recorded.awaitAll("R8.7");

        var parentRun = recorded.turns.stream().filter(turn -> "observed-parent".equals(turn.agent()))
                .findFirst().orElseThrow().runId();
        var dispatches = recorded.dispatches.stream()
                .sorted(java.util.Comparator.comparing(Dispatch::outcome).reversed())
                .toList();
        var expected = List.of(
                new Dispatch(parentRun, "observed-child", "sequential", 0, "success"),
                new Dispatch(parentRun, "observed-child", "sequential", 0, "missing_task"));
        assert expected.equals(dispatches)
                : "R8.7 — expected one dispatch per delegation %s but got: %s".formatted(expected, dispatches);
    }
}

// R8.8 — If the child's loop ends without a finished answer, then the BC shall record why it ended
// as the outcome of the dispatch.
void recordsWhyAnUnfinishedChildEnded() throws Exception {
    record Case(String outcome, Scripted answer) {}
    var cases = List.of(
            new Case("error", rejected()),
            new Case("max_iterations", toolUse("probe", new JSONObject())),
            new Case("max_tokens", stopped("max_tokens")),
            new Case("refusal", stopped("refusal")),
            new Case("success", text("done")));

    // one turn and one dispatch per case
    try (var recorded = new Recorded(2 * cases.size())) {
        for (var c : cases) {
            play(c.answer());
            var child = new Agent("ending-" + c.outcome(), "prompt").withMaxIterations(1)
                    .withTool(airhacks.zsmith.tools.boundary.Tool.of("probe", "A no-op lookup.", _ -> "ok"));
            new SubAgentTool(child, false).execute(task("end"));
        }
        recorded.awaitAll("R8.8");

        for (var c : cases) {
            var outcome = recorded.dispatches.stream()
                    .filter(dispatch -> dispatch.childAgent().equals("ending-" + c.outcome()))
                    .map(Dispatch::outcome)
                    .toList();
            assert List.of(c.outcome()).equals(outcome)
                    : "R8.8 — expected the outcome %s but got: %s".formatted(c.outcome(), outcome);
        }
    }
}

// R8.9 — If the child's conversation fails, then the BC shall not count the delegation as
// completed.
void aFailedChildHasNotCompletedItsFirstDelegation() {
    var tool = new SubAgentTool(new Agent("never-completed-child", "prompt"));

    play(rejected());
    tool.execute(task("fail"));

    assert !tool.parallel() : "R8.9 — a failed first delegation must leave the next one sequential";
}
