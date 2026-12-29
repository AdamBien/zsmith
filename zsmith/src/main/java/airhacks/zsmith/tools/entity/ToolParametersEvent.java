package airhacks.zsmith.tools.entity;

import jdk.jfr.Category;
import jdk.jfr.Description;
import jdk.jfr.Enabled;
import jdk.jfr.Event;
import jdk.jfr.Label;
import jdk.jfr.Name;

import airhacks.zsmith.Concern;
import static airhacks.zsmith.Concern.Kind.OBSERVABILITY;

/// Off by default and an event of its own, because a recording switches whole events on and not
/// single fields.
@Concern(OBSERVABILITY)
@Name(ToolParametersEvent.NAME)
@Label("Tool Parameters")
@Category({"zsmith", "tools"})
@Description("The parameters of one tool execution requested by the model. Off by default: whoever records it records content")
@Enabled(false)
public class ToolParametersEvent extends Event {

    /// The registered event name, so consumers of the stream name it through the
    /// event that emits it rather than repeating a literal.
    public static final String NAME = "airhacks.zsmith.tools.InvocationParameters";

    @Label("Agent Name")
    public String agentName;

    @Label("Run Id")
    @Description("The chat loop this call was issued in")
    public String runId;

    @Label("Iteration")
    @Description("The turn this call was issued in")
    public int iteration;

    @Label("Tool Use Id")
    @Description("The model's own tool_use id — joins this event to its tool invocation")
    public String toolUseId;

    @Label("Tool Name")
    public String toolName;

    @Label("Outcome")
    public String outcome;

    @Label("Error Type")
    @Description("Simple name of the exception a failing tool threw, blank otherwise")
    public String errorType;

    @Label("Parameters")
    @Description("The input of the call as JSON")
    public String parameters;

    /// Repeats what the invocation says about the call, so the parameters read without it.
    public void describe(ToolInvocationEvent invocation, ToolUse toolUse) {
        this.agentName = invocation.agentName;
        this.runId = invocation.runId;
        this.iteration = invocation.iteration;
        this.toolUseId = invocation.toolUseId;
        this.toolName = invocation.toolName;
        this.outcome = invocation.outcome;
        this.errorType = invocation.errorType;
        this.parameters = toolUse.input().toString();
    }
}
