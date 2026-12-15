package airhacks.zsmith.dreaming.control;

import airhacks.zsmith.json.JSONArray;
import airhacks.zsmith.json.JSONObject;
import airhacks.zsmith.llm.control.LLM;
import airhacks.zsmith.llm.entity.LLMResponse;
import airhacks.zsmith.llm.entity.ToolChoice;

/// The one turn a dream costs, in the shape of [LLM#invoke].
@FunctionalInterface
public interface Model {

    /// Whichever provider `llm` is configured for.
    Model CONFIGURED = LLM::invoke;

    /// The stop reason a reply carries when the output limit cut it off.
    String CUT_OFF = "max_tokens";

    /// Low, because a dream reorganizes what is there rather than inventing.
    float TEMPERATURE = 0.2f;

    LLMResponse invoke(String system, JSONArray messages, JSONArray tools, float temperature, ToolChoice toolChoice);

    /// A fresh conversation holding the memories and transcripts as its only message and no
    /// tools. A reply cut off by the output limit is a failure: half a list of changes is
    /// not a smaller dream, it is an unknown one.
    default String answer(String instructions, String material) {
        var messages = new JSONArray().put(new JSONObject().put("role", "user").put("content", material));
        var response = invoke(instructions, messages, new JSONArray(), TEMPERATURE, ToolChoice.auto);
        if (CUT_OFF.equals(response.stopReason())) {
            throw new IllegalStateException("the answer of the model was cut off by its output limit");
        }
        return response.text();
    }
}
