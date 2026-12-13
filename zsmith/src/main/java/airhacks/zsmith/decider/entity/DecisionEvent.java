package airhacks.zsmith.decider.entity;

import jdk.jfr.Category;
import jdk.jfr.Description;
import jdk.jfr.Event;
import jdk.jfr.Label;
import jdk.jfr.Name;

import airhacks.zsmith.Concern;
import airhacks.zsmith.correlation.entity.Correlation;
import static airhacks.zsmith.Concern.Kind.OBSERVABILITY;

@Concern(OBSERVABILITY)
@Name(DecisionEvent.NAME)
@Label("Decision")
@Category({"zsmith", "decider"})
@Description("Single in-process decision by a Strands Decider model run by LightMetal")
public class DecisionEvent extends Event {

    /// The registered event name, so consumers of the stream name it through the
    /// event that emits it rather than repeating a literal.
    public static final String NAME = "airhacks.zsmith.decider.Decision";

    @Label("Run Id")
    @Description("The chat loop this decision was made for")
    public String runId;

    @Label("Iteration")
    @Description("The turn this decision was made for")
    public int iteration;

    @Label("Depth")
    @Description("How far down the sub-agent tree the calling loop runs")
    public int depth;

    @Label("Model")
    public String model;

    @Label("Input Tokens")
    public int inputTokens;

    @Label("Output Tokens")
    public int outputTokens;

    @Label("Elapsed Millis")
    @Description("The time the decider reports for the decision")
    public long elapsedMillis;

    /// The where-am-I half of the event: which run, turn and depth is deciding and which
    /// model. Token counts and elapsed time arrive with the answers.
    public static DecisionEvent of(Correlation correlation, String model) {
        var event = new DecisionEvent();
        event.runId = correlation.runId();
        event.iteration = correlation.iteration();
        event.depth = correlation.depth();
        event.model = model;
        return event;
    }
}
