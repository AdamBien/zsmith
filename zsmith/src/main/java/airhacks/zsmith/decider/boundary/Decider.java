package airhacks.zsmith.decider.boundary;

import static airhacks.zsmith.decider.Requirement.Rn.*;

import java.util.List;
import java.util.function.Function;

import airhacks.zsmith.decider.Requirement;
import airhacks.zsmith.decider.control.DecideTool;
import airhacks.zsmith.decider.control.Decisions;
import airhacks.zsmith.decider.entity.Availability;
import airhacks.zsmith.decider.entity.Decision;
import airhacks.zsmith.decider.entity.Question;
import airhacks.zsmith.json.JSONObject;
import airhacks.zsmith.lightmetal.control.LightMetalDecisions;
import airhacks.zsmith.logging.control.Log;
import airhacks.zsmith.tools.boundary.Tool;

/// Typed questions about a text, answered by a Strands Decider model that lightmetal runs
/// in this process. The provider is a request text in and a response text out; it loads
/// the model on the first decision and keeps it until the process ends.
public record Decider(Function<String, String> provider) {

    /// A decider on the given decision provider, released when the process ends.
    public static Decider of(Function<String, String> provider) {
        if (provider instanceof AutoCloseable closeable) {
            Runtime.getRuntime().addShutdownHook(new Thread(() -> release(closeable), "decider-shutdown"));
        }
        return new Decider(provider);
    }

    /// A decider without a decision provider: every decision fails naming the missing jar.
    public static Decider unavailable() {
        return new Decider(null);
    }

    /// The one decider every agent of this process shares, on the decision provider
    /// lightmetal.jar registers — unavailable when the jar is not on the classpath.
    public static Decider configured() {
        return Configured.INSTANCE;
    }

    /// `check-availability` — whether decisions can be made, and the reason when they cannot.
    @Requirement({ R1_1, R1_2, R6_1 })
    public Availability checkAvailability() {
        return this.provider == null
                ? Availability.ofUnavailable(Decisions.UNAVAILABLE)
                : Availability.ofAvailable();
    }

    /// `decide` — one typed answer per question, in the order of the questions, all read
    /// from the same state.
    @Requirement({ R2_1, R2_2, R2_3, R2_4, R2_5, R2_6, R2_7, R2_8, R2_9, R2_10, R2_11, R2_12, R2_13,
            R3_1, R3_2, R5_1, R5_2, R6_2, R6_3 })
    public Decision decide(String state, List<Question> questions) {
        var named = new JSONObject();
        questions.forEach(question -> named.put(question.name(), question.toJSON()));
        var names = questions.stream().map(Question::name).toList();
        return Decisions.decide(this.provider, Decisions.request(state, named), names);
    }

    public Decision decide(String state, Question... questions) {
        return decide(state, List.of(questions));
    }

    /// `offer-decide-tool` — `decide` as a handler the agent's model may call.
    @Requirement({ R4_1, R4_2, R4_3, R4_4, R4_5, R4_6 })
    public Tool tool() {
        return DecideTool.of(this.provider);
    }

    static void release(AutoCloseable closeable) {
        try {
            closeable.close();
        } catch (Exception e) {
            Log.error("decider release failed", e);
        }
    }

    /// Process-wide because lightmetal keeps one loaded decider, and built on first use so
    /// class initialization never depends on the classpath being scanned.
    static final class Configured {

        static final Decider INSTANCE = LightMetalDecisions.lookup()
                .map(Decider::of)
                .orElseGet(Decider::unavailable);

        private Configured() {
        }
    }
}
