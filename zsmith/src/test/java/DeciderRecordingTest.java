import static airhacks.zsmith.decider.Requirement.Rn.*;

import jdk.jfr.consumer.RecordedEvent;
import jdk.jfr.consumer.RecordingStream;

import airhacks.zsmith.configuration.control.ZCfg;
import airhacks.zsmith.correlation.control.Correlations;
import airhacks.zsmith.correlation.entity.Correlation;
import airhacks.zsmith.decider.boundary.Decider;
import airhacks.zsmith.decider.entity.DecisionEvent;
import airhacks.zsmith.decider.entity.Question;
import airhacks.zsmith.telemetry.boundary.RunTally;

/// Traces decider spec R5.1, R5.2 — see src/main/java/airhacks/zsmith/decider/package-info.java

static final String RESPONSE = """
        {"model": "strands-decider-test", "answers": {"urgent": {"type": "noul", "noul": 0.9966}},
         "usage": {"input_tokens": 238, "output_tokens": 3}, "latency_ms": 412.5}""";

void main() throws Exception {
    ZCfg.loadBaseConfig("zsmith-test-decider-" + ProcessHandle.current().pid());
    var decider = Decider.of(request -> RESPONSE);
    var correlation = Correlation.start(Correlation.NONE.deeper()).atIteration(2);
    var latch = new CountDownLatch(1);
    var recorded = new AtomicReference<RecordedEvent>();
    try (var stream = new RecordingStream()) {
        stream.enable(DecisionEvent.NAME);
        stream.onEvent(DecisionEvent.NAME, event -> {
            recorded.set(event);
            latch.countDown();
        });
        stream.startAsync();
        Thread.sleep(1_000);

        ScopedValue.where(Correlations.CURRENT, correlation)
                .call(() -> decider.decide("Help!", Question.noul("urgent", "Urgent?")));

        assert latch.await(10, TimeUnit.SECONDS)
                : "%s — %s: expected the decision recorded but no event arrived".formatted(R5_1, R5_1.statement());
        var event = recorded.get();
        assert correlation.runId().equals(event.getString("runId"))
                && event.getInt("iteration") == 2 && event.getInt("depth") == 1
                && "strands-decider-test".equals(event.getString("model"))
                && event.getInt("inputTokens") == 238 && event.getInt("outputTokens") == 3
                && event.getLong("elapsedMillis") == 412
                : "%s — %s: expected run id, turn, depth, model, tokens and elapsed time but recorded %s"
                        .formatted(R5_1, R5_1.statement(), event);

        var tally = RunTally.runningTokens(correlation.runId());
        assert tally.input() == 238 && tally.output() == 3
                : "%s — %s: expected the decision's tokens on the run's tally but got %s"
                        .formatted(R5_2, R5_2.statement(), tally);
    } finally {
        RunTally.discard(correlation.runId());
    }
}
