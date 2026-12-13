package airhacks.zsmith.decider.entity;

/// Whether decisions can be made, and why not when they cannot. The reason is what a
/// failed decision reports, so it is written to be read by the person who has to fix it.
public record Availability(boolean available, String reason) {

    public static Availability ofAvailable() {
        return new Availability(true, "");
    }

    public static Availability ofUnavailable(String reason) {
        return new Availability(false, reason);
    }
}
