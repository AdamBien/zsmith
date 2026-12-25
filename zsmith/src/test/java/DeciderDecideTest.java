import static airhacks.zsmith.decider.Requirement.Rn.*;

import airhacks.zsmith.configuration.control.ZCfg;
import airhacks.zsmith.decider.Requirement;
import airhacks.zsmith.decider.boundary.Decider;
import airhacks.zsmith.decider.entity.Answer;
import airhacks.zsmith.decider.entity.Question;
import airhacks.zsmith.json.JSONObject;

/// Traces decider spec R2.1, R2.2, R2.3, R2.4, R2.5, R2.6, R2.7, R2.8, R2.9, R2.10, R2.11, R2.12, R2.13
/// — see src/main/java/airhacks/zsmith/decider/package-info.java
/// The decision provider is a function that keeps every request and answers RESPONSE.

static final String STATE = "Help! My payouts have been failing for 3 days.";

static final Question URGENT = Question.noul("urgent", "Does this convey urgency?");
static final Question TEAM = Question.choice("team", "Which team should handle this?",
        options("billing", "payments, payouts", "technical", "bugs, outages"));
static final Question ANGER = Question.score("anger", "How frustrated is the writer?", "calm", "frustrated", "furious");

static final String RESPONSE = """
        {"model": "strands-decider-test",
         "answers": {
           "urgent": {"type": "noul", "noul": 0.9966},
           "team":   {"type": "choice", "choice": "billing",
                      "probabilities": {"billing": 0.9633, "technical": 0.0367}, "confidence": 0.9266},
           "anger":  {"type": "score", "score": 1.19, "legend": {"0": "calm", "1": "frustrated", "2": "furious"},
                      "probabilities": {"0": 0.0016, "1": 0.8068, "2": 0.1916}, "confidence": 0.6036}},
         "usage": {"input_tokens": 238, "output_tokens": 3}, "latency_ms": 412.5}""";

/// What one question's answer has to be.
record Answered(Requirement.Rn req, String description, Answer expected) {}

/// What the one request of a decision has to carry.
record Sent(Requirement.Rn req, String description, String state, List<Question> questions,
        Predicate<JSONObject> expected) {}

void main() {
    ZCfg.loadBaseConfig("zsmith-test-decider-" + ProcessHandle.current().pid());

    answersInQuestionOrder();
    answersEveryType();
    reportsModelTokensAndTime();
    sendsTheRequestAsSubmitted();
    answersWhateverTheConfidence();
    failsWithTheReason();
}

void answersInQuestionOrder() {
    for (var questions : List.of(List.of(URGENT, TEAM, ANGER), List.of(ANGER, URGENT, TEAM), List.of(TEAM))) {
        var decision = Decider.of(request -> RESPONSE).decide(STATE, questions);
        var expected = questions.stream().map(Question::name).toList();
        var names = decision.answers().stream().map(Answer::name).toList();
        assert expected.equals(names) : "%s — %s: expected one answer per question in the order %s but got %s"
                .formatted(R2_1, R2_1.statement(), expected, names);
    }
}

void answersEveryType() {
    var decision = Decider.of(request -> RESPONSE).decide(STATE, URGENT, TEAM, ANGER);
    var answers = List.of(
            new Answered(R2_2, "a noul question", new Answer.Noul("urgent", 0.9966)),
            new Answered(R2_3, "a choice question", new Answer.Choice("team", "billing",
                    probabilities("billing", 0.9633, "technical", 0.0367), 0.9266)),
            new Answered(R2_4, "a score question", new Answer.Score("anger", 1.19,
                    probabilities("calm", 0.0016, "frustrated", 0.8068, "furious", 0.1916), 0.6036)));
    for (var c : answers) {
        var answer = decision.answer(c.expected().name());
        assert c.expected().equals(answer) : "%s — %s — %s: expected %s but got %s"
                .formatted(c.req(), c.req().statement(), c.description(), c.expected(), answer);
    }
    var levels = List.copyOf(((Answer.Score) decision.answer("anger")).probabilities().keySet());
    assert List.of("calm", "frustrated", "furious").equals(levels)
            : "%s — %s: expected the levels in rubric order but got %s".formatted(R2_4, R2_4.statement(), levels);
}

void reportsModelTokensAndTime() {
    var decision = Decider.of(request -> RESPONSE).decide(STATE, URGENT);
    assert "strands-decider-test".equals(decision.model()) && decision.inputTokens() == 238
            && decision.outputTokens() == 3 && Duration.ofNanos(412_500_000).equals(decision.elapsed())
            : "%s — %s: expected model, 238 in, 3 out and 412.5 ms but got %s"
                    .formatted(R2_5, R2_5.statement(), decision);
}

void sendsTheRequestAsSubmitted() {
    var all = List.of(URGENT, TEAM, ANGER);
    var oneOption = Question.choice("team", " ", options("billing", "payments"));
    var severity = Question.choice("team", "How severe is it?",
            options("low", "can wait", "medium", "this week", "high", "today", "critical", "now"));
    var sent = List.of(
            new Sent(R2_6, "the state and every question", STATE, all, request ->
                    STATE.equals(request.getString("state"))
                            && Set.of("urgent", "team", "anger").equals(request.getJSONObject("questions").keySet())),
            new Sent(R2_7, "name, type and instructions", STATE, all, request ->
                    "noul".equals(question(request, "urgent").getString("type"))
                            && "Does this convey urgency?".equals(question(request, "urgent").getString("instructions"))
                            && "choice".equals(question(request, "team").getString("type"))
                            && "score".equals(question(request, "anger").getString("type"))
                            && "How frustrated is the writer?".equals(question(request, "anger").getString("instructions"))),
            new Sent(R2_8, "every option with its description", STATE, all, request ->
                    Map.of("billing", "payments, payouts", "technical", "bugs, outages")
                            .equals(question(request, "team").getJSONObject("criteria").toMap())),
            new Sent(R2_8, "the options in the submitted order", STATE, List.of(severity), request ->
                    List.of("low", "medium", "high", "critical")
                            .equals(List.copyOf(question(request, "team").getJSONObject("criteria").keySet()))),
            new Sent(R2_9, "the levels in the submitted order", STATE, all, request ->
                    List.of("calm", "frustrated", "furious")
                            .equals(question(request, "anger").getJSONArray("criteria").toList())),
            new Sent(R2_11, "a blank state", "  ", List.of(URGENT), request ->
                    "  ".equals(request.getString("state"))),
            new Sent(R2_11, "a choice with one option and blank instructions", STATE, List.of(oneOption), request ->
                    " ".equals(question(request, "team").getString("instructions"))
                            && Map.of("billing", "payments").equals(question(request, "team").getJSONObject("criteria").toMap())),
            new Sent(R2_11, "no question", STATE, List.of(), request ->
                    request.getJSONObject("questions").isEmpty()));
    for (var c : sent) {
        var requests = new ArrayList<String>();
        Decider.of(request -> {
            requests.add(request);
            return RESPONSE;
        }).decide(c.state(), c.questions());
        assert requests.size() == 1 && c.expected().test(new JSONObject(requests.getFirst()))
                : "%s — %s — %s: expected one request carrying it but sent %s"
                        .formatted(c.req(), c.req().statement(), c.description(), requests);
    }
}

void answersWhateverTheConfidence() {
    var unsure = RESPONSE.replace("\"confidence\": 0.9266", "\"confidence\": 0.01");
    var answer = Decider.of(request -> unsure).decide(STATE, TEAM).answer("team");
    assert answer instanceof Answer.Choice choice && choice.confidence() == 0.01
            : "%s — %s: expected the answer at confidence 0.01 but got %s".formatted(R2_10, R2_10.statement(), answer);
}

void failsWithTheReason() {
    var calls = new AtomicInteger();
    var rejecting = Decider.of(request -> {
        calls.incrementAndGet();
        throw new IllegalArgumentException("question 'team': a choice needs at least 2 options");
    });
    try {
        var decision = rejecting.decide(STATE, TEAM);
        throw new AssertionError("%s — %s: expected the decision failed but got %s"
                .formatted(R2_12, R2_12.statement(), decision));
    } catch (IllegalStateException expected) {
        assert expected.getMessage().contains("question 'team': a choice needs at least 2 options") && calls.get() == 1
                : "%s — %s: expected lightmetal's message after one request but got [%s] after %d"
                        .formatted(R2_12, R2_12.statement(), expected.getMessage(), calls.get());
    }

    try {
        var decision = Decider.unavailable().decide(STATE, URGENT);
        throw new AssertionError("%s — %s: expected the decision failed but got %s"
                .formatted(R2_13, R2_13.statement(), decision));
    } catch (IllegalStateException expected) {
        assert expected.getMessage().contains("lightmetal.jar")
                : "%s — %s: expected the missing lightmetal.jar named but got [%s]"
                        .formatted(R2_13, R2_13.statement(), expected.getMessage());
    }
}

static JSONObject question(JSONObject request, String name) {
    return request.getJSONObject("questions").getJSONObject(name);
}

static Map<String, String> options(String... pairs) {
    var options = new LinkedHashMap<String, String>();
    for (var i = 0; i < pairs.length; i += 2) {
        options.put(pairs[i], pairs[i + 1]);
    }
    return options;
}

static Map<String, Double> probabilities(Object... pairs) {
    var probabilities = new LinkedHashMap<String, Double>();
    for (var i = 0; i < pairs.length; i += 2) {
        probabilities.put((String) pairs[i], (Double) pairs[i + 1]);
    }
    return probabilities;
}
