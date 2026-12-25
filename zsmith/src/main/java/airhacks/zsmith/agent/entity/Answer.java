package airhacks.zsmith.agent.entity;

import java.util.Set;

/// What one conversation loop came back with: the text, and why the loop ended, which is the stop
/// reason of the last response, `max_iterations`, or `error` when the loop failed.
public record Answer(String text, String outcome) {

    public static final String FAILED = "error";

    static final Set<String> UNFINISHED = Set.of(FAILED, "max_iterations", "max_tokens",
            "model_context_window_exceeded", "refusal");

    public boolean failed() {
        return FAILED.equals(this.outcome);
    }

    /// Whether the model came to the end of what it had to say. Named by the endings that are
    /// known not to be one, because a provider may stop with a reason of its own.
    public boolean finished() {
        return !UNFINISHED.contains(this.outcome);
    }
}
