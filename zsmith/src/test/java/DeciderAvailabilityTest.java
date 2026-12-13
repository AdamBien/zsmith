import static airhacks.zsmith.decider.Requirement.Rn.*;

import airhacks.zsmith.configuration.control.ZCfg;
import airhacks.zsmith.decider.Requirement;
import airhacks.zsmith.decider.boundary.Decider;

/// Traces decider spec R1.1, R1.2 — see src/main/java/airhacks/zsmith/decider/package-info.java
/// The tests run without lightmetal.jar, so the configured decider is the one without a provider.

/// A decider, whether it has to be available, and what the reason has to name.
record Probe(Requirement.Rn req, String description, Decider decider, boolean available, String reason) {}

void main() {
    ZCfg.loadBaseConfig("zsmith-test-decider-" + ProcessHandle.current().pid());

    var probes = List.of(
            new Probe(R1_1, "a decision provider is present", Decider.of(request -> "{}"), true, ""),
            new Probe(R1_2, "no decision provider", Decider.unavailable(), false, "lightmetal.jar"),
            new Probe(R1_2, "the configured decider without the jar", Decider.configured(), false, "lightmetal.jar"));
    for (var c : probes) {
        var availability = c.decider().checkAvailability();
        assert availability.available() == c.available() && availability.reason().contains(c.reason())
                : "%s — %s — %s: expected available=%s naming [%s] but got %s"
                        .formatted(c.req(), c.req().statement(), c.description(), c.available(), c.reason(), availability);
    }
}
