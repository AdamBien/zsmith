package airhacks.zsmith.claude.control;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.util.EnumSet;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

import airhacks.zsmith.json.JSONArray;
import airhacks.zsmith.json.JSONObject;

import airhacks.zsmith.claude.entity.ClaudeAPICallEvent;
import airhacks.zsmith.configuration.control.HttpTimeouts;
import airhacks.zsmith.configuration.control.ZCfg;
import airhacks.zsmith.correlation.control.Correlations;
import airhacks.zsmith.errors.control.Errors;
import airhacks.zsmith.telemetry.boundary.RunTally;
import airhacks.zsmith.telemetry.entity.TokenUsage;
import airhacks.zsmith.llm.entity.ToolChoice;
import airhacks.zsmith.logging.control.Log;
import airhacks.zsmith.openai.control.OpenAI;
import airhacks.zsmith.Concern;
import static airhacks.zsmith.Concern.Kind.EXTERNAL_SYSTEM;



@Concern(EXTERNAL_SYSTEM)
public interface Claude {

    Models defaultModel = Models.CLAUDE_5_OPUS;
    String fallbackModelName = "claude-sonnet-4-7";

    static String apiKey() {
        if (bedrock()) {
            var bedrockKey = ZCfg.string("bedrock.api.key", null);
            if (bedrockKey != null && !bedrockKey.isBlank()) {
                return bedrockKey;
            }
        }
        return ZCfg.requiredString("anthropic.api.key");
    }

    String bedrockVersion = "2023-06-01";

    static String apiVersion() {
        if (bedrock()) {
            return ZCfg.string("anthropic.version", bedrockVersion);
        }
        return ZCfg.requiredString("anthropic.version");
    }

    /// Amazon Bedrock Mantle's `bedrock-mantle` endpoint is almost entirely conventional:
    /// the only variable parts are the region, the model, and the API key. Selecting
    /// `llm.provider=bedrock` switches on convention-over-configuration — the scheme,
    /// host pattern, path, anthropic-version, and the `anthropic.` model prefix are all
    /// derived, so the same properties file can hold both the native Anthropic and the Bedrock
    /// configuration and flip between them with a single key.
    ///
    /// @see <a href="https://docs.aws.amazon.com/bedrock/latest/userguide/endpoints.html">Amazon Bedrock endpoints</a>
    static boolean bedrock() {
        return "bedrock".equalsIgnoreCase(ZCfg.string("llm.provider", "claude"));
    }

    static String bedrockRegion() {
        return ZCfg.requiredString("bedrock.region");
    }

    /// A single Bedrock-namespaced project/workspace id mapped to whichever header the active
    /// wire expects — `anthropic-workspace-id` on the Messages route, `openai-project` on the
    /// Chat Completions route — so one properties file serves both Bedrock model families when
    /// the model (and thus the wire) is flipped. Used only as a fallback behind the wire-native
    /// `anthropic.workspace.id` / `openai.project` keys, mirroring how `bedrock.api.key` falls
    /// back from `anthropic.api.key`.
    static String bedrockProjectId() {
        return ZCfg.string("bedrock.project.id", null);
    }

    /// The project/workspace HTTP header carried alongside the auth credentials.
    record ProjectHeader(String name, String value) {}

    /// Resolves the project/workspace header for the given wire, or empty when unconfigured.
    /// The header *name* is dictated by the wire — Bedrock Mantle's Messages route expects
    /// `anthropic-workspace-id` and rejects `openai-project`, while its Chat Completions route
    /// expects the opposite. The *value* comes from the wire-native key
    /// (`anthropic.workspace.id` / `openai.project`), falling back to the shared
    /// [#bedrockProjectId()] so one properties file serves both Bedrock model families.
    ///
    /// The fallback only applies while [#bedrock()] is active. A Bedrock project id is
    /// meaningless to the native Anthropic API, and a global `bedrock.project.id` outlives an
    /// agent-level `llm.provider=claude` override — sending it on to `api.anthropic.com` is what
    /// produces `anthropic-workspace-id header must be a valid workspace ID`. An explicitly set
    /// `anthropic.workspace.id` is still honoured on every route, because that key names a real
    /// Anthropic workspace.
    static Optional<ProjectHeader> projectHeader(Wire wire) {
        var name = wire == Wire.OPENAI ? "openai-project" : "anthropic-workspace-id";
        var key = wire == Wire.OPENAI ? "openai.project" : "anthropic.workspace.id";
        var value = ZCfg.string(key, bedrock() ? bedrockProjectId() : null);
        if (value == null || value.isBlank()) {
            return Optional.empty();
        }
        return Optional.of(new ProjectHeader(name, value));
    }

    /// What a model accepts on the wire. `FORCED_TOOL_CHOICE` is `tool_choice: any`, which the
    /// 5.5 generation answers with 400 — the opening turn's demand is left out for such a model.
    enum Capability { TEMPERATURE, EFFORT, ADAPTIVE_THINKING, FORCED_TOOL_CHOICE }

    /// The HTTP wire format a model speaks. `ANTHROPIC` is the native Messages API
    /// (`/anthropic/v1/messages`); `OPENAI` is the OpenAI-compatible Chat Completions API
    /// (`/openai/v1/chat/completions`) that Bedrock Mantle exposes for non-Anthropic models
    /// such as NVIDIA Nemotron. The protocol is a property of the model, not of the provider:
    /// on the same Bedrock Mantle host an Opus model is `ANTHROPIC` while Nemotron is `OPENAI`.
    enum Wire { ANTHROPIC, OPENAI }

    /// The Bedrock host a model is served from. `MANTLE` is `bedrock-mantle.<region>.api.aws`;
    /// `RUNTIME` is `bedrock-runtime.<region>.amazonaws.com`, the only one that routes the
    /// cross-Region inference profiles (`global.`, `us.`) through which Amazon Ergo-1.0 is offered.
    ///
    /// @see <a href="https://docs.aws.amazon.com/bedrock/latest/userguide/endpoints.html">Inference endpoints</a>
    enum BedrockEndpoint { MANTLE, RUNTIME }

    /// The model catalog, declared newest release first: a partial name that matches several
    /// entries (`opus`) resolves to the first, so it always means the current generation.
    enum Models {
        CLAUDE_55_OPUS("claude-opus-5-5", "claude-opus-5", 64_000, EnumSet.of(Capability.EFFORT, Capability.ADAPTIVE_THINKING), Wire.ANTHROPIC),
        CLAUDE_5_OPUS("claude-opus-5", "claude-opus-4-8", 64_000, EnumSet.of(Capability.EFFORT, Capability.ADAPTIVE_THINKING, Capability.FORCED_TOOL_CHOICE), Wire.ANTHROPIC),
        CLAUDE_48_OPUS("claude-opus-4-8", Claude.fallbackModelName, 32_000, EnumSet.of(Capability.EFFORT, Capability.ADAPTIVE_THINKING, Capability.FORCED_TOOL_CHOICE), Wire.ANTHROPIC),
        CLAUDE_47_OPUS("claude-opus-4-7", Claude.fallbackModelName, 32_000, EnumSet.of(Capability.EFFORT, Capability.ADAPTIVE_THINKING, Capability.FORCED_TOOL_CHOICE), Wire.ANTHROPIC),
        CLAUDE_46_OPUS("claude-opus-4-6", Claude.fallbackModelName, 32_000, EnumSet.of(Capability.EFFORT, Capability.ADAPTIVE_THINKING, Capability.FORCED_TOOL_CHOICE), Wire.ANTHROPIC),
        CLAUDE_46_SONNET(Claude.fallbackModelName, Claude.fallbackModelName, 64_000, EnumSet.allOf(Capability.class), Wire.ANTHROPIC),
        NVIDIA_NEMOTRON_SUPER_3_120B("nvidia.nemotron-super-3-120b", "nvidia.nemotron-super-3-120b", 32_000, EnumSet.of(Capability.TEMPERATURE, Capability.FORCED_TOOL_CHOICE), Wire.OPENAI),
        AMAZON_ERGO_1_0("amazon.ergo-1.0", "amazon.ergo-1.0", 32_000, EnumSet.of(Capability.EFFORT), Wire.OPENAI);

        private String modelName;
        private String fallbackModelName;
        private int maxTokens;
        private EnumSet<Capability> capabilities;
        private Wire wire;

        Models(String modelName, String fallbackModelName, int maxTokens, EnumSet<Capability> capabilities, Wire wire) {
            this.modelName = modelName;
            this.fallbackModelName = fallbackModelName;
            this.maxTokens = maxTokens;
            this.capabilities = capabilities;
            this.wire = wire;
        }

        public String modelName() {
            return this.modelName;
        }

        public String fallbackModelName(){
            return this.fallbackModelName;
        }

        public boolean supports(Capability capability) {
            return this.capabilities.contains(capability);
        }

        public Wire wire() {
            return this.wire;
        }

        public int maxTokens() {
            return this.maxTokens;
        }

        /// Amazon Ergo-1.0 is offered through cross-Region inference only, which `bedrock-mantle`
        /// does not route; every other catalog model stays on `bedrock-mantle`.
        public BedrockEndpoint bedrockEndpoint() {
            return switch (this) {
                case AMAZON_ERGO_1_0 -> BedrockEndpoint.RUNTIME;
                default -> BedrockEndpoint.MANTLE;
            };
        }

        /// Whether the model has to be addressed through a cross-Region inference profile:
        /// Bedrock answers the bare `amazon.ergo-1.0` with `400 … in-region isn't supported`.
        boolean crossRegionOnly() {
            return bedrockEndpoint() == BedrockEndpoint.RUNTIME;
        }

        boolean matches(String partialName) {
            return this.modelName
                    .toLowerCase()
                    .contains(partialName.toLowerCase());
        }

        boolean named(String name) {
            return this.modelName.equalsIgnoreCase(name);
        }

        /// The cross-Region inference profile prefixes Bedrock puts in front of a model id:
        /// `global.amazon.ergo-1.0`, `us.anthropic.claude-opus-5`.
        ///
        /// @see <a href="https://docs.aws.amazon.com/bedrock/latest/userguide/cross-region-inference.html">Cross-Region inference</a>
        static final Set<String> inferenceProfiles = Set.of("global.", "us.", "eu.", "apac.", "jp.", "au.", "ca.", "us-gov.");

        static boolean carriesInferenceProfile(String name) {
            return inferenceProfiles.stream().anyMatch(prefix -> startsWithIgnoreCase(name, prefix));
        }

        static boolean startsWithIgnoreCase(String name, String prefix) {
            return name.regionMatches(true, 0, prefix, 0, prefix.length());
        }

        /// The Anthropic namespace Bedrock expects (`anthropic.claude-opus-5-5`) is the one
        /// [Claude#modelName(Models)] adds itself, and the inference profile (`global.`, `us.`)
        /// is the routing Bedrock puts in front of it, so a name carrying either still names
        /// the entry.
        static String withoutNamespace(String name) {
            var bare = inferenceProfiles.stream()
                    .filter(prefix -> startsWithIgnoreCase(name, prefix))
                    .findFirst()
                    .map(prefix -> name.substring(prefix.length()))
                    .orElse(name);
            var namespace = "anthropic.";
            return startsWithIgnoreCase(bare, namespace)
                    ? bare.substring(namespace.length())
                    : bare;
        }

        public static Models fromSystemProperty() {
            var modelInput = System.getProperty("model");
            return fromPartialMatch(modelInput)
            .orElse(defaultModel);
        }

        /// An exact name wins, so `claude-opus-5` keeps meaning Claude Opus 5 although
        /// `claude-opus-5-5` contains it; otherwise the first match in declaration order, so an
        /// ambiguous partial resolves to the most recently released model.
        public static Optional<Models> fromPartialMatch(String partialName) {
            if (partialName == null)
                return Optional.empty();
            var name = withoutNamespace(partialName);
            return Stream.of(values())
                    .filter(model -> model.named(name))
                    .findFirst()
                    .or(() -> Stream.of(values())
                            .filter(model -> model.matches(name))
                            .findFirst());
        }
    }

    Models currentModel = selectedModel();

    /// Resolves the active model from the `claude.model` configuration first, then the `-Dmodel`
    /// system property, then the default. The configured name has to win because it drives more
    /// than the request's `model` field — it selects the wire protocol, token budget, and
    /// capabilities; deriving those from a stale default while sending a different model id is
    /// what produces "model does not support this API" errors on Bedrock Mantle.
    static Models selectedModel() {
        var configured = ZCfg.string("claude.model", null);
        return Models.fromPartialMatch(configured)
                .orElseGet(Models::fromSystemProperty);
    }

    static URI endpoint() {
        return endpoint(currentModel);
    }

    /// The Bedrock host comes from the model: `bedrock-runtime` for one offered through
    /// cross-Region inference only, `bedrock-mantle` for the rest. The OpenAI-compatible route
    /// sits under `/openai/v1` on `bedrock-runtime` and under `/v1` on `bedrock-mantle`.
    static URI endpoint(Models model) {
        if (bedrock()) {
            var region = bedrockRegion().trim();
            var openAI = model.wire() == Wire.OPENAI;
            return switch (model.bedrockEndpoint()) {
                case RUNTIME -> URI.create("https://bedrock-runtime.%s.amazonaws.com/%s"
                        .formatted(region, openAI ? "openai/v1/chat/completions" : "anthropic/v1/messages"));
                case MANTLE -> URI.create("https://bedrock-mantle.%s.api.aws/%s"
                        .formatted(region, openAI ? "v1/chat/completions" : "anthropic/v1/messages"));
            };
        }
        var scheme = ZCfg.string("claude.scheme", "https");
        var host = ZCfg.string("claude.host", "api.anthropic.com");
        var port = ZCfg.integer("claude.port", -1);
        var path = ZCfg.string("claude.path", "/v1/messages");
        var authority = port > 0 ? host + ":" + port : host;
        return URI.create("%s://%s%s".formatted(scheme, authority, path));
    }

    /// The name the model is sent under. A configured `claude.model` is sent as given, even when
    /// it names nothing in the catalog, so an uncatalogued model stays reachable. On Bedrock a
    /// bare name gets the Anthropic namespace, and a model offered through cross-Region inference
    /// only gets the global profile, unless the configured name already picks one (`us.`).
    static String modelName(Models model) {
        var name = ZCfg.string("claude.model", model.modelName());
        if (!bedrock()) {
            return name;
        }
        if (!name.contains(".")) {
            return "anthropic." + name;
        }
        if (model.crossRegionOnly() && !Models.carriesInferenceProfile(name)) {
            return "global." + name;
        }
        return name;
    }

    static JSONObject invoke(String system, JSONArray messages, JSONArray tools, float temperature,
            ToolChoice toolChoice) {
        if (currentModel.wire() == Wire.OPENAI) {
            return invokeOpenAICompatible(system, messages, tools, temperature, toolChoice);
        }
        var payload = claudeRequest(currentModel, messages, tools, temperature, system, toolChoice).toString();
        Log.request(payload);
        Log.llm(">> " + payload);
        var answer = invoke(payload);
        Log.response(answer);
        Log.llm("<< " + answer);
        return new JSONObject(answer);
    }

    /// Routes models that speak [Wire#OPENAI] (e.g. NVIDIA Nemotron on Bedrock Mantle's
    /// OpenAI-compatible Chat Completions surface) through the [OpenAI] translators so the rest
    /// of the agent stays Anthropic-native: the request is translated to OpenAI shape, sent over
    /// the same Bedrock transport as the native path, and the response is translated back to the
    /// Anthropic Messages shape callers expect.
    static JSONObject invokeOpenAICompatible(String system, JSONArray messages, JSONArray tools, float temperature,
            ToolChoice toolChoice) {
        var payload = openAIRequest(currentModel, messages, tools, temperature, system, toolChoice).toString();
        Log.request(payload);
        Log.llm(">> " + payload);
        var answer = invoke(payload);
        var anthropicResponse = OpenAI.translateResponse(new JSONObject(answer));
        var responseString = anthropicResponse.toString();
        Log.response(responseString);
        Log.llm("<< " + responseString);
        return anthropicResponse;
    }

    public static JSONObject invoke(String system, String user, float temperature) {
        var enclosedPrompt = messagePrompt(user);
        Log.request(enclosedPrompt.toString());
        var payloadJSON = Claude.claudeMessage(currentModel, enclosedPrompt, temperature, system);
        payloadJSON.put("model", modelName(currentModel));
        var payload = payloadJSON.toString();
        Log.request(payload);
        Log.llm(">> " + payload);
        var answer = invoke(payload);
        Log.response(answer);
        Log.llm("<< " + answer);
        return new JSONObject(answer);
    }

    /// The request body for one model, carrying only the settings that model accepts.
    static JSONObject claudeMessage(Models model, JSONArray messages, float temperature, String system) {
        var payload = new JSONObject()
                .put("max_tokens", model.maxTokens())
                .put("messages", CacheControl.messages(messages))
                .put("system", CacheControl.system(system));
        if (model.supports(Capability.TEMPERATURE)) {
            payload.put("temperature", temperature);
        }
        var thinking = thinkingConfig(model);
        if (thinking != null) {
            payload.put("thinking", thinking);
        }
        var outputConfig = outputConfig(model);
        if (outputConfig != null) {
            payload.put("output_config", outputConfig);
        }
        return payload;
    }

    /// The full request body: the settings the model accepts, its wire name, and the tools with
    /// the turn's tool choice. A demanded tool call (`tool_choice: any`) goes only to a model that
    /// accepts a forced tool choice; the 5.5 generation answers it with 400, so there the opening
    /// turn is left to the model like every later one.
    static JSONObject claudeRequest(Models model, JSONArray messages, JSONArray tools, float temperature,
            String system, ToolChoice toolChoice) {
        var payload = claudeMessage(model, messages, temperature, system);
        payload.put("model", modelName(model));
        if (tools != null && !tools.isEmpty()) {
            payload.put("tools", tools);
            if (toolChoice == ToolChoice.required && model.supports(Capability.FORCED_TOOL_CHOICE)) {
                payload.put("tool_choice", new JSONObject().put("type", "any"));
            }
        }
        return payload;
    }

    /// The Chat Completions body for a model on the OpenAI-compatible wire: translated by
    /// `openai`, then trimmed to what the model accepts. Temperature stays only where the model
    /// samples, the demanded tool call only where it is accepted, and a configured effort goes
    /// out as `reasoning_effort` where the model reasons — Amazon Ergo-1.0 takes the same
    /// `low` … `max` vocabulary as `claude.effort`.
    static JSONObject openAIRequest(Models model, JSONArray messages, JSONArray tools, float temperature,
            String system, ToolChoice toolChoice) {
        var payload = OpenAI.translateRequest(system, messages, tools, temperature, modelName(model),
                model.maxTokens(), toolChoice);
        if (!model.supports(Capability.TEMPERATURE)) {
            payload.remove("temperature");
        }
        if (!model.supports(Capability.FORCED_TOOL_CHOICE)) {
            payload.remove("tool_choice");
        }
        var effort = effort();
        if (model.supports(Capability.EFFORT) && !effort.isBlank()) {
            payload.put("reasoning_effort", effort);
        }
        return payload;
    }

    /// What the current model is asked with on either wire when there is nothing to ask: the
    /// settings alone.
    static JSONObject requestWithoutConversation(float temperature) {
        var none = new JSONArray();
        return currentModel.wire() == Wire.OPENAI
                ? openAIRequest(currentModel, none, none, temperature, "", ToolChoice.auto)
                : claudeRequest(currentModel, none, none, temperature, "", ToolChoice.auto);
    }

    static JSONObject thinkingConfig(Models model) {
        if (!model.supports(Capability.ADAPTIVE_THINKING)) return null;
        var mode = ZCfg.string("claude.thinking", null);
        if (mode == null || mode.isBlank()) return null;
        if (refusesDisabledThinking(model, mode)) {
            Log.warning("%s rejects thinking=%s at effort=%s — sending without a thinking mode, adaptive thinking applies"
                    .formatted(model.modelName(), mode, effort().isBlank() ? "default" : effort()));
            return null;
        }
        var thinking = new JSONObject().put("type", mode);
        var display = ZCfg.string("claude.thinking.display", null);
        if (display != null && !display.isBlank() && "adaptive".equals(mode)) {
            thinking.put("display", display);
        }
        return thinking;
    }

    /// Claude Opus 5 thinks by default and accepts `thinking: disabled` only up to `high` effort;
    /// above that the API answers 400. Claude Opus 5.5 answers 400 at every effort. Omitting the
    /// thinking mode lets the request go through with adaptive thinking, which is what the model
    /// does on its own anyway.
    static boolean refusesDisabledThinking(Models model, String thinkingMode) {
        if (!"disabled".equals(thinkingMode)) {
            return false;
        }
        return switch (model) {
            case CLAUDE_55_OPUS -> true;
            case CLAUDE_5_OPUS -> Set.of("xhigh", "max").contains(effort());
            default -> false;
        };
    }

    static String effort() {
        return ZCfg.string("claude.effort", "");
    }

    static JSONObject outputConfig(Models model) {
        if (!model.supports(Capability.EFFORT)) return null;
        var effort = effort();
        if (effort.isBlank()) return null;
        return new JSONObject().put("effort", effort);
    }

    static JSONArray messagePrompt(String user) {
        return new JSONArray()
                .put(message("user", user));

    }

    static JSONObject message(String role, String content) {
        return new JSONObject()
                .put("role", role)
                .put("content", content);
    }

    /*
     * curl https://api.anthropic.com/v1/messages --header "x-api-key: YOUR_API_KEY"
     * ...
     */
    static String invoke(String message) {
        Log.agent("requesting claude model: %s".formatted(currentModel.modelName()));
        var body = sendInstrumented(message, currentModel.modelName(), 1);
        if (body.statusCode() == 529) {
            Log.error("claude is overloaded, retrying with fallback model: %s".formatted(currentModel.fallbackModelName()));
            var fallbackMessage = replaceModel(message, currentModel.modelName(), currentModel.fallbackModelName());
            body = sendInstrumented(fallbackMessage, currentModel.fallbackModelName(), 2);
        }
        if (body.statusCode() != 200) {
            throw new IllegalStateException("claude API error %d at %s: %s".formatted(body.statusCode(), endpoint(), body.body()));
        }
        return body.body();
    }

    static HttpResponse<String> sendInstrumented(String message, String model, int attempt) {
        var correlation = Correlations.current();
        var event = ClaudeAPICallEvent.of(correlation, model, attempt);
        event.cacheTtlSeconds = (int) CacheControl.timeToLive().toSeconds();
        event.begin();
        try {
            var response = send(message);
            event.statusCode = response.statusCode();
            populateUsage(event, response);
            logTokens(event);
            RunTally.tally(correlation.runId(), new TokenUsage(event.inputTokens, event.outputTokens,
                    event.cacheReadTokens, event.cacheCreationTokens));
            return response;
        } catch (RuntimeException e) {
            event.errorType = Errors.kind(e);
            throw e;
        } finally {
            if (event.shouldCommit()) {
                event.commit();
            }
        }
    }

    static void logTokens(ClaudeAPICallEvent event) {
        if (event.statusCode != 200) return;
        var max = currentModel.maxTokens();
        var headroom = max - event.outputTokens;
        Log.tokens("in=%d out=%d/%d (headroom=%d) cache_read=%d cache_create=%d".formatted(
            event.inputTokens, event.outputTokens, max, headroom,
            event.cacheReadTokens, event.cacheCreationTokens));
        if (event.outputTokens >= max * 0.9) {
            Log.warning("output tokens (%d) at %.0f%% of max (%d) — response may be truncated"
                .formatted(event.outputTokens, 100.0 * event.outputTokens / max, max));
        }
    }

    static void populateUsage(ClaudeAPICallEvent event, HttpResponse<String> response) {
        if (response.statusCode() != 200) {
            return;
        }
        try {
            var json = new JSONObject(response.body());
            event.stopReason = currentModel.wire() == Wire.OPENAI
                    ? OpenAI.stopReason(json)
                    : json.optString("stop_reason", null);
            var servedModel = json.optString("model", null);
            if (servedModel != null && !servedModel.isBlank()) {
                Log.agent("served by claude model: %s".formatted(servedModel));
                event.model = servedModel;
            }
            var usage = json.optJSONObject("usage");
            if (usage != null && currentModel.wire() == Wire.OPENAI) {
                event.inputTokens = usage.optInt("prompt_tokens");
                event.outputTokens = usage.optInt("completion_tokens");
                var promptDetails = usage.optJSONObject("prompt_tokens_details");
                if (promptDetails != null) {
                    event.cacheReadTokens = promptDetails.optInt("cached_tokens");
                }
            } else if (usage != null) {
                event.inputTokens = usage.optInt("input_tokens");
                event.outputTokens = usage.optInt("output_tokens");
                event.cacheReadTokens = usage.optInt("cache_read_input_tokens");
                event.cacheCreationTokens = usage.optInt("cache_creation_input_tokens");
            }
        } catch (RuntimeException e) {
            event.errorType = Errors.kind(e);
        }
    }

    static String replaceModel(String message, String originalModel, String fallbackModel) {
        return message.replace(originalModel, fallbackModel);
    }

    static HttpResponse<String> send(String message) {
        var uri = endpoint();
        Log.agent("claude endpoint: " + uri);
        var builder = HttpRequest.newBuilder(uri)
                .timeout(HttpTimeouts.requestTimeout())
                .POST(BodyPublishers.ofString(message))
                .header("content-type", "application/json");
        if (currentModel.wire() == Wire.OPENAI) {
            builder.header("Authorization", "Bearer " + apiKey());
        } else {
            var authHeader = ZCfg.string("anthropic.auth.header", "x-api-key");
            builder.header(authHeader, apiKey())
                    .header("anthropic-version", apiVersion());
        }
        projectHeader(currentModel.wire())
                .ifPresent(header -> builder.header(header.name(), header.value()));
        var request = builder.build();
        try {
            return HttpTimeouts.client().send(request, BodyHandlers.ofString());
        } catch (IOException | InterruptedException e) {
            Log.error(e.getMessage());
            throw new IllegalStateException("cannot communicate with claude", e);
        }
    }

}
