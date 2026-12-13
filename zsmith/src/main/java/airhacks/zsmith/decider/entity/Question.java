package airhacks.zsmith.decider.entity;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import airhacks.zsmith.json.JSONArray;
import airhacks.zsmith.json.JSONObject;

/// One typed question about a state. A noul question asks yes or no, a choice question
/// asks for one of its options — each option with a description — and a score question
/// asks for a level on its ordered rubric.
///
/// Nothing is validated here: lightmetal owns the rules of a valid question.
public record Question(String name, Type type, String instructions, Map<String, String> options,
        List<String> levels) {

    public enum Type {
        noul, choice, score
    }

    public static Question noul(String name, String instructions) {
        return new Question(name, Type.noul, instructions, Map.of(), List.of());
    }

    /// The options keep the order of the given map.
    public static Question choice(String name, String instructions, Map<String, String> options) {
        return new Question(name, Type.choice, instructions, new LinkedHashMap<>(options), List.of());
    }

    public static Question score(String name, String instructions, String... levels) {
        return new Question(name, Type.score, instructions, Map.of(), List.of(levels));
    }

    /// The question as the Strands Decider protocol carries it under its name.
    public JSONObject toJSON() {
        var json = new JSONObject()
                .put("type", this.type.name())
                .put("instructions", this.instructions);
        switch (this.type) {
            case choice -> json.put("criteria", new JSONObject(this.options));
            case score -> json.put("criteria", new JSONArray(this.levels));
            case noul -> { }
        }
        return json;
    }
}
