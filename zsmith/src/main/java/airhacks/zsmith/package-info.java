/// # ZSmith
/// > Run zero-dependency AI agents on the JDK: an LLM reasoning loop with governed tools, memory and observability.
///
/// ## Components
/// <!-- this system's concrete wiring, declared as it is confirmed; direction matters; each BC's own contract lives in its package-info -->
/// - `lsp` may call `tools`: it fulfils tools' published tool contract; never the reverse. Path confinement stays inside `lsp`, since `tools` declares no path-resolution operation.
/// - `transcripts`, `episodicmemory` and `improvements` may call `htmldb`: each keeps its records as pages of a store of its own. `htmldb` calls no other BC and knows none of its callers.
/// - `llm` may call `fm`: it is one more provider a run can be configured for. `fm` may call `openai` for the wire format the two share; never the reverse.
/// - `chunking` may call `llm`: it sends every chunk to whichever provider is configured; `llm` knows no chunking.
/// - `memory` may call `htmldb`: it keeps each saved conversation in a store of its own. `memory` and `transcripts` do not call each other.
/// - `decider` may call `tools`: it fulfils tools' published tool contract; never the reverse. `decider` may call `lightmetal`, which finds the decision provider on the classpath.
/// - `llm` may ask `decider` whether a decider model is configured; `decider` never calls `llm`.
/// - `agent` may call `http`: it serves its conversations through it; never the reverse. `http` delivers the files of `console` to the browser. `console` calls `http` through its chat and act operations only; the two share no code.
/// - `dreaming` may call `episodicmemory`, `transcripts`, `improvements`, `llm` and `htmldb`: it reads memories and transcripts, asks the model to reorganize them, reports gaps on adoption, and keeps its dream report and its marks of read transcripts as pages. None of them calls `dreaming`.
///
/// ## System invariants
/// <!-- cross-cutting EARS `shall` statements no single BC owns; each carries a stable id Sn that >=1 test embeds -->
/// - S1 — While a decider model is configured, the system shall run the reasoning loop on the configured model provider, also when the lightmetal chat provider is on the classpath. _(why: the jar is then on the classpath for the decider, so its presence no longer says that lightmetal is wanted for the chat, and an agent on a remote model with the decider as a tool must not switch to a local one)_
///
/// ## Decisions
/// <!-- append-only confirmed choices with rejected alternatives; rationale, not contract — no test; supersede, never edit -->
/// - D1 — Language-server code navigation is its own BC, `lsp`. _(why: a protocol client with a child-process lifetime is a responsibility of its own, and `tools` already carries seventeen requirement groups; rejected: extending `tools` with the navigation handlers, and splitting a protocol-only `lsp` from a separate tool-facing BC)_
/// - D2 — `lsp` starts one language server per workspace from a configured launch command and speaks the protocol over the child's standard streams. _(why: any protocol-conforming server works with zero code, and the standard-stream transport needs no port; rejected: a per-language command map routing files to several servers, and connecting to an already running server over a socket)_
/// - D3 — Delegation to a sub-agent is a control of `agent`, not a BC of its own. _(why: a sub-agent is an agent wrapped as a tool, so the dispatch cannot exist without `agent` and nothing but `agent` constructs it — a separate `subagent` package was the only control-level cycle between two BCs, had no boundary and no spec, while `skills` and `episodicmemory`, which the loop equips the same way, depend on nothing in `agent`; rejected: keeping `subagent` as a peer BC, and folding the dispatch into `tools`, which knows no agent)_
/// - D4 — Splitting a text, processing it chunk by chunk and joining the results is its own BC, `chunking`, calling the model through `llm`. _(why: a small context is a constraint of any small model, not of `fm` alone, and the split/join rules carry no provider knowledge; rejected: extending `fm` with a chunked invocation, a BC that offers chunked processing to an agent as a tool)_
/// - D5 — Decisions by a Strands Decider model are their own BC, `decider`. _(why: typed questions answered with a confidence are a responsibility of their own, with an outside caller and a tool; rejected: promoting the `lightmetal` package to a BC, which would also have to declare its chat invocation)_
/// - D6 (superseded by D10) — While a decider model is configured, the configured model provider drives the reasoning loop. _(why: lightmetal loads one model per process, so its chat provider cannot serve beside the decider; rejected: a lightmetal generator and the decider in one process, and leaving the classpath auto-selection untouched)_
/// - D7 — The console is a web BC, `console`, that the served agent delivers itself. _(why: one address opens it, with no second process and no cross-origin setup; rejected: a separate static application, and a console without any change to the server)_
/// - D8 — The sources of `console` live in the resources directory of the jar, under `META-INF/resources`. _(why: the sources are the shipped files, so the build bundles them and the server delivers them without a copy step; rejected: a second module at the repository root, and an example beside `examples/assistant`)_
/// - D9 — `http` is a declared BC with a spec for its whole transport contract. _(why: the console depends on chat, act and the session id, so that contract has to be specified and tested; rejected: delivery as statements of `agent`, and an `http` spec that covers delivery alone)_
/// - D10 — While a decider model is configured, the configured model provider drives the reasoning loop, and lightmetal is one of the providers to configure. _(why: lightmetal keeps a decider and a generator loaded beside each other, so what is left of D6 is the ambiguity of the jar: it serves both, and only the configuration says which is wanted; rejected: selecting lightmetal chat by the classpath beside a decider, which overrules `llm.provider` for an agent that wants the decider only, and forbidding both in one process as D6 did)_
///
/// ## Stack
/// - java-cli-app · base package `airhacks.zsmith` · build with `zb.sh` in `zsmith/` · tests with zunit
/// - web-components · app root `zsmith/src/main/resources/META-INF/resources` · one folder per web BC, its spec in `package-info.md`
package airhacks.zsmith;
