package airhacks.zsmith.decider.control;

import static airhacks.zsmith.Concern.Kind.EXTERNAL_SYSTEM;

import java.time.Duration;
import java.util.List;
import java.util.function.Function;

import airhacks.zsmith.Concern;
import airhacks.zsmith.correlation.control.Correlations;
import airhacks.zsmith.decider.entity.Answer;
import airhacks.zsmith.decider.entity.Decision;
import airhacks.zsmith.decider.entity.DecisionEvent;
import airhacks.zsmith.json.JSONObject;
import airhacks.zsmith.logging.control.Log;
import airhacks.zsmith.telemetry.boundary.RunTally;
import airhacks.zsmith.telemetry.entity.TokenUsage;

/// Speaks the Strands Decider protocol with lightmetal's in-process decision provider:
/// one request text in, one response text out.
@Concern(EXTERNAL_SYSTEM)
public interface Decisions {

    String UNAVAILABLE = "lightmetal decision provider not found — add lightmetal.jar to the classpath "
            + "(see https://github.com/AdamBien/lightmetal)";

    /// The request as submitted — nothing is validated or filled in — plus the configured
    /// model name. Without one lightmetal applies its own model setting.
    static JSONObject request(String state, JSONObject questions) {
        var request = new JSONObject();
        if (state != null) {
            request.put("state", state);
        }
        if (questions != null) {
            request.put("questions", questions);
        }
        DeciderModel.configured().ifPresent(model -> request.put("model", model));
        return request;
    }

    /// Sends one request and answers the decision, its answers in the given order. A
    /// request the provider turns away is not sent again.
    static Decision decide(Function<String, String> provider, JSONObject request, List<String> names) {
        if (provider == null) {
            throw new IllegalStateException(UNAVAILABLE);
        }
        var payload = request.toString();
        Log.request(payload);
        var correlation = Correlations.current();
        var event = DecisionEvent.of(correlation, request.optString("model", "(from lightmetal config)"));
        event.begin();
        var answered = apply(provider, payload);
        Log.response(answered);

        var decision = decision(new JSONObject(answered), names, event.model);
        event.model = decision.model();
        event.inputTokens = decision.inputTokens();
        event.outputTokens = decision.outputTokens();
        event.elapsedMillis = decision.elapsed().toMillis();
        Log.tokens("decider in=%d out=%d".formatted(decision.inputTokens(), decision.outputTokens()));
        RunTally.tally(correlation.runId(), new TokenUsage(decision.inputTokens(), decision.outputTokens(), 0, 0));
        if (event.shouldCommit()) {
            event.commit();
        }
        return decision;
    }

    static String apply(Function<String, String> provider, String payload) {
        try {
            return provider.apply(payload);
        } catch (RuntimeException e) {
            throw new IllegalStateException("decision failed: " + e.getMessage(), e);
        }
    }

    static Decision decision(JSONObject response, List<String> names, String requestedModel) {
        var answers = response.optJSONObject("answers");
        var ordered = names.stream()
                .map(name -> Answer.fromJSON(name, answer(answers, name)))
                .toList();
        var usage = response.optJSONObject("usage");
        return new Decision(ordered,
                response.optString("model", requestedModel),
                usage == null ? 0 : usage.optInt("input_tokens"),
                usage == null ? 0 : usage.optInt("output_tokens"),
                Duration.ofNanos(Math.round(response.optDouble("latency_ms", 0) * 1_000_000)));
    }

    static JSONObject answer(JSONObject answers, String name) {
        var answer = answers == null ? null : answers.optJSONObject(name);
        if (answer == null) {
            throw new IllegalStateException("decision failed: lightmetal answered no question named '%s'".formatted(name));
        }
        return answer;
    }
}
