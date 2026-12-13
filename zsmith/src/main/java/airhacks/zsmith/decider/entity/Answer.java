package airhacks.zsmith.decider.entity;

import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.Map;

import airhacks.zsmith.json.JSONObject;

/// The decider's answer to one question, named after the question it answers.
public sealed interface Answer {

    String name();

    /// The answer as one line an agent's model reads: name, type and chosen value,
    /// followed by the confidence where the answer carries one.
    String line();

    /// Yes or no, as the probability of yes.
    record Noul(String name, double probability) implements Answer {

        @Override
        public String line() {
            return "%s: noul %s".formatted(this.name, this.probability);
        }
    }

    /// The most likely option, with the probability of every option.
    record Choice(String name, String option, Map<String, Double> probabilities, double confidence)
            implements Answer {

        @Override
        public String line() {
            return "%s: choice %s (confidence %s)".formatted(this.name, this.option, this.confidence);
        }
    }

    /// The expected level on the rubric, counted from zero, with the probability of every level.
    record Score(String name, double level, Map<String, Double> probabilities, double confidence)
            implements Answer {

        @Override
        public String line() {
            return "%s: score %s (confidence %s)".formatted(this.name, this.level, this.confidence);
        }
    }

    /// Reads one answer of a Strands Decider response.
    static Answer fromJSON(String name, JSONObject json) {
        var type = json.optString("type", "");
        return switch (type) {
            case "noul" -> new Noul(name, json.getDouble("noul"));
            case "choice" -> new Choice(name, json.getString("choice"),
                    probabilities(json.optJSONObject("probabilities"), null), json.getDouble("confidence"));
            case "score" -> new Score(name, json.getDouble("score"),
                    probabilities(json.optJSONObject("probabilities"), json.optJSONObject("legend")),
                    json.getDouble("confidence"));
            default -> throw new IllegalStateException(
                    "answer '%s' carries the unknown type '%s'".formatted(name, type));
        };
    }

    /// The probabilities by option, or by level name where a legend translates the level's
    /// index. Levels keep the order of the rubric.
    private static Map<String, Double> probabilities(JSONObject probabilities, JSONObject legend) {
        var result = new LinkedHashMap<String, Double>();
        if (probabilities == null) {
            return result;
        }
        probabilities.keySet().stream()
                .sorted(legend == null ? Comparator.naturalOrder() : Comparator.comparingInt(Answer::index))
                .forEach(key -> result.put(legend == null ? key : legend.optString(key, key),
                        probabilities.getDouble(key)));
        return result;
    }

    private static int index(String level) {
        try {
            return Integer.parseInt(level);
        } catch (NumberFormatException e) {
            return Integer.MAX_VALUE;
        }
    }
}
