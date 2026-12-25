import java.nio.file.Files;
import java.nio.file.Path;

import jdk.jfr.Recording;

import airhacks.zsmith.agent.entity.AgentTurnEvent;
import airhacks.zsmith.claude.entity.ClaudeAPICallEvent;
import airhacks.zsmith.fm.entity.FmAPICallEvent;
import airhacks.zsmith.openai.entity.OpenAIAPICallEvent;
import airhacks.zsmith.telemetry.boundary.EventLog;
import airhacks.zsmith.telemetry.entity.RunReport;
import airhacks.zsmith.tools.entity.ToolInvocationEvent;

/// Traces telemetry spec R1.3, R1.4, R2.1, R2.4, R2.5, R2.8 and R2.9 — see
/// src/main/java/airhacks/zsmith/telemetry/package-info.java
///
/// Emits the events directly instead of driving an agent: these statements are about what the
/// fold does with an event, and routing them through a stubbed LLM would only add a way for the
/// test to fail for reasons the requirement says nothing about.

void main() throws Exception {
    var recording = Files.createTempFile("zsmith-folding", ".jfr");
    try {
        var reports = foldEmittedEvents(recording);
        excludesEventsWithoutARun(reports);
        foldsAbsentFieldsAsZero(reports);
        countsARefusedToolAsCallAndFailure(reports);
        countsARepeatAttemptAsRetry(reports);
        countsTheCallsOfEveryProvider(reports);
        keysAFailedCallByWhatWentWrong(reports);
        reportsWhyTheLastTurnStopped(reports);
    } finally {
        Files.deleteIfExists(recording);
    }
}

java.util.Map<String, RunReport> foldEmittedEvents(Path file) throws Exception {
    try (var recorded = new Recording()) {
        recorded.enable(ToolInvocationEvent.NAME);
        recorded.enable(ClaudeAPICallEvent.NAME);
        recorded.enable(OpenAIAPICallEvent.NAME);
        recorded.enable(FmAPICallEvent.NAME);
        recorded.enable(AgentTurnEvent.NAME);
        recorded.start();

        toolInvocation("", "orphan", "success", "");
        toolInvocation("r24", "detonate", "denied", "");
        claudeCall("r25", 2);
        openAICall("r14", 40, 7);
        fmCall("r21", 65, 3);
        failedCall("r28", 500, "IllegalStateException");
        failedCall("r28", 0, "HttpTimeoutException");
        turn("r29", "tool_use", false);
        turn("r29", "max_tokens", true);

        recorded.stop();
        recorded.dump(file);
    }
    return EventLog.replay(file);
}

// R1.3 — If an event carries no run identifier, then the BC shall exclude it from every report.
void excludesEventsWithoutARun(java.util.Map<String, RunReport> reports) {
    if (reports.containsKey(""))
        throw new AssertionError("R1.3 — an event outside any run must not open a report, got: " + reports.keySet());
    if (reports.size() != 6)
        throw new AssertionError("R1.3 — expected only the six identified runs but got: " + reports.keySet());
}

// R1.4 — If a recorded event omits a field a report draws on, then the BC shall fold that field
// as zero rather than fail the replay.
void foldsAbsentFieldsAsZero(java.util.Map<String, RunReport> reports) {
    // an OpenAI call event carries no cache counts at all — the fold reads them regardless
    var tokens = report(reports, "r14").tokens();
    if (tokens.input() != 40 || tokens.output() != 7)
        throw new AssertionError("R1.4 — the fields that are present must still fold, got: " + tokens);
    if (tokens.cacheRead() != 0 || tokens.cacheCreation() != 0)
        throw new AssertionError("R1.4 — absent fields must fold as zero, got: " + tokens);
}

// R2.4 — When a tool was refused before it ran, the BC shall count it as both a call and a
// failure.
void countsARefusedToolAsCallAndFailure(java.util.Map<String, RunReport> reports) {
    var report = report(reports, "r24");
    if (report.toolCalls() != 1)
        throw new AssertionError("R2.4 — a refused tool still spent a round trip, got: " + report.summary());
    if (report.toolFailures() != 1)
        throw new AssertionError("R2.4 — a refused tool is a failure, got: " + report.summary());
    // R2.3 keys it by the refusal outcome, since it never got as far as throwing
    if (!java.util.Map.of("denied", 1).equals(report.failures()))
        throw new AssertionError("R2.4 — expected the refusal outcome as the key, got: " + report.summary());
}

// R2.5 — When an API call was a repeat attempt, the BC shall count it as a retry.
void countsARepeatAttemptAsRetry(java.util.Map<String, RunReport> reports) {
    var report = report(reports, "r25");
    if (report.apiCalls() != 1)
        throw new AssertionError("R2.5 — a repeat attempt is still an API call, got: " + report.summary());
    if (report.retries() != 1)
        throw new AssertionError("R2.5 — expected the second attempt counted as a retry, got: " + report.summary());
}

// R2.1 — The BC shall report, per run, its counts of API calls, whichever model provider answered
// them.
void countsTheCallsOfEveryProvider(java.util.Map<String, RunReport> reports) {
    var report = report(reports, "r21");
    if (report.apiCalls() != 1 || report.tokens().input() != 65 || report.tokens().output() != 3)
        throw new AssertionError("R2.1 — a call to the on-device model counts like any other, got: " + report.summary());
}

// R2.8 — If an API call was answered with an error or not answered at all, then the BC shall count
// it as failed, keyed by the HTTP status where one arrived and by the failure type otherwise.
void keysAFailedCallByWhatWentWrong(java.util.Map<String, RunReport> reports) {
    var report = report(reports, "r28");
    if (!java.util.Map.of("http_500", 1, "HttpTimeoutException", 1).equals(report.apiFailures()))
        throw new AssertionError("R2.8 — expected the status and the failure type as keys, got: " + report.summary());
    if (report.apiCalls() != 2 || report.failedApiCalls() != 2)
        throw new AssertionError("R2.8 — a failed call is a call, got: " + report.summary());
    if (report(reports, "r14").failedApiCalls() != 0)
        throw new AssertionError("R2.8 — an answered call did not fail, got: " + report(reports, "r14").summary());
}

// R2.9 — The BC shall report why the model stopped on a run's terminal turn.
void reportsWhyTheLastTurnStopped(java.util.Map<String, RunReport> reports) {
    var report = report(reports, "r29");
    if (!"max_tokens".equals(report.stopReason()))
        throw new AssertionError("R2.9 — expected the stop reason of the terminal turn, got: " + report.stopReason());
}

RunReport report(java.util.Map<String, RunReport> reports, String runId) {
    var report = reports.get(runId);
    if (report == null)
        throw new AssertionError("expected a report for " + runId + " but got: " + reports.keySet());
    return report;
}

void toolInvocation(String runId, String toolName, String outcome, String errorType) {
    var event = new ToolInvocationEvent();
    event.begin();
    event.agentName = "folding-agent";
    event.runId = runId;
    event.iteration = 0;
    event.toolUseId = "toolu_" + toolName;
    event.toolName = toolName;
    event.outcome = outcome;
    event.errorType = errorType;
    event.resultSize = 0;
    event.commit();
}

void claudeCall(String runId, int attempt) {
    var event = new ClaudeAPICallEvent();
    event.begin();
    event.runId = runId;
    event.iteration = 0;
    event.model = "claude-opus-4-8";
    event.attempt = attempt;
    event.statusCode = 200;
    event.stopReason = "end_turn";
    event.inputTokens = 1;
    event.outputTokens = 1;
    event.cacheReadTokens = 0;
    event.cacheCreationTokens = 0;
    event.commit();
}

void openAICall(String runId, int inputTokens, int outputTokens) {
    var event = new OpenAIAPICallEvent();
    event.begin();
    event.runId = runId;
    event.iteration = 0;
    event.model = "gpt-test";
    event.statusCode = 200;
    event.stopReason = "stop";
    event.inputTokens = inputTokens;
    event.outputTokens = outputTokens;
    event.commit();
}

void fmCall(String runId, int inputTokens, int outputTokens) {
    var event = new FmAPICallEvent();
    event.begin();
    event.runId = runId;
    event.model = "system";
    event.statusCode = 200;
    event.stopReason = "end_turn";
    event.inputTokens = inputTokens;
    event.outputTokens = outputTokens;
    event.commit();
}

void failedCall(String runId, int statusCode, String errorType) {
    var event = new OpenAIAPICallEvent();
    event.begin();
    event.runId = runId;
    event.model = "gpt-test";
    event.statusCode = statusCode;
    event.errorType = errorType;
    event.commit();
}

void turn(String runId, String stopReason, boolean terminal) {
    var event = new AgentTurnEvent();
    event.begin();
    event.agentName = "folding-agent";
    event.runId = runId;
    event.stopReason = stopReason;
    event.terminal = terminal;
    event.commit();
}
