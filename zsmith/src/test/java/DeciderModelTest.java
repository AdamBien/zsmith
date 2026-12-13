import static airhacks.zsmith.decider.Requirement.Rn.*;

import airhacks.zsmith.configuration.control.ZCfg;
import airhacks.zsmith.decider.Requirement;
import airhacks.zsmith.decider.boundary.Decider;
import airhacks.zsmith.decider.entity.Question;
import airhacks.zsmith.json.JSONObject;

/// Traces decider spec R3.1, R3.2 — see src/main/java/airhacks/zsmith/decider/package-info.java

static final String PROPERTY = "lightmetal.decider.model";
static final String RESPONSE = """
        {"model": "served", "answers": {"urgent": {"type": "noul", "noul": 0.5}},
         "usage": {"input_tokens": 1, "output_tokens": 1}, "latency_ms": 1}""";

/// A configured model name — null for none — and the model name every request has to carry.
record Named(Requirement.Rn req, String description, String configured, String sent) {}

void main() {
    var named = new ArrayList<Named>();
    named.add(new Named(R3_1, "a configured decider model", "strands-decider-12B-gemma4-v2-2611-Q8_0.gguf",
            "strands-decider-12B-gemma4-v2-2611-Q8_0.gguf"));
    named.add(new Named(R3_2, "no configured decider model", null, null));
    named.add(new Named(R3_2, "a blank decider model", " ", null));
    try {
        for (var c : named) {
            configure(c.configured());
            var requests = new ArrayList<String>();
            var decider = Decider.of(request -> {
                requests.add(request);
                return RESPONSE;
            });
            decider.decide("first", Question.noul("urgent", "Urgent?"));
            decider.decide("second", Question.noul("urgent", "Urgent?"));
            var sent = requests.stream().map(request -> new JSONObject(request).optString("model", null)).toList();
            assert sent.size() == 2 && sent.stream().allMatch(model -> Objects.equals(c.sent(), model))
                    : "%s — %s — %s: expected the model name [%s] on every request but sent %s"
                            .formatted(c.req(), c.req().statement(), c.description(), c.sent(), sent);
        }
    } finally {
        configure(null);
    }
}

static void configure(String model) {
    if (model == null) {
        System.clearProperty(PROPERTY);
    } else {
        System.setProperty(PROPERTY, model);
    }
    ZCfg.loadBaseConfig("zsmith-test-decider-" + ProcessHandle.current().pid());
}
