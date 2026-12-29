/// # Agent
/// > Run an LLM-driven reasoning loop: converse, execute tools, and return the final answer.
///
/// ## Boundary
/// - `create-agent` — construct a named agent with a system prompt and configured defaults
/// - `equip-tools` — register tool handlers the LLM may invoke
/// - `equip-skills` — attach a skill catalog, loadable on demand
/// - `equip-episodic-memory` — attach persistent memories with store and recall
/// - `delegate-to-sub-agent` — expose a child agent as a tool
/// - `serve-http` — expose chat over per-session HTTP
/// - `serve-agentcore` — expose per-session chat through the AWS AgentCore runtime contract
/// - `chat` — run the reasoning loop for a user message and return the final answer
/// - `converse` — run the reasoning loop for a user message and return the final answer with the reason the loop ended
/// - `act` — run the reasoning loop without a user message
/// - `rate-run` — record whether the latest run did its task
/// - `clear-memory` — discard the conversation history
/// - `report-version` — expose the framework version
///
/// ## Requirements
/// ### R1: Create an agent
/// - R1.1 — When an agent is created, the BC shall resolve name, system prompt, iteration limit, and temperature from the provided values, falling back to configuration defaults.
/// - R1.2 — Where a persisted system prompt exists for the agent name, the BC shall prefer it over the provided prompt. _(why: prompts are engineered and versioned outside the code)_
/// - R1.3 — When an agent is created with a name, the BC shall load that agent's named configuration.
///
/// ### R2: Converse
/// - R2.1 — When a user message is submitted, the BC shall record it in conversation memory and invoke the LLM with the system prompt, the conversation, and all registered tool definitions.
/// - R2.2 — While the LLM requests tool use, the BC shall execute the requested tools, record the results in conversation memory, and re-invoke the LLM.
/// - R2.3 — When the LLM responds without requesting tools, the BC shall record and return the assistant text as the final answer.
/// - R2.4 — If the iteration limit is reached before a final answer, then the BC shall stop the loop and report that the limit was reached.
/// - R2.5 — If the conversation loop fails, then the BC shall return a summarized error instead of propagating the failure. _(why: an agent embedded in a script must degrade to text, not stack traces)_
/// - R2.6 — If a chat is requested without a message, then the BC shall reject the request.
/// - R2.7 — When acting without a user message, the BC shall run the conversation with a generic go trigger.
/// - R2.8 — The BC shall emit an observable turn event for every loop iteration.
/// - R2.9 — The BC shall give every turn of one conversation the same run identifier, and where the conversation was started by a delegating run, shall record that run and its depth on each turn. _(why: the events of a run are only joinable if they share a key, and a delegated run is otherwise orphaned)_
/// - R2.10 — Where transcript storage is enabled, the BC shall store the conversation under the run identifier when the loop ends. _(why: the events carry the key, not the content — the content has to be findable by the same key)_
/// - R2.11 — When a turn's LLM call reports token usage, the BC shall display the run's accumulated input and output counts alongside that turn's progress, and the accumulated total when the loop ends. _(why: a per-call line shows what one call cost; only a running total shows a loop drifting toward an expensive run while there are still turns left to stop it)_
/// - R2.12 — When the loop ends, the BC shall discard the run's tally. _(why: a served agent runs many conversations in one process, and a tally kept per run it ever ran never stops growing)_
/// - R2.13 — When a conversation loop begins, the BC shall request event capture under that agent's name. _(why: the loop is the earliest point that knows which agent a run belongs to — a sub-agent is constructed before the parent that delegates to it, so construction order names the wrong one)_
/// - R2.14 — When a conversation loop begins, the BC shall direct its diagnostics under that agent's name. _(why: same reason as the capture it sits beside — the loop is the first point that knows which agent a run belongs to, and a sub-agent is constructed before the parent that delegates to it)_
/// - R2.15 — When a conversation opens, the BC shall demand a tool call on the first turn and leave every later turn to the model, unless configuration switches the demand off. _(why: a first move written as prose instead of a tool call ends the session in a way that reads as a crash, and a demand on every turn removes the loop's only exit)_
/// - R2.16 — While a conversation is continued, the BC shall leave the first turn of the next message to the model. _(why: the tool choice is part of what the prompt cache is keyed on, so a demand for one turn re-writes every earlier message at write price)_
/// - R2.17 — While the improvement report is the only registered tool, the BC shall leave the first turn to the model. _(why: a demand that only a side channel can meet is met by reporting an improvement nobody noticed, and the answer costs a second turn)_
/// - R2.18 — When a conversation loop begins, the BC shall emit an observable harness event with the run identifier, the framework version, the model provider, the model settings, the iteration limit, and one hash each of the instructions, the tool definitions and the loadable skills. _(why: a run that does not say what it ran on cannot be held against a run before or after a change; before the first turn, because a run that dies in it has to say so too)_
/// - R2.19 — The BC shall give two runs the same harness identifier exactly when all parts of the harness event other than the run are equal, and shall leave recalled memories out of the instructions it compares. _(why: an agent that stores a memory in every session would otherwise never run on the same harness twice)_
/// - R2.20 — Where transcript storage is enabled, the BC shall store the text behind the hashes once per harness identifier and name that identifier on the run's transcript. _(why: a hash says that the instructions changed, only the text says how)_
/// - R2.21 — If the harness cannot be determined or stored, then the BC shall report the failure and continue the run. _(why: auditing must never take down the run it audits)_
/// - R2.22 — Where transcript storage is enabled and a delegating run started the conversation, the BC shall name the delegating run on the transcript. _(why: a recording may be off or lost, and a transcript of a child is a task out of nowhere without the run that set it)_
/// - R2.23 — The BC shall give every run of one conversation the same session identifier, which is the run identifier of the run that opened the conversation. _(why: every run stores the whole conversation so far, so without it one exchange reads like several)_
/// - R2.24 — The BC shall record the session identifier on every turn and, where transcript storage is enabled, on the transcript.
/// - R2.25 — Where transcript storage is enabled, the BC shall name on the transcript why the loop ended: the stop reason of the last response, `max_iterations` when the iteration limit was reached, or `error` when the loop failed. _(why: a dropped connection read as a reached limit blames the instructions for the network)_
/// - R2.26 — Where a recording asks for prompts, when a conversation loop begins, the BC shall emit a prompt event with the agent, the run identifier, the system prompt as sent to the model, and the user message. _(why: before the first turn, because a run that dies in it is one whose prompts are wanted)_
/// - R2.27 — Where no recording asks for prompts, the BC shall emit no prompt event. _(why: a recording is handed around, and a prompt is content)_
///
/// ### R3: Execute tools
/// - R3.1 — If a requested tool is not registered, then the BC shall answer the request with an error result.
/// - R3.2 — If a tool's permission resolves to deny, then the BC shall refuse execution with an error result.
/// - R3.3 — While a tool's permission resolves to confirm, when the tool is requested, the BC shall ask the user before executing and persist an always or never answer.
/// - R3.4 — If a tool execution fails, then the BC shall convert the failure into an error result. _(why: errors must flow back to the LLM, not kill the loop)_
/// - R3.5 — When several parallel-capable tools are requested in one turn, the BC shall execute them concurrently and the remaining tools sequentially.
/// - R3.6 — When a tool is executed, the BC shall record the run, the iteration, and the requesting tool-use identifier on the invocation event, and the failure type when the tool throws. _(why: an outcome of error says a run went wrong, not in what way)_
/// - R3.7 — When a tool is executed concurrently, the BC shall make the run identifier available to what the tool itself invokes. _(why: a scoped binding does not cross an executor, so nested memory, LLM and sub-agent events would leave the run)_
/// - R3.8 — While parallel-capable tools of a turn are running, the BC shall run the turn's sequential tools, and shall return the turn's results once both are done. _(why: a question to the user asked beside a delegation would otherwise wait for the sub-agent, adding the time the user takes to the time the sub-agent took)_
/// - R3.9 — When a tool returns a text that opens with `Error:`, the BC shall record the invocation as `reported_error` and hand the text to the LLM as the tool returned it. _(why: most tools report a missing file or an unreachable host as text, and an invocation recorded as success hides the most frequent failures there are)_
/// - R3.10 — Where a recording asks for tool parameters, when a requested tool was executed or refused, the BC shall emit a parameters event with the input the model sent and the agent, the run, the iteration, the tool-use identifier, the tool, the outcome and the failure type of its invocation event. _(why: it is read without the invocation event)_
/// - R3.11 — Where no recording asks for tool parameters, the BC shall emit no parameters event. _(why: same as R2.27 — a model writes file contents and answers of the user into them)_
/// - R3.12 — Where a recording states a shortest duration, the BC shall emit a parameters event only for a call that took at least that long. _(why: this finds the slow calls together with what they were asked)_
///
/// ### R4: Equip capabilities
/// - R4.1 — When a tool is registered, the BC shall expose its definition to the LLM on every invocation.
/// - R4.2 — When skills are attached, the BC shall append the skill catalog to the system prompt and register a skill-loading tool.
/// - R4.3 — When episodic memory is attached, the BC shall append the memory catalog to the system prompt and register memory store, recall and search tools.
/// - R4.4 — If an attached skill or memory catalog is empty, then the BC shall leave the system prompt unchanged.
/// - R4.5 — When a sub-agent is attached, the BC shall expose the child agent as a tool.
///
/// ### R5: Serve sessions
/// - R5.1 — When serving over HTTP, the BC shall give each session an isolated agent clone with its own conversation memory and shared tools and configuration.
/// - R5.2 — When serving the AgentCore runtime contract, the BC shall give each runtime session an isolated agent clone with its own conversation memory and shared tools and configuration.
/// - R5.3 — Where the script switches the console on, the BC shall serve the console together with chat over HTTP.
///
/// ### R6: Manage conversation memory
/// - R6.1 — When memory is cleared, the BC shall discard the conversation history.
/// - R6.2 — When memory is cleared, the BC shall open a new session with the next run.
///
/// ### R7: Report version
/// - R7.1 — The BC shall report the framework version resolved from the packaged manifest or version file.
///
/// ### R8: Delegate to a sub-agent
/// - R8.1 — When a delegation is requested, the BC shall run the child agent's conversation one level deeper under the delegating run and return the child's replies. _(why: the child's turns must point back to the run that asked, or its events are orphaned)_
/// - R8.2 — If the delegating run is already at the configured maximum depth, then the BC shall refuse the delegation with an error result. _(why: an agent that delegates to itself through a chain of children never terminates)_
/// - R8.3 — If a delegation is requested without a task, then the BC shall refuse it with an error result naming the missing field.
/// - R8.4 — If the child's conversation fails, then the BC shall convert the failure into an error result. _(why: same as R3.4 — the failure flows back to the parent's LLM, not out of the loop)_
/// - R8.5 — When a delegation completes, the BC shall return everything the child wrote during it, in order, closed by its answer where the answer is not already recorded. _(why: a child that writes its result in the same turn as a tool call considers it delivered, and its closing turn is only a recap)_
/// - R8.6 — While a child agent has never completed a delegation in this installation, the BC shall run delegations to it sequentially, and once one has completed, the BC shall run them in parallel where the delegation permits it. _(why: a first run asks the user to confirm tool permissions, and confirmations from several children at once interleave on the console)_
/// - R8.7 — The BC shall emit an observable dispatch event for every delegation, carrying the delegating run, the child, the depth, the mode, and the outcome.
/// - R8.8 — If the child's loop ends without a finished answer, then the BC shall record why it ended as the outcome of the dispatch: `error`, `max_iterations`, or the stop reason of an answer that was cut off or refused. _(why: every one of these endings reaches the parent as text, so a dispatch that only knows whether text came back reports success for all of them)_
/// - R8.9 — If the child's conversation fails, then the BC shall not count the delegation as completed. _(why: a child that failed before its first tool call has not asked for any permission yet, and running several of them at once is what R8.6 prevents)_
///
/// ### R9: Rate a run
/// - R9.1 — When a run is rated, the BC shall emit an observable rating event with the agent, the identifier of the agent's latest run, and whether that run succeeded. _(why: a model that stops on its own reports the same for a right and a wrong answer, so only the caller can say which it was)_
/// - R9.2 — Where transcript storage is enabled, when a run is rated, the BC shall add the rating and its reason to that run's transcript. _(why: the reason may quote the answer, so it belongs with the content and not on the event)_
/// - R9.3 — When a run is rated again, the BC shall replace the earlier rating on the transcript.
/// - R9.4 — While a run is not rated, the BC shall keep its transcript without a rating. _(why: a run nobody judged is not a success)_
/// - R9.5 — If a rating is requested before the agent's first run, then the BC shall reject the request.
/// - R9.6 — If a rating cannot be stored, then the BC shall report the failure and return normally. _(why: auditing must never take down the script it audits)_
///
/// ## Entities
/// - AgentDefaults — configurable fallbacks for name, system prompt, iteration limit, temperature
/// - AgentTurnEvent — observable record of one loop iteration, carrying the run it belongs to
/// - Answer — what one conversation loop came back with: its text and why the loop ended
/// - Harness — everything around the model that decides how a run plays out, identified by its content
/// - HarnessEvent — observable record of the harness one run ran on, as hashes
/// - PromptEvent — observable record of the prompts one run started with, off unless a recording asks for it
/// - RatingEvent — observable record of whether one run did its task
/// - Run — one conversation loop and the session it belongs to
/// - SubAgentDispatchEvent — observable record of one delegation to a child agent, carrying the delegating run and its depth
///
/// ## Out of scope
/// - judging whether a run did its task — the caller decides, this BC records
/// - recording the session identifier of the transport — whoever knows it can continue the conversation, and a recording is handed around
/// - rating the runs of a served session — no caller of a served agent can reach them
/// - changes in what a tool does behind an unchanged name, description and schema, and tool permissions — the harness identifier covers neither
/// - LLM transport and API protocol (`llm`)
/// - tool implementations, schemas, and permission storage (`tools`, `configuration`)
/// - skill discovery and parsing (`skills`)
/// - episodic memory persistence (`episodicmemory`)
/// - HTTP server and session transport (`http`)
/// - the identity a run is recorded under and how it propagates (`correlation`)
/// - transcript storage and its format (`transcripts`)
/// - folding recorded events into per-run reports (`telemetry`) — the running tally this loop displays is read from that BC, never accumulated here
/// - whether event capture is enabled, where a capture is written, and what it costs (`telemetry`) — this loop only says which agent is running
/// - where diagnostics are written and which channels stay on the console (`logging`) — this loop only says which agent is running
package airhacks.zsmith.agent;
