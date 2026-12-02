/// # Claude
/// > Decide which Claude model a request goes to and what that model accepts.
///
/// This doc declares the model-selection contract only; the call itself — credentials, retry,
/// recording — is not yet declared. The endpoint is declared as far as the model decides it.
///
/// ## Boundary
/// <!-- choosing -->
/// - `select-model` — resolve the active model from the configured name, the requested name, or the default
/// - `resolve-model-name` — return the name the selected model is sent under for the active provider
/// - `resolve-endpoint` — return the URL the selected model's requests go to under the active provider
///
/// <!-- shaping -->
/// - `compose-request` — build a request that carries only the settings the selected model accepts
///
/// ## Requirements
///
/// ### R1: Offer Claude Opus 5
/// - R1.1 — The BC shall offer Claude Opus 5 as a selectable model that accepts effort and adaptive thinking and no temperature. _(why: the 5 generation rejects sampling parameters and thinks by default)_
/// - R1.2 — The BC shall allow Claude Opus 5 up to 64,000 output tokens per response.
/// - R1.3 — The BC shall name Claude Opus 4.8 as the model to retry with when Claude Opus 5 is overloaded. _(why: stay in the Opus tier rather than drop to a smaller model mid-run)_
/// - R1.4 — While neither a model is configured nor one is requested, the BC shall select Claude Opus 5.
///
/// ### R2: Select a model by name
/// - R2.1 — When a model is configured, the BC shall select the catalog model it names ahead of a requested name and the default. _(why: the selected model drives the token ceiling and accepted settings, and sending one model's name with another's settings is what the provider rejects)_
/// - R2.2 — When a partial name matches exactly one catalog model, the BC shall select it, disregarding case.
/// - R2.3 — If a partial name matches several catalog models, then the BC shall select the most recently released one. _(why: `opus` should mean the current Opus, not whichever entry happened to be declared first)_
/// - R2.4 — If the configured name matches no catalog model, then the BC shall select from the requested name, and failing that the default.
/// - R2.5 — When a name equals a catalog model's name, the BC shall select that model ahead of any partial match. _(why: `claude-opus-5` is contained in `claude-opus-5-5`, and an exact name must keep meaning what it says)_
/// - R2.6 — The BC shall disregard the Anthropic namespace when matching a name. _(why: `anthropic.claude-opus-5-5` names the same catalog model, under the prefix the BC itself adds for Bedrock)_
/// - R2.7 — The BC shall disregard a cross-Region inference profile (`global.`, `us.`, `eu.`, …) when matching a name. _(why: `global.amazon.ergo-1.0` is the routing Bedrock puts in front of `amazon.ergo-1.0`, not another model)_
///
/// ### R3: Name the model for the provider
/// - R3.1 — The BC shall send the selected model under its catalog name.
/// - R3.2 — While Bedrock is the provider, when the name carries no namespace, the BC shall prefix it with the Anthropic namespace. _(why: one bare name in the configuration serves both providers)_
/// - R3.3 — If a configured name matches no catalog model, then the BC shall send the configured name as given. _(why: a model absent from the catalog stays reachable without a code change)_
/// - R3.4 — While Bedrock is the provider, when the selected model is offered through cross-Region inference only and the name carries no inference profile, the BC shall prefix it with the global profile. _(why: Bedrock answers the bare `amazon.ergo-1.0` with `400 … in-region isn't supported`, and the global profile is served from every commercial Region)_
/// - R3.5 — While Bedrock is the provider, when the configured name carries an inference profile, the BC shall send it as given. _(why: `us.amazon.ergo-1.0` is a deliberate choice of US-only routing)_
///
/// ### R4: Carry only what the model accepts
/// - R4.1 — The BC shall include temperature only for a model that accepts it.
/// - R4.2 — The BC shall include effort only for a model that accepts it.
/// - R4.3 — The BC shall include a thinking mode only for a model that accepts it.
/// - R4.4 — If thinking is configured off while effort is configured above high for Claude Opus 5, then the BC shall send the request without a thinking mode and warn that adaptive thinking applies. _(why: the provider refuses that combination outright, and a warned request that succeeds beats a failed run)_
/// - R4.5 — The BC shall demand a tool call only from a model that accepts a forced tool choice. _(why: the provider answers `tool_choice: any` with 400 for the 5.5 generation, and an opening turn left to the model beats a failed run)_
///
/// ### R5: Offer Claude Opus 5.5
/// - R5.1 — The BC shall offer Claude Opus 5.5 as a selectable model that accepts effort and adaptive thinking, and neither temperature nor a forced tool choice. _(why: the 5.5 generation rejects sampling parameters and forced tool use outright)_
/// - R5.2 — The BC shall allow Claude Opus 5.5 up to 64,000 output tokens per response.
/// - R5.3 — The BC shall name Claude Opus 5 as the model to retry with when Claude Opus 5.5 is overloaded. _(why: the previous release of the same tier)_
/// - R5.4 — If thinking is configured off for Claude Opus 5.5, then the BC shall send the request without a thinking mode and warn that adaptive thinking applies, whatever the effort. _(why: Claude Opus 5.5 refuses disabled thinking at every effort, not only above high)_
///
/// ### R6: Offer Amazon Ergo-1.0
/// - R6.1 — The BC shall offer Amazon Ergo-1.0 as a selectable model that accepts effort, and neither temperature, a thinking mode, nor a forced tool choice. _(why: the model always reasons and takes a reasoning effort; the thinking block is Anthropic's; temperature and a forced tool choice are not documented for the model, and a 400 on the opening turn ends the run)_
/// - R6.2 — The BC shall allow Amazon Ergo-1.0 up to 32,000 output tokens per response.
/// - R6.3 — The BC shall speak to Amazon Ergo-1.0 over the OpenAI-compatible wire and send a configured effort as `reasoning_effort`. _(why: the model is served through Chat Completions, where effort is a top-level field with the same `low` … `max` vocabulary as `claude.effort`)_
/// - R6.4 — While Bedrock is the provider, the BC shall send Amazon Ergo-1.0 to the `bedrock-runtime` Chat Completions route of the configured Region. _(why: the model is offered through cross-Region inference profiles only, and `bedrock-mantle` does not route them)_
/// - R6.5 — While Bedrock is the provider, the BC shall keep every other catalog model on `bedrock-mantle`. _(why: the Mantle configurations in use keep working unchanged)_
///
/// ## Decisions
/// - D1 — This doc declares model selection only, inside the existing `claude` BC. _(why: the feature touches nothing else; rejected: a full spec of the call contract in one step, and a separate `models` BC extracted from the catalog)_
/// - D2 — Claude Opus 5 is the default model. _(why: the current Opus generation; rejected: keeping Claude Opus 4.8 as default with Opus 5 opt-in)_
/// - D3 — Claude Opus 5 sends up to 64,000 output tokens. _(why: room for long answers without streaming; rejected: 32,000 as the older Opus entries, and 128,000 which needs streaming to avoid request timeouts)_
/// - D4 — Claude Opus 5 retries on overload with Claude Opus 4.8. _(why: same tier; rejected: Claude Sonnet 5, and the shared fallback name the other entries use)_
/// - D5 — An ambiguous partial name resolves to the most recently released match. _(why: matches how people abbreviate; rejected: failing on ambiguity with a candidate list)_
/// - D6 — Disabled thinking above high effort is dropped with a warning. _(why: the run completes; rejected: refusing the configuration before sending, and sending it unchanged so the provider's error surfaces)_
/// - D7 — Claude Opus 5 stays the default model, Claude Opus 5.5 is opt-in. _(why: the entry exists so a configured Opus 5.5 works, not to move every run; rejected: switching the default in the same change)_
/// - D8 — A demanded tool call is left out without a warning for a model that rejects it. _(why: the demand is an optimisation of the opening turn, not a setting the user chose; rejected: a warning on every opening turn, and refusing the model)_
/// - D9 — Claude Opus 5.5 retries on overload with Claude Opus 5. _(why: same tier, previous release; rejected: Claude Opus 4.8 as for Opus 5)_
/// - D10 — The Bedrock host is a property of the model, not a setting. _(why: the model card dictates it, and the Mantle convention stays intact for every existing entry; rejected: a `bedrock.endpoint` switch the user has to know about, and moving every model to `bedrock-runtime`)_
/// - D11 — Amazon Ergo-1.0 goes out under the `global.` profile unless the name names another. _(why: served from every commercial Region; rejected: `us.`, which is US-only and priced 10% higher, and a separate profile property)_
/// - D12 — Amazon Ergo-1.0 sends up to 32,000 output tokens. _(why: four times the documented minimum of 8,192, which reasoning eats into, while `bedrock-runtime` reserves the full limit against the account quota on every request; rejected: the model's 131,072 maximum and 64,000 as for Opus 5)_
/// - D13 — Temperature and the forced tool choice stay off the wire for Amazon Ergo-1.0 until the provider confirms them. _(why: neither is documented for the model, and a left-out setting costs less than a failed run; both are one capability flag away)_
/// - D14 — Amazon Ergo-1.0 retries on overload with itself. _(why: no second model of the same family on the same route; as for NVIDIA Nemotron)_
///
/// ## Out of scope
/// <!-- weighed and deliberately excluded -->
/// - Refusal handling and server-side refusal fallbacks — a later capability
/// - Streaming responses — the reason the output ceiling stays below the model's maximum
/// - Sending the request: credentials, headers, the overload retry itself, and the recorded call event — not yet declared
/// - Choosing the provider (native Anthropic, Bedrock, OpenAI-compatible) — configuration read by `llm`
/// - Models spoken over the OpenAI-compatible route — translated by `openai`
package airhacks.zsmith.claude;
