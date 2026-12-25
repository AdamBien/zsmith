/// # Dreaming
/// > Reorganize a memory store between sessions into a candidate store a developer reviews, then adopts or discards.
///
/// ## Boundary
/// <!-- dreaming -->
/// - `dream-agent-memory` — reorganize what a named agent learned, with its unread transcripts, into a candidate store
/// - `dream-shared-memory` — reorganize the shared memories about the user into a candidate store
///
/// <!-- deciding -->
/// - `review-dream` — return the dream report of the waiting candidate store
/// - `adopt-dream` — make the waiting candidate store the memory store
/// - `discard-dream` — drop the waiting candidate store
///
/// ## Requirements
///
/// ### R1: Dream what an agent learned
/// - R1.1 — When a dream of an agent's memory store is requested, the BC shall produce a candidate store from the memories that agent learned and its unread transcripts.
/// - R1.2 — The BC shall leave the dreamt memory store unchanged. _(why: a dream is a proposal, and a proposal that edits its input cannot be discarded)_
/// - R1.3 — The BC shall read at most a configured count of unread transcripts, newest first. _(why: the cost of a dream grows with every transcript it reads)_
/// - R1.4 — If the agent has no unread transcript, then the BC shall produce the candidate store from the memories alone. _(why: transcripts are off by default, and merging needs none)_
/// - R1.5 — If the agent has neither a memory nor an unread transcript, then the BC shall report that there is nothing to dream and produce no candidate store.
/// - R1.6 — If a dream changes no memory and proposes no gap report, then the BC shall report that and produce no candidate store.
/// - R1.7 — The BC shall keep memories about the user out of the candidate store of an agent. _(why: they live in the shared scope, which a dream of one agent must not rewrite for the others)_
/// - R1.8 — If an unread transcript cannot be read, then the BC shall skip it and dream from the rest.
///
/// ### R2: Reorganize memories
/// - R2.1 — When several memories of one type state the same fact, the BC shall merge them into one memory of that type. _(why: reworded copies of one fact spend the caps of the injected catalog)_
/// - R2.2 — The BC shall give a merged memory the time of its most recent source.
/// - R2.3 — When a later memory or a transcript supersedes a memory, the BC shall leave the superseded memory out of the candidate store.
/// - R2.4 — The BC shall carry every memory that is neither merged nor superseded into the candidate store with its statement, type and time unchanged.
/// - R2.5 — When a transcript shows a fact that no memory states, the BC shall add the fact to the candidate store as a memory carrying the time of the dream.
///
/// ### R3: Steer a dream
/// - R3.1 — Where steering instructions are supplied, the BC shall hand them to the model as guidance for the dream.
///
/// ### R4: Dream the shared memories
/// - R4.1 — When a dream of the shared memory store is requested, the BC shall produce a candidate store from the shared memories about the user alone.
/// - R4.2 — The BC shall read no transcript for a dream of the shared memory store. _(why: transcripts belong to agents, and the shared scope belongs to none)_
///
/// ### R5: Report what a dream changed
/// - R5.1 — The BC shall keep a dream report with the candidate store, listing every merged, superseded and added memory and every proposed gap report.
/// - R5.2 — The BC shall name the source memories of every merged memory in the dream report.
/// - R5.3 — The BC shall name, for every superseded memory, the memory or the run that superseded it.
/// - R5.4 — The BC shall name, for every added memory, the run that showed it.
/// - R5.5 — When a review is requested, the BC shall return the dream report of the waiting candidate store.
/// - R5.6 — If a review is requested while no candidate store waits, then the BC shall report that none waits.
///
/// ### R6: Hold one candidate
/// - R6.1 — The BC shall hold at most one waiting candidate store per memory store.
/// - R6.2 — When a dream succeeds while a candidate store waits, the BC shall replace the waiting candidate store.
/// - R6.3 — If the model fails during a dream, then the BC shall report the failure and produce no candidate store.
/// - R6.4 — If the model proposes a change that cannot be applied, then the BC shall fail the dream and produce no candidate store. _(why: a change naming a memory that does not exist shows the model misread the store, so its other changes are not trusted either)_
/// - R6.5 — If a dream fails, then the BC shall keep an earlier waiting candidate store unchanged.
///
/// ### R7: Propose gap reports
/// - R7.1 — When the transcripts show the same mistake in at least 2 sessions, the BC shall propose a gap report on the agent's instructions with the candidate store. _(why: every run stores the conversation so far, so one mistake shows in the transcript of each later run of its session)_
/// - R7.2 — The BC shall write no gap report to the improvements backlog before the dream is adopted.
/// - R7.3 — The BC shall name in a gap report every run whose transcript showed the mistake. _(why: a reader who wants to verify a gap has to find the conversations it was read from)_
/// - R7.4 — If a transcript names no session, then the BC shall count its run as a session of its own. _(why: transcripts outlive the version that wrote them)_
/// - R7.5 — Where the transcripts name a harness, the BC shall hand the model the instructions, the tool definitions and the skills of the harness that the most recent of them names. _(why: what instructions fail to say shows only next to what they say, and a gap that a later version closed is none)_
/// - R7.6 — If the text of that harness is not kept, then the BC shall dream without it.
/// - R7.7 — The BC shall hand the model, with every transcript, why its run ended and, where the run was rated, the rating and its reason. _(why: a run that failed its task points to a gap, a run that lost its connection does not)_
///
/// ### R8: Adopt a dream
/// - R8.1 — When adoption is requested, the BC shall make the waiting candidate store the memory store that later sessions read.
/// - R8.2 — When a dream is adopted, the BC shall keep the replaced memory store as a dated backup.
/// - R8.3 — When a dream is adopted, the BC shall add every memory stored after the dream started to the adopted memory store. _(why: an agent keeps working while a candidate waits for its review)_
/// - R8.4 — When a dream is adopted, the BC shall report its proposed gap reports to the improvements backlog of the agent.
/// - R8.5 — When a dream is adopted, the BC shall mark the transcripts the dream read as read.
/// - R8.6 — If adoption is requested while no candidate store waits, then the BC shall reject the adoption.
///
/// ### R9: Discard a dream
/// - R9.1 — When a discard is requested, the BC shall drop the waiting candidate store and its dream report.
/// - R9.2 — The BC shall leave the transcripts of a discarded dream unread. _(why: a rejected proposal must not cost the insights a later dream could still find)_
/// - R9.3 — If a discard is requested while no candidate store waits, then the BC shall report that nothing was discarded.
///
/// ## Entities
/// - Candidate, DreamReport, MemoryChange
///
/// ## Decisions
/// - D1 — A dream starts only when a developer requests it. _(why: a dream spends tokens and proposes to rewrite memory, so both stay a deliberate act; rejected: an automatic dream after a configured count of new transcripts, and a tool with which the agent dreams during a conversation)_
/// - D2 — A dream writes a candidate store that is adopted or discarded. _(why: the output of a model is reviewed before an agent depends on it, and `episodicmemory` stays append-only; rejected: editing the memory store in place)_
/// - D3 — A dream covers one scope. _(why: every agent reads the shared memories about the user, so rewriting them is requested on its own; rejected: one dream over the agent scope and the shared scope together)_
///
/// ## References
/// - [Dreams — Claude Managed Agents](https://platform.claude.com/docs/en/managed-agents/dreams) — the definition this BC follows locally: memory store and transcripts in, a separate reorganized store out, the input never modified
///
/// ## Out of scope
/// <!-- weighed and deliberately excluded -->
/// - Starting a dream on a schedule or from inside a conversation — D1
/// - Editing single memories of a candidate store before adoption — the developer edits its pages, or discards and dreams again with steering instructions
/// - Moving a memory to another type — a merged memory keeps the type of its sources
/// - Leaving out a memory that nothing supersedes — judging a memory worthless is not a dream's call
/// - Mining transcripts for facts about the user — they reach the shared scope through the agents, as they are learned
/// - Changing what a running session already loaded — adoption takes effect in sessions started after it
/// - Deleting backups of replaced memory stores
/// - Keeping, recalling and searching memories — `episodicmemory`
/// - Recording conversations — `transcripts`
/// - Reading and applying gap reports — `improvements`
package airhacks.zsmith.dreaming;
