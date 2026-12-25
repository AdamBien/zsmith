package airhacks.zsmith.transcripts.entity;

/// Whether a run did its task, as judged by whoever asked for it. A run nobody judged stays
/// `unrated`: that the model stopped on its own says nothing about whether it was right.
public enum Rating {

    unrated, succeeded, failed;

    public static Rating of(boolean succeeded) {
        return succeeded ? Rating.succeeded : failed;
    }

    /// Reads a stored rating. A transcript is a page people may edit by hand, so what is not a
    /// rating counts as none instead of making the conversation unreadable.
    static Rating from(String stored) {
        return switch (stored) {
            case "succeeded" -> succeeded;
            case "failed" -> failed;
            case null, default -> unrated;
        };
    }
}
