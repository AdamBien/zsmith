import static airhacks.zsmith.llm.control.LLM.Provider.*;

import airhacks.zsmith.configuration.control.ZCfg;
import airhacks.zsmith.llm.control.LLM;

/// Traces system invariant S1 — see src/main/java/airhacks/zsmith/package-info.java

/// What is on the classpath, whether a decider model is configured, the configured
/// provider — null for none — and the provider that has to run the reasoning loop.
record Selection(String id, String description, boolean lightMetalChat, boolean deciderConfigured,
        String configured, LLM.Provider expected) {}

static final String S1 = "S1 — While a decider model is configured, the system shall run the reasoning loop on "
        + "the configured model provider, also when the lightmetal chat provider is on the classpath.";

void main() {
    ZCfg.loadBaseConfig("zsmith-test-" + ProcessHandle.current().pid());

    var selections = List.of(
            new Selection(S1, "claude configured, lightmetal chat on the classpath", true, true, "claude", CLAUDE),
            new Selection(S1, "fm configured, lightmetal chat on the classpath", true, true, "fm", FM),
            new Selection(S1, "no provider configured, lightmetal chat on the classpath", true, true, null, CLAUDE),
            new Selection(S1, "lightmetal configured", true, true, "lightmetal", LIGHTMETAL),
            new Selection(S1, "openai configured, no lightmetal chat", false, true, "openai", OPENAI),
            new Selection("without a decider model the jar still selects lightmetal chat",
                    "claude configured", true, false, "claude", LIGHTMETAL),
            new Selection("without a decider model and without the jar the configuration decides",
                    "fm configured", false, false, "fm", FM));
    for (var c : selections) {
        var selected = LLM.Provider.select(c.lightMetalChat(), c.deciderConfigured(), c.configured());
        assert c.expected() == selected : "%s — %s: expected %s but selected %s"
                .formatted(c.id(), c.description(), c.expected(), selected);
    }

    System.setProperty("lightmetal.decider.model", "strands-decider.gguf");
    System.setProperty("llm.provider", "fm");
    ZCfg.loadBaseConfig("zsmith-test-" + ProcessHandle.current().pid());
    try {
        var selected = LLM.Provider.fromConfig();
        assert FM == selected : "%s — read from the configuration: expected FM but selected %s".formatted(S1, selected);
    } finally {
        System.clearProperty("lightmetal.decider.model");
        System.clearProperty("llm.provider");
        ZCfg.loadBaseConfig("zsmith-test-" + ProcessHandle.current().pid());
    }
}
