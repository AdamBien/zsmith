package airhacks.zsmith.agent.entity;

/// One conversation loop and the session it belongs to. A session is every run of one
/// conversation, named by the run that opened it: that needs no identifier of its own, and the
/// name leads to the transcript the conversation starts in.
public record Run(String runId, String sessionId) {

    public static Run opening(String runId) {
        return new Run(runId, runId);
    }

    public Run continuedBy(String runId) {
        return new Run(runId, this.sessionId);
    }
}
