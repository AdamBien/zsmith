/// # Decider
/// > Answer typed questions about a text with a Strands Decider model that lightmetal runs in this process, for the code that builds an agent and for the agent's model as a tool.
///
/// ## Boundary
/// <!-- probing -->
/// - `check-availability` — answer whether decisions can be made, and the reason when they cannot
///
/// <!-- deciding -->
/// - `decide` — submit a state and typed questions, and answer one typed answer per question
///
/// <!-- composition -->
/// - `offer-decide-tool` — expose `decide` as a handler the agent's model may call
///
/// ## Requirements
///
/// ### R1: Check availability
/// - R1.1 — When the lightmetal decision provider is on the classpath, the BC shall answer that the decider is available.
/// - R1.2 — If the lightmetal decision provider is not on the classpath, then the BC shall answer that the decider is unavailable and name the missing `lightmetal.jar`.
///
/// ### R2: Decide
/// - R2.1 — When a state and at least one question are submitted, the BC shall answer one answer per question, in the order of the questions.
/// - R2.2 — When a noul question is answered, the BC shall answer the question's name and the probability of true.
/// - R2.3 — When a choice question is answered, the BC shall answer the question's name, the chosen option, the probability of every option and a confidence.
/// - R2.4 — When a score question is answered, the BC shall answer the question's name, the expected level, the probability of every level and a confidence.
/// - R2.5 — When a decision completes, the BC shall answer the name of the model that served it, the input and output tokens and the elapsed time.
/// - R2.6 — The BC shall send the state and every question of one decision in one request. _(why: the decider encodes the state once and reads every answer from that encoding)_
/// - R2.7 — The BC shall send each question with its name, its type and its instructions.
/// - R2.8 — The BC shall send a choice question with every option and the description of each option.
/// - R2.9 — The BC shall send a score question with its levels in the submitted order.
/// - R2.10 — The BC shall answer every answer, whatever its confidence. _(why: a threshold is the caller's policy)_
/// - R2.11 — The BC shall send a request as submitted, also when the state is blank or a question is malformed. _(why: lightmetal owns the rules of a valid request; a second copy here drifts)_
/// - R2.12 — If lightmetal rejects a request, then the BC shall fail the decision with lightmetal's message and not send the request again.
/// - R2.13 — If the decider is unavailable, then the BC shall fail the decision and name the missing `lightmetal.jar`.
///
/// ### R3: Name the decider model
/// - R3.1 — While `lightmetal.decider.model` is configured, the BC shall send that model name with every decision.
/// - R3.2 — While `lightmetal.decider.model` is not configured, the BC shall send no model name. _(why: lightmetal then applies its own model setting)_
///
/// ### R4: Offer decisions as a tool
/// - R4.1 — When the tool is requested, the BC shall expose one handler named `decide` that fulfils the published tool contract. _(why: an agent equips decisions the same way it equips file access)_
/// - R4.2 — The BC shall describe the tool's input as a state and named questions, each question with a type, instructions and criteria.
/// - R4.3 — When the agent's model calls the tool, the BC shall decide the submitted state and questions as one decision.
/// - R4.4 — When the decision completes, the BC shall answer the tool call with one line per question, in question order, with the question's name, its type and its chosen value.
/// - R4.5 — Where an answer carries a confidence, the BC shall add the confidence to that answer's line.
/// - R4.6 — If the decision fails, then the BC shall answer the tool call with the reason of the failure. _(why: the reason names every invalid question, so the agent's model can correct the call)_
///
/// ### R5: Record the decision
/// - R5.1 — When a decision completes, the BC shall record it with the run id, turn and depth it ran under, the model, the input and output tokens and the elapsed time.
/// - R5.2 — When a decision completes, the BC shall add its tokens to the tally of the run it ran under.
///
/// ### R6: Keep the decider warm
/// - R6.1 — While no decision has been submitted, the BC shall load no model.
/// - R6.2 — The BC shall send every decision of one process to the same decision provider. _(why: the provider keeps the loaded decider between decisions)_
/// - R6.3 — When the process ends, the BC shall release the decision provider.
///
/// ## Entities
/// - Availability, Question, Answer, Decision, DecisionEvent
///
/// ## Decisions
/// <!-- append-only confirmed choices with rejected alternatives; rationale, not contract — no test; supersede, never edit -->
/// - D1 — A decision is answered as typed answers. _(why: the caller branches on a chosen value and a confidence without parsing; rejected: handing the protocol's request and response text through unchanged)_
/// - D2 — lightmetal validates a request; the BC passes the rejection on. _(why: one source of rules, and the rejection already names every invalid question; rejected: validating state and questions here before the model is touched)_
/// - D3 — The agent's model writes the questions of a tool call. _(why: one generic tool needs no configuration beyond equipping it; rejected: named tools with a question set fixed by the script author, and offering both forms)_
/// - D4 — The decider model is named by the optional property `lightmetal.decider.model`. _(why: a user with a configured lightmetal needs no second setting, and the property doubles as the signal of system invariant S1; rejected: a mandatory property, and letting an explicit `llm.provider` overrule the classpath for every user)_
/// - D5 — A failed decision is the answer of the tool call, not a failed tool call. _(why: the model reads the reason and retries with corrected questions; rejected: failing the call and leaving the error result to `agent`)_
///
/// ## References
/// - [Strands Decider](https://github.com/strands-labs/strands-decider) — question types, answer and confidence shape (governs R2)
/// - [lightmetal — Strands Decider](https://github.com/AdamBien/lightmetal#strands-decider) — the in-process decision provider, its request and response, its rejections and its model resolution (governs R1, R2.11, R2.12, R3, R6)
///
/// ## Out of scope
/// <!-- weighed and deliberately excluded -->
/// - The rules of a valid request and the context window limit — lightmetal (D2)
/// - Thresholds, filtering and escalation on a confidence — the caller's policy
/// - Selecting the model provider of the reasoning loop — `llm`, bound by system invariant S1
/// - Running the reasoning loop on a lightmetal generator in the process that decides — lightmetal loads a decider or a generator, never both (system doc D6)
/// - Chat through lightmetal — the `lightmetal` package
/// - A decider served over the network
/// - Question sets fixed by the script author (D3)
/// - An explicit operation that unloads the decider before the process ends
/// - Enforcing the tool's permission and executing the tool call — `agent` and `tools`
/// - Checking that the model file and its readout exist before the first decision
/// - Loading, converting or installing a decider model; images in the state
package airhacks.zsmith.decider;
