package airhacks.zsmith.agent.entity;

import jdk.jfr.Category;
import jdk.jfr.Description;
import jdk.jfr.Event;
import jdk.jfr.Label;
import jdk.jfr.Name;

import airhacks.zsmith.Concern;
import static airhacks.zsmith.Concern.Kind.OBSERVABILITY;

@Concern(OBSERVABILITY)
@Name(RatingEvent.NAME)
@Label("Rating")
@Category({"zsmith", "agent"})
@Description("Whether one chat loop did its task, as judged by whoever asked for it")
public class RatingEvent extends Event {

    /// The registered event name, so consumers of the stream name it through the
    /// event that emits it rather than repeating a literal.
    public static final String NAME = "airhacks.zsmith.agent.Rating";

    @Label("Agent Name")
    public String agentName;

    @Label("Run Id")
    @Description("The chat loop that was rated")
    public String runId;

    @Label("Succeeded")
    @Description("The last rating of a run counts")
    public boolean succeeded;

    /// Leaves the reason out: it may quote the answer, and a recording is handed around.
    public static void record(String agentName, String runId, boolean succeeded) {
        var event = new RatingEvent();
        if (!event.shouldCommit()) {
            return;
        }
        event.agentName = agentName;
        event.runId = runId;
        event.succeeded = succeeded;
        event.commit();
    }
}
