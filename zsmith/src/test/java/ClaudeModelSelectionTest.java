import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.function.Consumer;
import java.util.Properties;

import airhacks.zsmith.claude.boundary.ClaudeModels;
import airhacks.zsmith.claude.control.Claude.Capability;
import airhacks.zsmith.claude.control.Claude.BedrockEndpoint;
import airhacks.zsmith.claude.control.Claude.Models;
import airhacks.zsmith.claude.control.Claude.Wire;
import airhacks.zsmith.configuration.control.ZCfg;
import airhacks.zsmith.json.JSONArray;
import airhacks.zsmith.json.JSONObject;
import airhacks.zsmith.llm.entity.ToolChoice;

/// Traces claude spec R1.1–R1.4, R2.1–R2.7, R3.1–R3.5, R4.1–R4.5, R5.1–R5.4 and R6.1–R6.5 — see
/// src/main/java/airhacks/zsmith/claude/package-info.java
///
/// Every case reloads the configuration from a cleared baseline, so the model under test is
/// whatever the case configures rather than the one the transport picked at startup.

static final String APP = "zsmith-test-claude-models-" + ProcessHandle.current().pid();

void main() {
    reload(_ -> {});

    offersClaudeOpus5();
    offersClaudeOpus55();
    offersAmazonErgo();
    selectsAModelByName();
    namesTheModelForTheProvider();
    resolvesTheEndpointForTheModel();
    carriesOnlyWhatTheModelAccepts();
    shapesTheOpenAIRequestForTheModel();
    demandsAToolCallOnlyWhereAccepted();

    System.out.println("ClaudeModelSelectionTest passed");
}

// R1.1 — The BC shall offer Claude Opus 5 as a selectable model that accepts effort and adaptive
// thinking and no temperature.
// R1.2 — The BC shall allow Claude Opus 5 up to 64,000 output tokens per response.
// R1.3 — The BC shall name Claude Opus 4.8 as the model to retry with when Claude Opus 5 is overloaded.
// R1.4 — While neither a model is configured nor one is requested, the BC shall select Claude Opus 5.
void offersClaudeOpus5() {
    reload(props -> props.setProperty("claude.model", "claude-opus-5"));
    var opus5 = ClaudeModels.selectModel();
    assert "claude-opus-5".equals(opus5.modelName()) : "R1.1 — expected claude-opus-5, got " + opus5.modelName();
    assert opus5.supports(Capability.EFFORT) : "R1.1 — Claude Opus 5 accepts effort";
    assert opus5.supports(Capability.ADAPTIVE_THINKING) : "R1.1 — Claude Opus 5 accepts adaptive thinking";
    assert !opus5.supports(Capability.TEMPERATURE) : "R1.1 — Claude Opus 5 accepts no temperature";
    assert opus5.supports(Capability.FORCED_TOOL_CHOICE) : "R1.1 — Claude Opus 5 accepts a forced tool choice";
    assert opus5.maxTokens() == 64_000 : "R1.2 — expected 64000 output tokens, got " + opus5.maxTokens();
    assert "claude-opus-4-8".equals(opus5.fallbackModelName()) : "R1.3 — expected claude-opus-4-8 as retry model, got " + opus5.fallbackModelName();

    reload(_ -> {});
    var selected = ClaudeModels.selectModel();
    assert selected == Models.CLAUDE_5_OPUS : "R1.4 — nothing configured or requested selects Claude Opus 5, got " + selected;
}

// R5.1 — The BC shall offer Claude Opus 5.5 as a selectable model that accepts effort and adaptive
// thinking, and neither temperature nor a forced tool choice.
// R5.2 — The BC shall allow Claude Opus 5.5 up to 64,000 output tokens per response.
// R5.3 — The BC shall name Claude Opus 5 as the model to retry with when Claude Opus 5.5 is overloaded.
void offersClaudeOpus55() {
    reload(props -> props.setProperty("claude.model", "claude-opus-5-5"));
    var opus55 = ClaudeModels.selectModel();
    assert opus55 == Models.CLAUDE_55_OPUS : "R5.1 — expected Claude Opus 5.5, got " + opus55;
    assert "claude-opus-5-5".equals(opus55.modelName()) : "R5.1 — expected claude-opus-5-5, got " + opus55.modelName();
    assert opus55.supports(Capability.EFFORT) : "R5.1 — Claude Opus 5.5 accepts effort";
    assert opus55.supports(Capability.ADAPTIVE_THINKING) : "R5.1 — Claude Opus 5.5 accepts adaptive thinking";
    assert !opus55.supports(Capability.TEMPERATURE) : "R5.1 — Claude Opus 5.5 accepts no temperature";
    assert !opus55.supports(Capability.FORCED_TOOL_CHOICE) : "R5.1 — Claude Opus 5.5 accepts no forced tool choice";
    assert opus55.maxTokens() == 64_000 : "R5.2 — expected 64000 output tokens, got " + opus55.maxTokens();
    assert "claude-opus-5".equals(opus55.fallbackModelName()) : "R5.3 — expected claude-opus-5 as retry model, got " + opus55.fallbackModelName();
}

// R6.1 — The BC shall offer Amazon Ergo-1.0 as a selectable model that accepts effort, and
// neither temperature, a thinking mode, nor a forced tool choice.
// R6.2 — The BC shall allow Amazon Ergo-1.0 up to 32,000 output tokens per response.
// R6.3 — The BC shall speak to Amazon Ergo-1.0 over the OpenAI-compatible wire.
void offersAmazonErgo() {
    reload(props -> props.setProperty("claude.model", "amazon.ergo-1.0"));
    var ergo = ClaudeModels.selectModel();
    assert ergo == Models.AMAZON_ERGO_1_0 : "R6.1 — expected Amazon Ergo-1.0, got " + ergo;
    assert "amazon.ergo-1.0".equals(ergo.modelName()) : "R6.1 — expected amazon.ergo-1.0, got " + ergo.modelName();
    assert ergo.supports(Capability.EFFORT) : "R6.1 — Amazon Ergo-1.0 accepts effort";
    assert !ergo.supports(Capability.TEMPERATURE) : "R6.1 — Amazon Ergo-1.0 accepts no temperature";
    assert !ergo.supports(Capability.ADAPTIVE_THINKING) : "R6.1 — Amazon Ergo-1.0 accepts no thinking mode";
    assert !ergo.supports(Capability.FORCED_TOOL_CHOICE) : "R6.1 — Amazon Ergo-1.0 accepts no forced tool choice";
    assert ergo.maxTokens() == 32_000 : "R6.2 — expected 32000 output tokens, got " + ergo.maxTokens();
    assert ergo.wire() == Wire.OPENAI : "R6.3 — Amazon Ergo-1.0 speaks the OpenAI-compatible wire, got " + ergo.wire();
    assert ergo.bedrockEndpoint() == BedrockEndpoint.RUNTIME : "R6.4 — Amazon Ergo-1.0 is served from bedrock-runtime, got " + ergo.bedrockEndpoint();
    assert "amazon.ergo-1.0".equals(ergo.fallbackModelName()) : "D14 — expected amazon.ergo-1.0 as retry model, got " + ergo.fallbackModelName();
}

// R2.1 — When a model is configured, the BC shall select the catalog model it names ahead of a
// requested name and the default.
// R2.2 — When a partial name matches exactly one catalog model, the BC shall select it, disregarding case.
// R2.3 — If a partial name matches several catalog models, then the BC shall select the most
// recently released one.
// R2.4 — If the configured name matches no catalog model, then the BC shall select from the
// requested name, and failing that the default.
// R2.5 — When a name equals a catalog model's name, the BC shall select that model ahead of any
// partial match.
// R2.6 — The BC shall disregard the Anthropic namespace when matching a name.
// R2.7 — The BC shall disregard a cross-Region inference profile when matching a name.
void selectsAModelByName() {
    record Case(String id, String configured, String requested, Models expected) {}
    var cases = List.of(
        new Case("R2.1", "claude-opus-4-7", "4-6", Models.CLAUDE_47_OPUS),
        new Case("R2.2", null, "4-8", Models.CLAUDE_48_OPUS),
        new Case("R2.2", "OPUS-5-5", null, Models.CLAUDE_55_OPUS),
        new Case("R2.3", "opus", null, Models.CLAUDE_55_OPUS),
        new Case("R2.3", "opus-5", null, Models.CLAUDE_55_OPUS),
        new Case("R2.3", null, "claude", Models.CLAUDE_55_OPUS),
        new Case("R2.4", "claude-haiku-4-5", "4-6", Models.CLAUDE_46_OPUS),
        new Case("R2.4", "claude-haiku-4-5", null, Models.CLAUDE_5_OPUS),
        new Case("R2.5", "claude-opus-5", null, Models.CLAUDE_5_OPUS),
        new Case("R2.5", "CLAUDE-OPUS-5", null, Models.CLAUDE_5_OPUS),
        new Case("R2.5", null, "claude-opus-5", Models.CLAUDE_5_OPUS),
        new Case("R2.6", "anthropic.claude-opus-5-5", null, Models.CLAUDE_55_OPUS),
        new Case("R2.6", "Anthropic.claude-opus-5", null, Models.CLAUDE_5_OPUS),
        new Case("R2.6", "anthropic.opus", null, Models.CLAUDE_55_OPUS),
        new Case("R2.2", "ergo", null, Models.AMAZON_ERGO_1_0),
        new Case("R2.5", "amazon.ergo-1.0", null, Models.AMAZON_ERGO_1_0),
        new Case("R2.7", "global.amazon.ergo-1.0", null, Models.AMAZON_ERGO_1_0),
        new Case("R2.7", "US.amazon.ergo-1.0", null, Models.AMAZON_ERGO_1_0),
        new Case("R2.7", null, "global.amazon.ergo-1.0", Models.AMAZON_ERGO_1_0),
        new Case("R2.7", "eu.anthropic.claude-opus-5", null, Models.CLAUDE_5_OPUS),
        new Case("R2.7", "us.anthropic.claude-opus-5-5", null, Models.CLAUDE_55_OPUS)
    );
    for (var c : cases) {
        reload(props -> {
            if (c.configured() != null) props.setProperty("claude.model", c.configured());
            if (c.requested() != null) props.setProperty("model", c.requested());
        });
        var selected = ClaudeModels.selectModel();
        assert selected == c.expected()
            : "%s — configured=%s requested=%s: expected %s, got %s".formatted(c.id(), c.configured(), c.requested(), c.expected(), selected);
    }
}

// R3.1 — The BC shall send the selected model under its catalog name.
// R3.2 — While Bedrock is the provider, when the name carries no namespace, the BC shall prefix it
// with the Anthropic namespace.
// R3.3 — If a configured name matches no catalog model, then the BC shall send the configured name as given.
// R3.4 — While Bedrock is the provider, when the selected model is offered through cross-Region
// inference only and the name carries no inference profile, the BC shall prefix it with the global profile.
// R3.5 — While Bedrock is the provider, when the configured name carries an inference profile,
// the BC shall send it as given.
void namesTheModelForTheProvider() {
    record Case(String id, String provider, String configured, Models model, String expected) {}
    var cases = List.of(
        new Case("R3.1", "claude", null, Models.CLAUDE_5_OPUS, "claude-opus-5"),
        new Case("R3.2", "bedrock", null, Models.CLAUDE_5_OPUS, "anthropic.claude-opus-5"),
        new Case("R3.2", "bedrock", "anthropic.claude-opus-5", Models.CLAUDE_5_OPUS, "anthropic.claude-opus-5"),
        new Case("R3.2", "bedrock", null, Models.CLAUDE_55_OPUS, "anthropic.claude-opus-5-5"),
        new Case("R3.2", "bedrock", "anthropic.claude-opus-5-5", Models.CLAUDE_55_OPUS, "anthropic.claude-opus-5-5"),
        new Case("R3.3", "claude", "claude-haiku-4-5", Models.CLAUDE_5_OPUS, "claude-haiku-4-5"),
        new Case("R3.1", "claude", null, Models.AMAZON_ERGO_1_0, "amazon.ergo-1.0"),
        new Case("R3.4", "bedrock", null, Models.AMAZON_ERGO_1_0, "global.amazon.ergo-1.0"),
        new Case("R3.4", "bedrock", "amazon.ergo-1.0", Models.AMAZON_ERGO_1_0, "global.amazon.ergo-1.0"),
        new Case("R3.5", "bedrock", "us.amazon.ergo-1.0", Models.AMAZON_ERGO_1_0, "us.amazon.ergo-1.0"),
        new Case("R3.5", "bedrock", "global.amazon.ergo-1.0", Models.AMAZON_ERGO_1_0, "global.amazon.ergo-1.0"),
        new Case("R3.5", "bedrock", "us.anthropic.claude-opus-5", Models.CLAUDE_5_OPUS, "us.anthropic.claude-opus-5"),
        new Case("R3.2", "bedrock", null, Models.NVIDIA_NEMOTRON_SUPER_3_120B, "nvidia.nemotron-super-3-120b")
    );
    for (var c : cases) {
        reload(props -> {
            props.setProperty("llm.provider", c.provider());
            if (c.configured() != null) props.setProperty("claude.model", c.configured());
        });
        var name = ClaudeModels.resolveModelName(c.model());
        assert c.expected().equals(name)
            : "%s — provider=%s configured=%s: expected %s, got %s".formatted(c.id(), c.provider(), c.configured(), c.expected(), name);
    }
}

// R6.4 — While Bedrock is the provider, the BC shall send Amazon Ergo-1.0 to the bedrock-runtime
// Chat Completions route of the configured Region.
// R6.5 — While Bedrock is the provider, the BC shall keep every other catalog model on bedrock-mantle.
void resolvesTheEndpointForTheModel() {
    record Case(String id, Models model, String expected) {}
    var cases = List.of(
        new Case("R6.4", Models.AMAZON_ERGO_1_0, "https://bedrock-runtime.eu-central-1.amazonaws.com/openai/v1/chat/completions"),
        new Case("R6.5", Models.NVIDIA_NEMOTRON_SUPER_3_120B, "https://bedrock-mantle.eu-central-1.api.aws/v1/chat/completions"),
        new Case("R6.5", Models.CLAUDE_55_OPUS, "https://bedrock-mantle.eu-central-1.api.aws/anthropic/v1/messages")
    );
    for (var c : cases) {
        reload(props -> {
            props.setProperty("llm.provider", "bedrock");
            props.setProperty("bedrock.region", "eu-central-1");
        });
        var endpoint = ClaudeModels.resolveEndpoint(c.model()).toString();
        assert c.expected().equals(endpoint)
            : "%s — %s: expected %s, got %s".formatted(c.id(), c.model(), c.expected(), endpoint);
    }

    reload(_ -> {});
    var anthropic = ClaudeModels.resolveEndpoint(Models.AMAZON_ERGO_1_0).toString();
    assert "https://api.anthropic.com/v1/messages".equals(anthropic)
        : "off Bedrock the native endpoint stays, got " + anthropic;
}

// R4.1 — The BC shall include temperature only for a model that accepts it.
// R4.2 — The BC shall include effort only for a model that accepts it.
// R4.3 — The BC shall include a thinking mode only for a model that accepts it.
// R4.4 — If thinking is configured off while effort is configured above high for Claude Opus 5,
// then the BC shall send the request without a thinking mode and warn that adaptive thinking applies.
// R5.4 — If thinking is configured off for Claude Opus 5.5, then the BC shall send the request
// without a thinking mode and warn that adaptive thinking applies, whatever the effort.
void carriesOnlyWhatTheModelAccepts() {
    record Case(String id, Models model, String thinking, String effort, String key, boolean present) {}
    var cases = List.of(
        new Case("R4.1", Models.NVIDIA_NEMOTRON_SUPER_3_120B, null, null, "temperature", true),
        new Case("R4.1", Models.CLAUDE_5_OPUS, null, null, "temperature", false),
        new Case("R4.2", Models.CLAUDE_5_OPUS, null, "high", "output_config", true),
        new Case("R4.2", Models.NVIDIA_NEMOTRON_SUPER_3_120B, null, "high", "output_config", false),
        new Case("R4.3", Models.CLAUDE_5_OPUS, "adaptive", null, "thinking", true),
        new Case("R4.3", Models.NVIDIA_NEMOTRON_SUPER_3_120B, "adaptive", null, "thinking", false),
        new Case("R4.4", Models.CLAUDE_5_OPUS, "disabled", "high", "thinking", true),
        new Case("R4.4", Models.CLAUDE_5_OPUS, "disabled", "xhigh", "thinking", false),
        new Case("R4.4", Models.CLAUDE_5_OPUS, "disabled", "max", "thinking", false),
        new Case("R4.4", Models.CLAUDE_48_OPUS, "disabled", "max", "thinking", true),
        new Case("R5.1", Models.CLAUDE_55_OPUS, null, null, "temperature", false),
        new Case("R5.1", Models.CLAUDE_55_OPUS, null, "high", "output_config", true),
        new Case("R5.1", Models.CLAUDE_55_OPUS, "adaptive", null, "thinking", true),
        new Case("R5.4", Models.CLAUDE_55_OPUS, "disabled", null, "thinking", false),
        new Case("R5.4", Models.CLAUDE_55_OPUS, "disabled", "high", "thinking", false),
        new Case("R5.4", Models.CLAUDE_55_OPUS, "disabled", "max", "thinking", false)
    );
    for (var c : cases) {
        reload(props -> {
            if (c.thinking() != null) props.setProperty("claude.thinking", c.thinking());
            if (c.effort() != null) props.setProperty("claude.effort", c.effort());
        });
        var request = compose(c.model());
        assert request.has(c.key()) == c.present()
            : "%s — %s thinking=%s effort=%s: expected %s %s, request was %s"
                .formatted(c.id(), c.model(), c.thinking(), c.effort(), c.key(), c.present() ? "present" : "absent", request);
    }

    reload(props -> {
        props.setProperty("claude.thinking", "disabled");
        props.setProperty("claude.effort", "xhigh");
    });
    var console = captureConsole(() -> compose(Models.CLAUDE_5_OPUS));
    assert console.contains("adaptive thinking") : "R4.4 — expected a warning that adaptive thinking applies, console was: " + console;

    reload(props -> props.setProperty("claude.thinking", "disabled"));
    var console55 = captureConsole(() -> compose(Models.CLAUDE_55_OPUS));
    assert console55.contains("adaptive thinking") : "R5.4 — expected a warning that adaptive thinking applies, console was: " + console55;
}

// R6.1 — Amazon Ergo-1.0 accepts effort, and neither temperature nor a forced tool choice.
// R6.2 — The BC shall allow Amazon Ergo-1.0 up to 32,000 output tokens per response.
// R6.3 — The BC shall speak to Amazon Ergo-1.0 over the OpenAI-compatible wire and send a
// configured effort as reasoning_effort.
void shapesTheOpenAIRequestForTheModel() {
    reload(props -> {
        props.setProperty("llm.provider", "bedrock");
        props.setProperty("bedrock.region", "us-west-2");
        props.setProperty("claude.effort", "high");
        props.setProperty("claude.thinking", "adaptive");
    });
    var ergo = composeWithTools(Models.AMAZON_ERGO_1_0, ToolChoice.required);
    assert "global.amazon.ergo-1.0".equals(ergo.optString("model", null)) : "R6.3 — expected the global profile as model, request was " + ergo;
    assert ergo.has("messages") && !ergo.has("system") : "R6.3 — Chat Completions carries the system prompt as a message, request was " + ergo;
    assert "high".equals(ergo.optString("reasoning_effort", null)) : "R6.3 — expected reasoning_effort high, request was " + ergo;
    assert !ergo.has("output_config") : "R6.3 — effort travels as reasoning_effort, not output_config, request was " + ergo;
    assert !ergo.has("temperature") : "R6.1 — Amazon Ergo-1.0 takes no temperature, request was " + ergo;
    assert !ergo.has("thinking") : "R6.1 — Amazon Ergo-1.0 takes no thinking mode, request was " + ergo;
    assert ergo.has("tools") && !ergo.has("tool_choice") : "R6.1 — the tools stay, the demand goes, request was " + ergo;
    assert ergo.optInt("max_tokens") == 32_000 : "R6.2 — expected max_tokens 32000, request was " + ergo;

    reload(_ -> {});
    var quiet = compose(Models.AMAZON_ERGO_1_0);
    assert !quiet.has("reasoning_effort") : "R6.3 — no configured effort, no reasoning_effort, request was " + quiet;
    assert !quiet.has("tools") && !quiet.has("tool_choice") : "R6.3 — a toolless request stays toolless, request was " + quiet;

    reload(props -> props.setProperty("claude.effort", "high"));
    var nemotron = composeWithTools(Models.NVIDIA_NEMOTRON_SUPER_3_120B, ToolChoice.required);
    assert nemotron.has("temperature") : "R4.1 — NVIDIA Nemotron keeps its temperature, request was " + nemotron;
    assert "required".equals(nemotron.optString("tool_choice", null)) : "R4.5 — NVIDIA Nemotron keeps the demand, request was " + nemotron;
    assert !nemotron.has("reasoning_effort") : "R4.2 — NVIDIA Nemotron takes no effort, request was " + nemotron;
}

// R4.5 — The BC shall demand a tool call only from a model that accepts a forced tool choice.
void demandsAToolCallOnlyWhereAccepted() {
    reload(_ -> {});
    var demanded = composeWithTools(Models.CLAUDE_5_OPUS, ToolChoice.required);
    var choice = demanded.optJSONObject("tool_choice");
    assert choice != null && "any".equals(choice.optString("type", null))
        : "R4.5 — Claude Opus 5 accepts the demand, expected tool_choice any, request was " + demanded;

    var leftToTheModel = composeWithTools(Models.CLAUDE_55_OPUS, ToolChoice.required);
    assert leftToTheModel.has("tools") : "R4.5 — the tools stay on the request, request was " + leftToTheModel;
    assert !leftToTheModel.has("tool_choice")
        : "R4.5 — Claude Opus 5.5 rejects the demand, expected no tool_choice, request was " + leftToTheModel;

    var auto = composeWithTools(Models.CLAUDE_5_OPUS, ToolChoice.auto);
    assert !auto.has("tool_choice") : "R4.5 — auto stays off the wire, request was " + auto;
}

JSONObject composeWithTools(Models model, ToolChoice toolChoice) {
    var messages = new JSONArray().put(new JSONObject().put("role", "user").put("content", "hi"));
    var tools = new JSONArray().put(new JSONObject()
            .put("name", "user_question")
            .put("description", "asks the user")
            .put("input_schema", new JSONObject().put("type", "object").put("properties", new JSONObject())));
    return ClaudeModels.composeRequest(model, "system", messages, tools, 0.5f, toolChoice);
}

JSONObject compose(Models model) {
    var messages = new JSONArray().put(new JSONObject().put("role", "user").put("content", "hi"));
    return ClaudeModels.composeRequest(model, "system", messages, 0.5f);
}

String captureConsole(Runnable action) {
    var buffer = new ByteArrayOutputStream();
    var original = System.out;
    System.setOut(new PrintStream(buffer, true, StandardCharsets.UTF_8));
    try {
        action.run();
    } finally {
        System.setOut(original);
    }
    return buffer.toString(StandardCharsets.UTF_8);
}

/// Repopulates ZCfg from system properties only — every key this BC reads is cleared first so
/// each case starts from a known-empty baseline, then the mutator sets just what it needs.
void reload(Consumer<Properties> mutator) {
    for (var key : List.of("llm.provider", "claude.model", "model", "claude.thinking", "claude.effort", "bedrock.region")) {
        System.clearProperty(key);
    }
    mutator.accept(System.getProperties());
    ZCfg.loadBaseConfig(APP);
}
