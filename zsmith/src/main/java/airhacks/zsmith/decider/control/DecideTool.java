package airhacks.zsmith.decider.control;

import java.util.ArrayList;
import java.util.function.Function;
import java.util.stream.Collectors;

import airhacks.zsmith.decider.entity.Answer;
import airhacks.zsmith.json.JSONArray;
import airhacks.zsmith.json.JSONObject;
import airhacks.zsmith.tools.boundary.Tool;

/// The decision as a tool: the agent's model writes the state and the questions, and
/// reads one line per answer — or the reason the decision failed, so it can correct the call.
public interface DecideTool {

    String NAME = "decide";

    String DESCRIPTION = """
            Answer typed questions about a text with a local decision model: no text is generated, \
            every answer is read in one pass and carries a probability or a confidence between 0 and 1. \
            Use it to classify, route or score a text. Question types: 'noul' asks yes or no and answers \
            the probability of yes; 'choice' picks one option and needs 'criteria' as an object of \
            option name to option description; 'score' rates on an ordered rubric and needs 'criteria' \
            as an array of level names from lowest to highest, answering the expected level counted from 0. \
            Answers one line per question, in the order of the questions.""";

    static Tool of(Function<String, String> provider) {
        return Tool.of(NAME, DESCRIPTION, inputSchema(), input -> execute(provider, input));
    }

    static JSONObject inputSchema() {
        var question = new JSONObject()
                .put("type", "object")
                .put("properties", new JSONObject()
                        .put("name", new JSONObject().put("type", "string")
                                .put("description", "Unique name of the question; the answer line starts with it"))
                        .put("type", new JSONObject().put("type", "string")
                                .put("enum", new JSONArray().put("noul").put("choice").put("score"))
                                .put("description", "noul: yes or no, choice: one of named options, score: a level on an ordered rubric"))
                        .put("instructions", new JSONObject().put("type", "string")
                                .put("description", "The question to answer about the state"))
                        .put("criteria", new JSONObject()
                                .put("description", "choice: object of option name to option description; "
                                        + "score: array of level names from lowest to highest; noul: omit")))
                .put("required", new JSONArray().put("name").put("type").put("instructions"));
        return new JSONObject()
                .put("type", "object")
                .put("properties", new JSONObject()
                        .put("state", new JSONObject().put("type", "string")
                                .put("description", "The text the questions are about"))
                        .put("questions", new JSONObject().put("type", "array")
                                .put("description", "The questions, all answered from the same state")
                                .put("items", question)))
                .put("required", new JSONArray().put("state").put("questions"));
    }

    static String execute(Function<String, String> provider, JSONObject input) {
        try {
            var names = new ArrayList<String>();
            var questions = named(input.optJSONArray("questions"), names);
            var request = Decisions.request(input.has("state") ? String.valueOf(input.get("state")) : null, questions);
            return Decisions.decide(provider, request, names).answers().stream()
                    .map(Answer::line)
                    .collect(Collectors.joining("\n"));
        } catch (RuntimeException e) {
            return "Error: " + e.getMessage();
        }
    }

    /// The question list as the protocol's object of named questions, the names collected
    /// in the order the model wrote them. An entry that is no question keeps a name of its
    /// position, so the rejection can point at it.
    static JSONObject named(JSONArray questions, ArrayList<String> names) {
        if (questions == null) {
            return null;
        }
        var named = new JSONObject();
        for (var i = 0; i < questions.length(); i++) {
            var question = questions.optJSONObject(i);
            if (question == null) {
                named.put("question " + (i + 1), questions.get(i));
                continue;
            }
            var name = question.optString("name", "question " + (i + 1));
            var body = new JSONObject(question.toString());
            body.remove("name");
            named.put(name, body);
            names.add(name);
        }
        return named;
    }
}
