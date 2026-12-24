package airhacks.zsmith.llm.control;

import airhacks.zsmith.json.JSONArray;
import airhacks.zsmith.json.JSONObject;

import airhacks.zsmith.claude.control.Claude;
import airhacks.zsmith.configuration.control.ZCfg;
import airhacks.zsmith.decider.control.DeciderModel;
import airhacks.zsmith.fm.boundary.Fm;
import airhacks.zsmith.fm.control.ChatCompletions;
import airhacks.zsmith.lightmetal.control.LightMetal;
import airhacks.zsmith.llm.entity.LLMResponse;
import airhacks.zsmith.llm.entity.ToolChoice;
import airhacks.zsmith.logging.control.Log;
import airhacks.zsmith.openai.control.OpenAI;

public interface LLM {

    enum Provider {
        CLAUDE {
            @Override
            public JSONObject invoke(String system, JSONArray messages, JSONArray tools, float temperature, ToolChoice toolChoice) {
                return Claude.invoke(system, messages, tools, temperature, toolChoice);
            }

            @Override
            JSONObject emptyRequest(float temperature) {
                return Claude.requestWithoutConversation(temperature);
            }
        },
        BEDROCK {
            @Override
            public JSONObject invoke(String system, JSONArray messages, JSONArray tools, float temperature, ToolChoice toolChoice) {
                return Claude.invoke(system, messages, tools, temperature, toolChoice);
            }

            @Override
            JSONObject emptyRequest(float temperature) {
                return Claude.requestWithoutConversation(temperature);
            }
        },
        OPENAI {
            @Override
            public JSONObject invoke(String system, JSONArray messages, JSONArray tools, float temperature, ToolChoice toolChoice) {
                return OpenAI.invoke(system, messages, tools, temperature, toolChoice);
            }

            @Override
            JSONObject emptyRequest(float temperature) {
                return OpenAI.translateRequest("", new JSONArray(), null, temperature);
            }
        },
        LIGHTMETAL {
            @Override
            public JSONObject invoke(String system, JSONArray messages, JSONArray tools, float temperature, ToolChoice toolChoice) {
                return LightMetal.invoke(system, messages, tools, temperature, toolChoice);
            }

            @Override
            JSONObject emptyRequest(float temperature) {
                return LightMetal.anthropicPayload("", new JSONArray(), null, temperature);
            }
        },
        FM {
            @Override
            public JSONObject invoke(String system, JSONArray messages, JSONArray tools, float temperature, ToolChoice toolChoice) {
                return Fm.configured().invokeModel(system, messages, tools, temperature, toolChoice);
            }

            @Override
            JSONObject emptyRequest(float temperature) {
                return ChatCompletions.request("", new JSONArray(), null, temperature);
            }
        };

        public abstract JSONObject invoke(String system, JSONArray messages, JSONArray tools, float temperature, ToolChoice toolChoice);

        /// The request this provider would send with nothing to say, which leaves its settings.
        abstract JSONObject emptyRequest(float temperature);

        public static Provider fromConfig() {
            return select(LightMetal.available(), DeciderModel.configured().isPresent(),
                    ZCfg.string("llm.provider", null));
        }

        /// lightmetal.jar on the classpath selects lightmetal chat whatever is configured —
        /// unless a decider model is configured: lightmetal loads a decider or a generator,
        /// never both, so the jar is then there for the decider and the configuration decides.
        public static Provider select(boolean lightMetalChat, boolean deciderConfigured, String configured) {
            if (lightMetalChat && !deciderConfigured) {
                if (configured != null && !"lightmetal".equalsIgnoreCase(configured)) {
                    Log.agent("lightmetal.jar on classpath — overriding llm.provider=" + configured);
                }
                return LIGHTMETAL;
            }
            var provider = configured == null ? "claude" : configured;
            try {
                return Provider.valueOf(provider.toUpperCase());
            } catch (IllegalArgumentException e) {
                throw new IllegalStateException(
                        "unknown llm.provider '%s' — expected one of %s"
                                .formatted(provider, java.util.Arrays.toString(values())));
            }
        }
    }

    static LLMResponse invoke(String system, JSONArray messages, JSONArray tools, float temperature,
            ToolChoice toolChoice) {
        var response = Provider.fromConfig().invoke(system, messages, tools, temperature, toolChoice);
        ServedModel.capture(response);
        return LLMResponse.fromJSON(response);
    }

    /// The model settings a request goes out with. Read off the request itself rather than off
    /// the configuration, because a model that rejects a setting is never sent it.
    static JSONObject parameters(float temperature) {
        var parameters = Provider.fromConfig().emptyRequest(temperature);
        parameters.remove("system");
        parameters.remove("messages");
        return parameters;
    }

    static String providerName() {
        return Provider.fromConfig().name().toLowerCase();
    }

    /// The model name observed on the most recent LLM response — the model actually served,
    /// which can differ from the configured one (529 fallback, lightmetal's own config).
    static String servedModelName() {
        return ServedModel.last;
    }

    final class ServedModel {

        static volatile String last = "unknown";

        static void capture(JSONObject response) {
            var model = response.optString("model", "");
            if (!model.isBlank()) {
                last = model;
            }
        }
    }
}
