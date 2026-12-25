import static airhacks.zsmith.decider.Requirement.Rn.*;

import airhacks.zsmith.configuration.control.ZCfg;
import airhacks.zsmith.decider.Requirement;
import airhacks.zsmith.decider.boundary.Decider;
import airhacks.zsmith.json.JSONArray;
import airhacks.zsmith.json.JSONObject;
import airhacks.zsmith.tools.boundary.Tool;

/// Traces decider spec R4.1, R4.2, R4.3, R4.4, R4.5, R4.6 — see src/main/java/airhacks/zsmith/decider/package-info.java
/// The decision provider is a function that keeps every request and answers RESPONSE.

static final String STATE = "Help! My payouts have been failing for 3 days.";

static final String RESPONSE = """
        {"model": "strands-decider-test",
         "answers": {
           "urgent": {"type": "noul", "noul": 0.9966},
           "team":   {"type": "choice", "choice": "billing",
                      "probabilities": {"billing": 0.9633, "technical": 0.0367}, "confidence": 0.9266},
           "anger":  {"type": "score", "score": 1.19, "legend": {"0": "calm", "1": "frustrated", "2": "furious"},
                      "probabilities": {"0": 0.0016, "1": 0.8068, "2": 0.1916}, "confidence": 0.6036}},
         "usage": {"input_tokens": 238, "output_tokens": 3}, "latency_ms": 412.5}""";

/// A decider whose decision fails, and what the tool's answer has to say.
record Failing(Requirement.Rn req, String description, Decider decider, JSONObject input, String reason) {}

void main() {
    ZCfg.loadBaseConfig("zsmith-test-decider-" + ProcessHandle.current().pid());
    var requests = new ArrayList<String>();
    var tool = Decider.of(request -> {
        requests.add(request);
        return RESPONSE;
    }).tool();

    assert "decide".equals(tool.toolName()) && !tool.description().isBlank()
            && "decide".equals(tool.toToolDefinition().getString("name"))
            : "%s — %s: expected one handler named decide but got %s"
                    .formatted(R4_1, R4_1.statement(), tool.toToolDefinition());

    var properties = tool.inputSchema().getJSONObject("properties");
    var question = properties.getJSONObject("questions").getJSONObject("items").getJSONObject("properties");
    assert properties.has("state") && Set.of("name", "type", "instructions", "criteria").equals(question.keySet())
            : "%s — %s: expected a state and questions with name, type, instructions and criteria but got %s"
                    .formatted(R4_2, R4_2.statement(), tool.inputSchema());

    var answered = tool.execute(input());
    var request = new JSONObject(requests.getFirst());
    var questions = request.getJSONObject("questions");
    assert requests.size() == 1 && STATE.equals(request.getString("state"))
            && Set.of("anger", "urgent", "team").equals(questions.keySet())
            && List.of("calm", "frustrated", "furious").equals(questions.getJSONObject("anger").getJSONArray("criteria").toList())
            && "Does this convey urgency?".equals(questions.getJSONObject("urgent").getString("instructions"))
            : "%s — %s: expected the state and the three questions as one decision but sent %s"
                    .formatted(R4_3, R4_3.statement(), requests);

    tool.execute(new JSONObject("""
            {"state": "s", "questions": [{"name": "team", "type": "choice", "instructions": "How severe is it?",
              "criteria": {"low": "can wait", "medium": "this week", "high": "today", "critical": "now"}}]}"""));
    var options = List.copyOf(new JSONObject(requests.getLast()).getJSONObject("questions")
            .getJSONObject("team").getJSONObject("criteria").keySet());
    assert List.of("low", "medium", "high", "critical").equals(options)
            : "%s — %s: expected the options in the order the agent's model wrote them but sent %s"
                    .formatted(R4_3, R4_3.statement(), options);

    var lines = answered.lines().toList();
    assert lines.size() == 3 && lines.get(0).startsWith("anger: score 1.19")
            && lines.get(1).equals("urgent: noul 0.9966") && lines.get(2).startsWith("team: choice billing")
            : "%s — %s: expected name, type and chosen value, one line per question in question order, but got %s"
                    .formatted(R4_4, R4_4.statement(), lines);

    assert lines.get(0).endsWith("(confidence 0.6036)") && lines.get(2).endsWith("(confidence 0.9266)")
            && !lines.get(1).contains("confidence")
            : "%s — %s: expected the confidence on the score and the choice line only but got %s"
                    .formatted(R4_5, R4_5.statement(), lines);

    var failing = List.of(
            new Failing(R4_6, "lightmetal rejects the questions", Decider.of(sent -> {
                throw new IllegalArgumentException("question 'team': a choice needs at least 2 options");
            }), input(), "question 'team': a choice needs at least 2 options"),
            new Failing(R4_6, "lightmetal rejects a call without questions", Decider.of(sent -> {
                throw new IllegalArgumentException("no questions");
            }), new JSONObject().put("state", STATE), "no questions"),
            new Failing(R4_6, "the decider is unavailable", Decider.unavailable(), input(), "lightmetal.jar"));
    for (var c : failing) {
        var answer = c.decider().tool().execute(c.input());
        assert answer.contains(c.reason()) : "%s — %s — %s: expected the tool to answer the reason [%s] but got [%s]"
                .formatted(c.req(), c.req().statement(), c.description(), c.reason(), answer);
    }
}

/// The questions in an order that differs from the response's: anger, urgent, team.
static JSONObject input() {
    return new JSONObject()
            .put("state", STATE)
            .put("questions", new JSONArray()
                    .put(new JSONObject().put("name", "anger").put("type", "score")
                            .put("instructions", "How frustrated is the writer?")
                            .put("criteria", new JSONArray().put("calm").put("frustrated").put("furious")))
                    .put(new JSONObject().put("name", "urgent").put("type", "noul")
                            .put("instructions", "Does this convey urgency?"))
                    .put(new JSONObject().put("name", "team").put("type", "choice")
                            .put("instructions", "Which team should handle this?")
                            .put("criteria", new JSONObject().put("billing", "payments, payouts")
                                    .put("technical", "bugs, outages"))));
}
