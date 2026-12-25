package airhacks.zsmith.diagnostics.control;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

import airhacks.zsmith.diagnostics.entity.Call;
import airhacks.zsmith.diagnostics.entity.Finding;
import airhacks.zsmith.diagnostics.entity.Timeline;
import airhacks.zsmith.telemetry.entity.RunReport;

/// Turns what a run cost into whether that was avoidable.
///
/// Every rule here is arithmetic over recorded fields, which is the whole design: the numbers that
/// matter — a prefix re-created after an idle stretch, a 65 KB tool result riding seventeen turns —
/// are sums and differences, and a model asked to find them in a log would be guessing at what it
/// could have counted. What a model is good for sits above this: reading the transcript to say why
/// a tool returned 55 KB when two sentences of it were used.
///
/// The rules are stated so that a healthy run says so. A report that only ever lists problems
/// cannot distinguish a clean run from one nobody checked.
public interface Diagnostics {

    /// The prompt cache's time to live where a call does not say what it asked for: the API's
    /// default. A run whose own calls are spaced further apart than its prefix lives pays to
    /// re-create what it could have read.
    Duration CACHE_TTL = Duration.ofMinutes(5);

    /// Below this, a re-created prefix is not worth anyone's attention — a few hundred tokens of
    /// cache writing is the ordinary cost of a conversation growing.
    int SIGNIFICANT_CACHE_CREATION = 4_096;

    /// Below this many bytes re-sent across a run, what a tool left in the conversation is not
    /// what is costing anything. Measured on the carry rather than on one result, because those
    /// rank differently: a 67 KB read in a two-turn run costs a fraction of three 27 KB recalls in
    /// an eighteen-turn one, and thresholding on the result would report the cheap one and hide
    /// the dear one.
    long CARRIED_BYTES = 128 * 1024;

    /// Below this many tool calls per turn, the model is asking for work one item at a time that
    /// it could have asked for together — and each extra turn is a whole round trip through the
    /// model, paid for by re-sending the entire conversation.
    double WELL_BATCHED = 1.5;

    /// Below this many tool calls there is nothing to say about batching: a single call cannot be
    /// batched with anything, and a handful spread over a conversation is a workflow rather than a
    /// missed opportunity.
    int BATCHABLE_TOOL_USES = 6;

    static List<Finding> findings(Map<String, RunReport> reports, Map<String, Timeline> timelines) {
        return timelines.values().stream()
                .sorted(Comparator.comparingInt(Timeline::depth).thenComparing(Timeline::runId))
                .flatMap(timeline -> forRun(timeline, reports.get(timeline.runId())).stream())
                .toList();
    }

    static List<Finding> forRun(Timeline timeline, RunReport report) {
        var findings = new ArrayList<Finding>();
        findings.addAll(cacheFindings(timeline));
        findings.addAll(carriedContext(timeline, report));
        batching(timeline).ifPresent(findings::add);
        if (report != null) {
            findings.add(apiFailures(timeline.runId(), report));
            findings.add(retries(timeline.runId(), report));
            findings.add(toolFailures(timeline.runId(), report));
            completeness(timeline.runId(), report).ifPresent(findings::add);
            unfinishedAnswer(timeline.runId(), report).ifPresent(findings::add);
        }
        delegation(timeline, report).ifPresent(findings::add);
        findings.sort(Comparator.comparing(Finding::severity));
        return findings;
    }

    /// The expiry rule and the idle rule are the same evidence read twice, and both are reported:
    /// the gap is what happened, the re-created prefix is what it cost. A run's *first* call reads
    /// nothing from cache by definition and is never evidence of either — which is the only thing
    /// separating a real expiry from the four sub-agents in a delegating run starting cold.
    static List<Finding> cacheFindings(Timeline timeline) {
        var findings = new ArrayList<Finding>();
        var calls = timeline.calls();
        for (var index = 1; index < calls.size(); index++) {
            var call = calls.get(index);
            var previous = calls.get(index - 1);
            var idle = call.since(previous);
            if (idle.compareTo(cacheTtl(previous)) > 0) {
                findings.add(Finding.note(timeline.runId(), "idle-gap",
                        "the run was blocked longer than the prompt cache lives",
                        "%s %s between turn %d and turn %d, cache TTL %s".formatted(
                                humanized(idle), blamed(timeline, previous, call),
                                previous.iteration(), call.iteration(),
                                cacheTtlEvidence(previous))));
            }
            if (expired(call)) {
                findings.add(Finding.warning(timeline.runId(), "cache-expired",
                        "the prefix was re-created at write price instead of read from cache",
                        "turn %d read 0 cached tokens and wrote %d after %s %s".formatted(
                                call.iteration(), call.cacheCreation(), humanized(idle),
                                blamed(timeline, previous, call))));
            }
        }
        return findings;
    }

    /// The gap is measured against the call before it, because that call wrote the prefix the
    /// next one hopes to read. A run given an hour is not blocked too long after six minutes.
    static Duration cacheTtl(Call previous) {
        return previous.knowsCacheTtl() ? previous.cacheTtl() : CACHE_TTL;
    }

    /// Says when the time to live is the default standing in for one the recording does not
    /// carry: a verdict resting on an assumption has to show it.
    static String cacheTtlEvidence(Call previous) {
        if (previous.knowsCacheTtl()) {
            return "is " + humanized(previous.cacheTtl());
        }
        return "assumed %s, the recording carries none".formatted(humanized(CACHE_TTL));
    }

    /// What held the window open, when the recording says. A tool that ran the length of the gap
    /// names the cause outright — a question nobody answered, or a sub-agent still working, which
    /// are the same gap and not at all the same problem. Falls back to the bare gap when no tool
    /// covers it, because then the run really was doing nothing.
    static String blamed(Timeline timeline, Call previous, Call call) {
        return timeline.blockedOn(previous.ended(), call.started())
                .map(tool -> "waiting on %s".formatted(tool.toolName()))
                .orElse("idle");
    }

    static boolean expired(Call call) {
        return call.readNothingFromCache() && call.cacheCreation() >= SIGNIFICANT_CACHE_CREATION;
    }

    /// Charged by what a tool left in the conversation over the rest of the run rather than by the
    /// size of any one result, since that is what actually leaves the machine: bytes multiplied by
    /// the turns that carry them, summed per tool and dearest first.
    static List<Finding> carriedContext(Timeline timeline, RunReport report) {
        var turns = report == null ? 0 : report.turns();
        return timeline.carried(turns).stream()
                .filter(carried -> carried.carriedBytes() >= CARRIED_BYTES)
                .map(carried -> Finding.note(timeline.runId(), "context-carried",
                        "%s carried %d KB through the run".formatted(
                                carried.toolName(), carried.carriedKilobytes()),
                        carried.describe()))
                .toList();
    }

    static Optional<Finding> batching(Timeline timeline) {
        if (timeline.toolUses() < BATCHABLE_TOOL_USES) {
            return Optional.empty();
        }
        // ROOT rather than the default: a finding is compared against another run's, and a
        // decimal separator that follows whoever is running the analyzer makes that harder.
        var evidence = String.format(Locale.ROOT, "%d tool calls over %d turns, %.1f per round trip",
                timeline.toolUses(), timeline.turnsWithTools(), timeline.toolsPerTurn());
        if (timeline.toolsPerTurn() >= WELL_BATCHED) {
            return Optional.of(Finding.pass(timeline.runId(), "batching",
                    "tool calls shared their turns rather than costing a round trip each", evidence));
        }
        return Optional.of(Finding.note(timeline.runId(), "batching",
                "tool calls were asked for one at a time, a round trip each", evidence));
    }

    /// A run without a single recorded call is not a run whose calls all worked. Either the
    /// recording has a hole or the run failed before its first call, so it does not pass.
    static Finding apiFailures(String runId, RunReport report) {
        if (report.apiCalls() == 0) {
            return Finding.note(runId, "api-failures", "the recording carries no API call of this run",
                    "%d turns, 0 calls".formatted(report.turns()));
        }
        if (report.failedApiCalls() == 0) {
            return Finding.pass(runId, "api-failures", "every API call was answered",
                    "%d calls".formatted(report.apiCalls()));
        }
        return Finding.warning(runId, "api-failures", "API calls failed",
                "%d of %d calls, by kind: %s".formatted(
                        report.failedApiCalls(), report.apiCalls(), report.apiFailures()));
    }

    static Finding retries(String runId, RunReport report) {
        if (report.retries() == 0) {
            return Finding.pass(runId, "retries", "no API call was repeated",
                    "%d calls, 0 retries".formatted(report.apiCalls()));
        }
        return Finding.warning(runId, "retries", "API calls were repeated",
                "%d retries across %d calls".formatted(report.retries(), report.apiCalls()));
    }

    static Finding toolFailures(String runId, RunReport report) {
        if (report.toolFailures() == 0) {
            return Finding.pass(runId, "tool-failures", "no tool failed or was refused",
                    "%d tool calls".formatted(report.toolCalls()));
        }
        return Finding.warning(runId, "tool-failures", "tools failed or were refused",
                "%d of %d tool calls, by kind: %s".formatted(
                        report.toolFailures(), report.toolCalls(), report.failures()));
    }

    static Optional<Finding> completeness(String runId, RunReport report) {
        if (!report.incomplete()) {
            return Optional.empty();
        }
        return Optional.of(Finding.warning(runId, "incomplete",
                "the run never reached a terminal turn",
                "%d turns, stopped without ending".formatted(report.turns())));
    }

    /// A run whose answer was cut off or refused reached its terminal turn like any other, so
    /// nothing but the stop reason tells it from a finished one.
    static Optional<Finding> unfinishedAnswer(String runId, RunReport report) {
        var evidence = "%d turns, the last one stopped with %s".formatted(report.turns(), report.stopReason());
        return switch (report.stopReason()) {
            case "max_tokens", "model_context_window_exceeded" -> Optional.of(
                    Finding.warning(runId, "truncated", "the answer was cut off", evidence));
            case "refusal" -> Optional.of(
                    Finding.warning(runId, "refused", "the model refused to answer", evidence));
            default -> Optional.empty();
        };
    }

    /// Reported on the child, never rolled into the parent: a delegated run is its own run, and
    /// adding its spend to the run that dispatched it would leave neither number the cost of
    /// anything.
    static Optional<Finding> delegation(Timeline timeline, RunReport report) {
        if (timeline.topLevel()) {
            return Optional.empty();
        }
        var tokens = report == null ? "" : " " + report.tokens();
        return Optional.of(Finding.note(timeline.runId(), "subagent-cost",
                "delegated to %s".formatted(timeline.agent()),
                "%s over %d turns%s, dispatched by %s".formatted(
                        humanized(timeline.span()), report == null ? 0 : report.turns(), tokens,
                        timeline.parentRunId())));
    }

    static String humanized(Duration duration) {
        var seconds = duration.toSeconds();
        if (seconds < 60) {
            return seconds + "s";
        }
        return "%dm %02ds".formatted(seconds / 60, seconds % 60);
    }
}
