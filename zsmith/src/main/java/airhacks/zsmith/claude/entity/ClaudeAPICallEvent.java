package airhacks.zsmith.claude.entity;

import jdk.jfr.Category;
import jdk.jfr.Description;
import jdk.jfr.Event;
import jdk.jfr.Label;
import jdk.jfr.Name;

import airhacks.zsmith.Concern;
import airhacks.zsmith.correlation.entity.Correlation;
import static airhacks.zsmith.Concern.Kind.OBSERVABILITY;

@Concern(OBSERVABILITY)
@Name(ClaudeAPICallEvent.NAME)
@Label("Claude API Call")
@Category({"zsmith", "claude"})
@Description("Single HTTP call to the Anthropic Messages API")
public class ClaudeAPICallEvent extends Event {

    /// The registered event name, so consumers of the stream name it through the
    /// event that emits it rather than repeating a literal.
    public static final String NAME = "airhacks.zsmith.claude.APICall";

    @Label("Run Id")
    @Description("The chat loop this call was made for")
    public String runId;

    @Label("Iteration")
    @Description("The turn this call was made for")
    public int iteration;

    @Label("Model")
    public String model;

    @Label("Attempt")
    @Description("1 for the first call, 2 for the fallback model after a 529 — a retry sequence stays countable")
    public int attempt;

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

    @Label("Cache Read Tokens")
    public int cacheReadTokens;

    @Label("Cache Creation Tokens")
    public int cacheCreationTokens;

    @Label("Cache TTL Seconds")
    @Description("How long the prefix this call wrote stays in the prompt cache, 0 with caching off")
    public int cacheTtlSeconds;

    /// The where-am-I half of the event: which turn is calling, which model, and which
    /// attempt this is. Status, stop reason and token counts arrive with the response.
    public static ClaudeAPICallEvent of(Correlation correlation, String model, int attempt) {
        var event = new ClaudeAPICallEvent();
        event.runId = correlation.runId();
        event.iteration = correlation.iteration();
        event.model = model;
        event.attempt = attempt;
        return event;
    }
}
