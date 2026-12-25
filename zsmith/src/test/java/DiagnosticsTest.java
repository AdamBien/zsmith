import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import airhacks.zsmith.diagnostics.control.Diagnostics;
import airhacks.zsmith.diagnostics.entity.Call;
import airhacks.zsmith.diagnostics.entity.Finding;
import airhacks.zsmith.diagnostics.entity.Timeline;
import airhacks.zsmith.diagnostics.entity.ToolCall;
import airhacks.zsmith.telemetry.entity.RunReport;
import airhacks.zsmith.telemetry.entity.TokenUsage;

/// Traces diagnostics spec R1.2, R2.1–R2.12 — see
/// src/main/java/airhacks/zsmith/diagnostics/package-info.java
///
/// Drives the rules directly instead of through a recording: an expiry is a sixteen-minute gap
/// between two calls, and no test can wait for one. Handing the rules a timeline built by hand is
/// the only way to state R2.1 and R2.3 at all — that the recording carrying such a gap folds into
/// this shape is what RunDiagnosticsIT is for.

static final Instant NOON = Instant.parse("2026-08-26T12:00:00Z");

/// Long enough after the first call *ends* that the prefix cannot have survived — the gap is
/// measured from the previous call finishing, which is when the conversation actually went idle.
static final Instant AFTER_THE_CACHE_DIED = NOON.plusSeconds(2).plus(Duration.ofMinutes(16));

void main() {
    reportsAReCreatedPrefix();
    neverReportsAFirstCallAsExpired();
    reportsAnIdleGap();
    judgesTheGapByTheRecordedTtl();
    namesWhatFilledTheGap();
    reportsWhatEachToolCarried();
    ranksByWhatWasCarriedNotByResultSize();
    ignoresALargeResultNoTurnFollowed();
    ignoresALargeResultInAShortRun();
    reportsSerializedToolCalls();
    passesAHealthyRun();
    reportsRetriesAndFailures();
    reportsAnIncompleteRun();
    reportsADelegatedRunAgainstItself();
    reportsFailedCallsApartFromRetries();
    doesNotPassCallsNobodyRecorded();
    reportsAnUnfinishedAnswer();
}

// R2.1 — a call that read nothing from cache and wrote a significant prefix, and was not the
// run's first, is the prefix re-created at write price.
void reportsAReCreatedPrefix() {
    var findings = diagnose(
            timeline("parent", 0, calls(
                    call(0, NOON, 20_000, 0),
                    call(1, AFTER_THE_CACHE_DIED, 0, 68_789)),
                    List.of(), 0, 0),
            report("parent", 2, 2));
    var expiry = of("cache-expired", findings);
    if (expiry.severity() != Finding.Severity.WARNING)
        throw new AssertionError("R2.1 — a re-created prefix is avoidable cost: " + expiry);
    if (!expiry.evidence().contains("68789"))
        throw new AssertionError("R2.1 — the finding must carry what it cost (R1.3): " + expiry);
}

// R2.3 — a first call reads nothing from cache by definition; a sub-agent starting cold must not
// look like an expiry. This is the only rule separating the two.
void neverReportsAFirstCallAsExpired() {
    var findings = diagnose(
            timeline("child", 1, calls(
                    call(0, NOON, 0, 68_789),
                    call(1, NOON.plusSeconds(30), 1_349, 22_272)),
                    List.of(), 0, 0),
            report("child", 2, 2));
    if (findings.stream().anyMatch(finding -> "cache-expired".equals(finding.kind())))
        throw new AssertionError("R2.3 — a cold start is not an expiry: " + findings);
}

// R2.2 — the gap is the cause, and is reported even though R2.1 reports its effect.
void reportsAnIdleGap() {
    var findings = diagnose(
            timeline("parent", 0, calls(
                    call(0, NOON, 20_000, 0),
                    call(1, AFTER_THE_CACHE_DIED, 0, 68_789)),
                    List.of(), 0, 0),
            report("parent", 2, 2));
    var gap = of("idle-gap", findings);
    if (!gap.evidence().contains("16m 00s"))
        throw new AssertionError("R2.2 — the gap must be measured, not just named: " + gap);
    if (!gap.evidence().contains("idle"))
        throw new AssertionError("R2.2 — a gap no tool covers is the run doing nothing: " + gap);
}

// R2.9 — a run given an hour is not blocked too long after six minutes, and a verdict resting on
// the default time to live says so.
void judgesTheGapByTheRecordedTtl() {
    var sixMinutesLater = NOON.plusSeconds(2).plus(Duration.ofMinutes(6));
    var anHour = diagnose(
            timeline("parent", 0, calls(
                    call(0, NOON, 20_000, 0, Duration.ofHours(1)),
                    call(1, sixMinutesLater, 44_828, 5_364, Duration.ofHours(1))),
                    List.of(), 0, 0),
            report("parent", 2, 2));
    if (anHour.stream().anyMatch(finding -> "idle-gap".equals(finding.kind())))
        throw new AssertionError("R2.9 — six minutes is within an hour: " + anHour);

    var pastTheHour = diagnose(
            timeline("parent", 0, calls(
                    call(0, NOON, 20_000, 0, Duration.ofHours(1)),
                    call(1, NOON.plusSeconds(2).plus(Duration.ofMinutes(61)), 0, 68_789, Duration.ofHours(1))),
                    List.of(), 0, 0),
            report("parent", 2, 2));
    if (!of("idle-gap", pastTheHour).evidence().contains("cache TTL is 60m 00s"))
        throw new AssertionError("R2.9 — the recorded TTL must be the one reported: " + of("idle-gap", pastTheHour));

    var unrecorded = diagnose(
            timeline("parent", 0, calls(
                    call(0, NOON, 20_000, 0),
                    call(1, sixMinutesLater, 0, 68_789)),
                    List.of(), 0, 0),
            report("parent", 2, 2));
    if (!of("idle-gap", unrecorded).evidence().contains("assumed 5m 00s"))
        throw new AssertionError("R2.9 — a default standing in for a missing TTL must say so: " + of("idle-gap", unrecorded));
}

// R2.2 — a tool that ran the length of the gap names the cause: an unanswered question and a
// sub-agent still working are the same gap and not the same problem.
void namesWhatFilledTheGap() {
    var waiting = diagnose(
            timeline("parent", 0, calls(
                    call(0, NOON, 20_000, 0),
                    call(1, AFTER_THE_CACHE_DIED, 0, 68_789)),
                    List.of(toolCall(0, "user_question", 12, NOON.plusSeconds(2), 16 * 60)), 0, 0),
            report("parent", 2, 1));
    if (!of("idle-gap", waiting).evidence().contains("waiting on user_question"))
        throw new AssertionError("R2.2 — expected the blocking tool named: " + of("idle-gap", waiting));
    if (!of("cache-expired", waiting).evidence().contains("waiting on user_question"))
        throw new AssertionError("R2.2 — the expiry should name its cause too: " + of("cache-expired", waiting));

    // several tools in the window: the one that held it open is the one worth naming
    var longest = diagnose(
            timeline("parent", 0, calls(
                    call(0, NOON, 20_000, 0),
                    call(1, AFTER_THE_CACHE_DIED, 0, 68_789)),
                    List.of(toolCall(0, "read_any_file", 66_798, NOON.plusSeconds(2), 3),
                            toolCall(0, "user_question", 12, NOON.plusSeconds(6), 15 * 60)), 0, 0),
            report("parent", 2, 2));
    if (!of("idle-gap", longest).evidence().contains("waiting on user_question"))
        throw new AssertionError("R2.2 — the longest tool in the window wins: " + of("idle-gap", longest));
}

// R2.4 — what a tool cost is its bytes times the turns that carried them, summed per tool.
void reportsWhatEachToolCarried() {
    var findings = diagnose(
            timeline("parent", 0, calls(call(0, NOON, 10, 0)),
                    List.of(toolCall(0, "recall_memory", 54_998, NOON, 1),
                            toolCall(0, "recall_memory", 26_195, NOON, 1)), 0, 0),
            report("parent", 18, 2));
    var carried = of("context-carried", findings);
    // 54998*17 + 26195*17 = 1_380_281 bytes, 1347 KB
    if (!carried.summary().contains("recall_memory carried 1347 KB"))
        throw new AssertionError("R2.4 — expected both calls summed into one finding: " + carried);
    if (!carried.evidence().contains("2 calls totalling 81193 bytes"))
        throw new AssertionError("R2.4 — the evidence must show what it summed: " + carried);
    if (findings.stream().filter(finding -> "context-carried".equals(finding.kind())).count() != 1)
        throw new AssertionError("R2.4 — one tool is one finding, not one per call: " + findings);
}

// R2.4 — the largest single result is routinely not the largest cost, so the ranking is by carry.
void ranksByWhatWasCarriedNotByResultSize() {
    var findings = diagnose(
            timeline("parent", 0, calls(call(0, NOON, 10, 0)),
                    List.of(toolCall(0, "recall_memory", 54_998, NOON, 1),
                            toolCall(0, "recall_memory", 26_195, NOON, 1),
                            toolCall(3, "read_any_file", 66_798, NOON, 1)), 0, 0),
            report("parent", 18, 3));
    var carried = findings.stream().filter(finding -> "context-carried".equals(finding.kind())).toList();
    // read_any_file has the biggest single result (66798) but recall_memory carries more overall
    if (!carried.getFirst().summary().startsWith("recall_memory"))
        throw new AssertionError("R2.4 — the dearest tool comes first, not the biggest result: " + carried);
    if (!carried.getLast().summary().startsWith("read_any_file"))
        throw new AssertionError("R2.4 — expected read_any_file ranked second: " + carried);
}

// R2.4 — a result nothing followed was read once and carried nothing.
void ignoresALargeResultNoTurnFollowed() {
    var findings = diagnose(
            timeline("parent", 0, calls(call(0, NOON, 10, 0)),
                    List.of(toolCall(17, "read_any_file", 66_798, NOON, 1)), 0, 0),
            report("parent", 18, 1));
    if (findings.stream().anyMatch(finding -> "context-carried".equals(finding.kind())))
        throw new AssertionError("R2.4 — a result the final turn fetched is carried by nothing: " + findings);
}

// R2.4 — the same result is dear in a long run and cheap in a short one; the gate is on the carry.
void ignoresALargeResultInAShortRun() {
    var findings = diagnose(
            timeline("child", 1, calls(call(0, NOON, 10, 0)),
                    List.of(toolCall(0, "read_any_file", 66_798, NOON, 1)), 0, 0),
            report("child", 2, 1));
    if (findings.stream().anyMatch(finding -> "context-carried".equals(finding.kind())))
        throw new AssertionError("R2.4 — 65 KB carried by a two-turn run is not what costs: " + findings);
}

// R2.5 — tool calls per turn that asked for any, which is what a round trip costs. Counted per
// turn and never by how the tools were executed: concurrency is a property the tool declares, so
// a run using only sequential tools has serialized nothing.
void reportsSerializedToolCalls() {
    var serial = of("batching", diagnose(
            timeline("parent", 0, calls(call(0, NOON, 10, 0)), List.of(), 20, 18),
            report("parent", 18, 20)));
    if (serial.severity() != Finding.Severity.NOTE || !serial.evidence().contains("1.1 per round trip"))
        throw new AssertionError("R2.5 — one tool per turn is a round trip each: " + serial);

    var batched = of("batching", diagnose(
            timeline("child", 1, calls(call(0, NOON, 10, 0)), List.of(), 80, 9),
            report("child", 9, 80)));
    if (batched.severity() != Finding.Severity.PASS)
        throw new AssertionError("R2.5 — 80 tool calls over 9 turns is healthy: " + batched);

    // three tools asked for in one turn cost one round trip, whatever order they then ran in
    var oneTurn = of("batching", diagnose(
            timeline("parent", 0, calls(call(0, NOON, 10, 0)), List.of(), 9, 1),
            report("parent", 4, 9)));
    if (oneTurn.severity() != Finding.Severity.PASS)
        throw new AssertionError("R2.5 — tools sharing a turn are batched however they execute: " + oneTurn);
}

// R1.2 — a run that was checked and found healthy says so rather than saying nothing.
void passesAHealthyRun() {
    var findings = diagnose(
            timeline("parent", 0, calls(call(0, NOON, 10, 0)), List.of(), 0, 0),
            report("parent", 3, 2));
    if (findings.stream().noneMatch(finding -> finding.severity() == Finding.Severity.PASS))
        throw new AssertionError("R1.2 — a clean run must be distinguishable from an unchecked one: " + findings);
}

// R2.6 — retries and tool failures, keyed by what went wrong when there were any.
void reportsRetriesAndFailures() {
    var report = new RunReport("parent", "airhacksfm", 0, 4, 3, 2, Map.of("denied", 1, "IOException", 1),
            0, 4, 1, Map.of(), TokenUsage.NONE, true, "end_turn");
    var findings = diagnose(timeline("parent", 0, calls(call(0, NOON, 10, 0)), List.of(), 0, 0), report);
    if (of("retries", findings).severity() != Finding.Severity.WARNING)
        throw new AssertionError("R2.6 — a retried call is a warning: " + findings);
    var failures = of("tool-failures", findings);
    if (!failures.evidence().contains("denied") || !failures.evidence().contains("IOException"))
        throw new AssertionError("R2.6 — failures must be keyed by what went wrong: " + failures);
}

// R2.7 — a run that never reached a terminal turn.
void reportsAnIncompleteRun() {
    var report = new RunReport("parent", "airhacksfm", 0, 40, 0, 0, Map.of(), 0, 40, 0, Map.of(), TokenUsage.NONE, false, "");
    var findings = diagnose(timeline("parent", 0, calls(call(0, NOON, 10, 0)), List.of(), 0, 0), report);
    if (of("incomplete", findings).severity() != Finding.Severity.WARNING)
        throw new AssertionError("R2.7 — an unterminated run is a warning: " + findings);
}

// R2.8 — a delegated run's cost is reported against the child, never added to the parent.
void reportsADelegatedRunAgainstItself() {
    var child = timeline("child", 1, calls(call(0, NOON, 10, 0)), List.of(), 0, 0);
    var cost = of("subagent-cost", diagnose(child, report("child", 9, 0)));
    if (!"child".equals(cost.runId()))
        throw new AssertionError("R2.8 — the cost belongs to the run that spent it: " + cost);
    if (!cost.evidence().contains("parent"))
        throw new AssertionError("R2.8 — the finding must name who dispatched it: " + cost);

    var parent = timeline("parent", 0, calls(call(0, NOON, 10, 0)), List.of(), 0, 0);
    if (diagnose(parent, report("parent", 18, 0)).stream()
            .anyMatch(finding -> "subagent-cost".equals(finding.kind())))
        throw new AssertionError("R2.8 — a parent must not carry its children's cost");
}

// R2.10 — The BC shall report a run's failed API calls, keyed by what went wrong when there were
// any, apart from its retries.
void reportsFailedCallsApartFromRetries() {
    var report = new RunReport("parent", "airhacksfm", 0, 1, 0, 0, Map.of(), 0, 1, 0, Map.of("http_500", 1),
            TokenUsage.NONE, false, "");
    var findings = diagnose(timeline("parent", 0, calls(call(0, NOON, 0, 0)), List.of(), 0, 0), report);
    var failures = of("api-failures", findings);
    if (failures.severity() != Finding.Severity.WARNING || !failures.evidence().contains("http_500"))
        throw new AssertionError("R2.10 — a failed call is a warning naming what went wrong: " + failures);
    if (findings.stream().anyMatch(finding -> finding.severity() == Finding.Severity.PASS
            && finding.summary().contains("succeeded")))
        throw new AssertionError("R2.10 — no finding may claim that the calls succeeded: " + findings);

    var answered = of("api-failures", diagnose(
            timeline("parent", 0, calls(call(0, NOON, 10, 0)), List.of(), 0, 0), report("parent", 3, 2)));
    if (answered.severity() != Finding.Severity.PASS)
        throw new AssertionError("R2.10 — answered calls pass: " + answered);
}

// R2.11 — If the recording carries no API call of a run, then the BC shall say so rather than
// pass its API calls.
void doesNotPassCallsNobodyRecorded() {
    var report = new RunReport("parent", "airhacksfm", 0, 3, 0, 0, Map.of(), 0, 0, 0, Map.of(),
            TokenUsage.NONE, true, "end_turn");
    var unchecked = of("api-failures", diagnose(timeline("parent", 0, List.of(), List.of(), 0, 0), report));
    if (unchecked.severity() == Finding.Severity.PASS || !unchecked.evidence().contains("3 turns, 0 calls"))
        throw new AssertionError("R2.11 — calls nobody recorded were not checked: " + unchecked);
}

// R2.12 — If the last answer of a run was cut off or refused, then the BC shall report the run as
// truncated or refused.
void reportsAnUnfinishedAnswer() {
    record Case(String stopReason, String kind) {}
    for (var c : List.of(new Case("max_tokens", "truncated"),
            new Case("model_context_window_exceeded", "truncated"),
            new Case("refusal", "refused"))) {
        var finding = of(c.kind(), diagnose(oneCall(), endingWith(c.stopReason())));
        if (finding.severity() != Finding.Severity.WARNING || !finding.evidence().contains(c.stopReason()))
            throw new AssertionError("R2.12 — expected a warning naming %s but got: %s".formatted(c.stopReason(), finding));
    }
    if (diagnose(oneCall(), endingWith("end_turn")).stream()
            .anyMatch(finding -> List.of("truncated", "refused").contains(finding.kind())))
        throw new AssertionError("R2.12 — a finished answer is neither cut off nor refused");
}

Timeline oneCall() {
    return timeline("parent", 0, calls(call(0, NOON, 10, 0)), List.of(), 0, 0);
}

RunReport endingWith(String stopReason) {
    return new RunReport("parent", "airhacksfm", 0, 1, 0, 0, Map.of(), 0, 1, 0, Map.of(), TokenUsage.NONE, true,
            stopReason);
}

List<Finding> diagnose(Timeline timeline, RunReport report) {
    return Diagnostics.findings(Map.of(timeline.runId(), report), Map.of(timeline.runId(), timeline));
}

Finding of(String kind, List<Finding> findings) {
    return findings.stream()
            .filter(finding -> kind.equals(finding.kind()))
            .findFirst()
            .orElseThrow(() -> new AssertionError("expected a " + kind + " finding, got: " + findings));
}

Timeline timeline(String runId, int depth, List<Call> calls, List<ToolCall> toolCalls,
        int toolUses, int turnsWithTools) {
    return new Timeline(runId, runId + "-agent", depth == 0 ? "" : "parent", depth,
            calls, toolCalls, toolUses, turnsWithTools);
}

List<Call> calls(Call... calls) {
    return List.of(calls);
}

ToolCall toolCall(int iteration, String toolName, int resultSize, Instant started, int seconds) {
    return new ToolCall("run", started, started.plusSeconds(seconds), iteration, toolName, resultSize);
}

Call call(int iteration, Instant started, int cacheRead, int cacheCreation) {
    return new Call("run", started, started.plusSeconds(2), iteration, cacheRead, cacheCreation, Duration.ZERO);
}

Call call(int iteration, Instant started, int cacheRead, int cacheCreation, Duration cacheTtl) {
    return new Call("run", started, started.plusSeconds(2), iteration, cacheRead, cacheCreation, cacheTtl);
}

RunReport report(String runId, int turns, int toolCalls) {
    return new RunReport(runId, runId + "-agent", 0, turns, toolCalls, 0, Map.of(), 0, turns, 0, Map.of(),
            new TokenUsage(10, 20, 30, 40), true, "end_turn");
}
