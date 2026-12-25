package airhacks.zsmith.transcripts.entity;

import java.time.Instant;
import java.util.Map;
import java.util.SortedMap;
import java.util.TreeMap;

/// What one chat loop actually said and did, stored under the same `runId` its JFR events
/// carry. The events answer which run is worth looking at; this answers what happened in it.
///
/// `harness` is the key of the harness the run ran on, blank where none is known — a transcript
/// written before harnesses were recorded has none.
///
/// `outcome` is why the loop stopped, `rating` whether the task was done. The two are
/// independent: a run may end on its own with a wrong answer.
///
/// `parentRunId` is the run that delegated to this one, blank for a conversation nobody
/// delegated. That run belongs to another agent, so its transcript lies in that agent's database.
///
/// `sessionId` is the run that opened the conversation this run continues, and the run itself
/// where it opened one. Each transcript holds the conversation up to its run, so of one session
/// the latest holds everything the others do. Blank where the session is not known.
public record Transcript(String runId, String agent, String outcome, int turns, String conversation,
        String timestamp, String harness, Rating rating, String ratingReason,
        String parentRunId, String sessionId) {

    static final String RUN_ID = "runId";
    static final String AGENT = "agent";
    static final String OUTCOME = "outcome";
    static final String TURNS = "turns";
    static final String CONVERSATION = "conversation";
    static final String TIMESTAMP = "timestamp";
    static final String HARNESS = "harness";
    static final String RATING = "rating";
    static final String RATING_REASON = "ratingReason";
    static final String PARENT_RUN_ID = "parentRunId";
    static final String SESSION_ID = "sessionId";

    public Transcript {
        if (runId == null || runId.isBlank()) {
            throw new IllegalArgumentException("Transcript runId must not be empty");
        }
        if (conversation == null) {
            conversation = "";
        }
        if (timestamp == null) {
            timestamp = Instant.now().toString();
        }
        if (harness == null) {
            harness = "";
        }
        if (rating == null) {
            rating = Rating.unrated;
        }
        if (ratingReason == null) {
            ratingReason = "";
        }
        if (parentRunId == null) {
            parentRunId = "";
        }
        if (sessionId == null) {
            sessionId = "";
        }
    }

    public Transcript(String runId, String agent, String outcome, int turns, String conversation,
            String timestamp) {
        this(runId, agent, outcome, turns, conversation, timestamp, "", Rating.unrated, "", "", "");
    }

    public static Transcript of(String runId, String agent, String outcome, int turns, String conversation) {
        return new Transcript(runId, agent, outcome, turns, conversation, null);
    }

    public Transcript ranOn(String harness) {
        return new Transcript(this.runId, this.agent, this.outcome, this.turns, this.conversation,
                this.timestamp, harness, this.rating, this.ratingReason, this.parentRunId, this.sessionId);
    }

    public Transcript rated(Rating rating, String reason) {
        return new Transcript(this.runId, this.agent, this.outcome, this.turns, this.conversation,
                this.timestamp, this.harness, rating, reason, this.parentRunId, this.sessionId);
    }

    public Transcript delegatedBy(String parentRunId) {
        return new Transcript(this.runId, this.agent, this.outcome, this.turns, this.conversation,
                this.timestamp, this.harness, this.rating, this.ratingReason, parentRunId, this.sessionId);
    }

    public Transcript inSession(String sessionId) {
        return new Transcript(this.runId, this.agent, this.outcome, this.turns, this.conversation,
                this.timestamp, this.harness, this.rating, this.ratingReason, this.parentRunId, sessionId);
    }

    /// What tells two conversations apart. A transcript whose session is not known stands for a
    /// conversation of its own.
    public String sessionOrRun() {
        return this.sessionId.isBlank() ? this.runId : this.sessionId;
    }

    public SortedMap<String, String> toFields() {
        var fields = new TreeMap<String, String>();
        fields.put(RUN_ID, this.runId);
        fields.put(AGENT, this.agent);
        fields.put(OUTCOME, this.outcome);
        fields.put(TURNS, String.valueOf(this.turns));
        fields.put(CONVERSATION, this.conversation);
        fields.put(TIMESTAMP, this.timestamp);
        if (!this.harness.isBlank()) {
            fields.put(HARNESS, this.harness);
        }
        if (this.rating != Rating.unrated) {
            fields.put(RATING, this.rating.name());
            fields.put(RATING_REASON, this.ratingReason);
        }
        if (!this.parentRunId.isBlank()) {
            fields.put(PARENT_RUN_ID, this.parentRunId);
        }
        if (!this.sessionId.isBlank()) {
            fields.put(SESSION_ID, this.sessionId);
        }
        return fields;
    }

    public static Transcript fromFields(Map<String, String> fields) {
        return new Transcript(fields.get(RUN_ID), fields.get(AGENT), fields.get(OUTCOME),
                turnsOf(fields.get(TURNS)), fields.get(CONVERSATION), fields.get(TIMESTAMP),
                fields.get(HARNESS), Rating.from(fields.get(RATING)), fields.get(RATING_REASON),
                fields.get(PARENT_RUN_ID), fields.get(SESSION_ID));
    }

    static int turnsOf(String turns) {
        if (turns == null || turns.isBlank()) {
            return 0;
        }
        try {
            return Integer.parseInt(turns.trim());
        } catch (NumberFormatException _) {
            return 0;
        }
    }
}
