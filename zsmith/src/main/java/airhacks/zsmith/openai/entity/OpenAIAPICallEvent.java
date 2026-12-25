package airhacks.zsmith.openai.entity;

import jdk.jfr.Category;
import jdk.jfr.Description;
import jdk.jfr.Event;
import jdk.jfr.Label;
import jdk.jfr.Name;

import airhacks.zsmith.Concern;
import airhacks.zsmith.correlation.entity.Correlation;
import static airhacks.zsmith.Concern.Kind.OBSERVABILITY;

@Concern(OBSERVABILITY)
@Name(OpenAIAPICallEvent.NAME)
@Label("OpenAI API Call")
@Category({"zsmith", "openai"})
@Description("Single HTTP call to an OpenAI-compatible Chat Completions endpoint")
public class OpenAIAPICallEvent extends Event {

    /// The registered event name, so consumers of the stream name it through the
    /// event that emits it rather than repeating a literal.
    public static final String NAME = "airhacks.zsmith.openai.APICall";

    @Label("Run Id")
    @Description("The chat loop this call was made for")
    public String runId;

    @Label("Iteration")
    @Description("The turn this call was made for")
    public int iteration;

    @Label("Model")
    public String model;

    @Label("HTTP Status")
    @Description("0 when no response arrived at all")
    public int statusCode;

    @Label("Error Type")
    @Description("Simple name of the failure that ended the call without a usable answer, blank otherwise")
    public String errorType;

    @Label("Stop Reason")
    public String stopReason;

    @Label("Input Tokens")
    public int inputTokens;

    @Label("Output Tokens")
    public int outputTokens;

    /// The where-am-I half of the event: which turn is calling and which model. Status,
    /// stop reason and token counts arrive with the response.
    public static OpenAIAPICallEvent of(Correlation correlation, String model) {
        var event = new OpenAIAPICallEvent();
        event.runId = correlation.runId();
        event.iteration = correlation.iteration();
        event.model = model;
        return event;
    }
}
