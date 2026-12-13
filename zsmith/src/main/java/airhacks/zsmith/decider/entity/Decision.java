package airhacks.zsmith.decider.entity;

import java.time.Duration;
import java.util.List;

/// The outcome of one decision: one answer per question in the order of the questions,
/// the model that served it, the tokens it used and the time it took.
public record Decision(List<Answer> answers, String model, int inputTokens, int outputTokens,
        Duration elapsed) {

    public Answer answer(String name) {
        return this.answers.stream()
                .filter(answer -> answer.name().equals(name))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("no answer named '%s'".formatted(name)));
    }
}
