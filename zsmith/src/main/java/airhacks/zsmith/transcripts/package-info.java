/// Stores what a chat loop said, keyed by the run id its JFR events carry — the payload half
/// of a claim check whose envelope is the event stream.
///
/// The split is deliberate. JFR string fields live in a per-chunk constant pool, so verbatim
/// conversations would neither deduplicate nor stay small, and under size or age
/// retention they would evict the cheap telemetry that made the stream worth recording. A
/// `.jfr` file is also an artifact people hand around, with no redaction stage between commit
/// and reader. So the events carry the key and enough categorical detail to find an
/// interesting run, and the conversation itself stays here, in the agent's own database.
///
/// A recording can be asked for the prompts and the tool parameters of a run. That copy is for
/// reading a recording on its own; it leaves out the answers and the tool results, and it is off
/// unless requested.
///
/// It also settles which copy is authoritative: JFR is at-most-once and drops under pressure,
/// this is a file. The stream is an index over the store, not the record of last resort.
///
/// Beside the conversations it keeps the harness each one ran on, once per distinct harness: a
/// conversation can only be held against another when both name what they ran on.
/// A conversation also keeps the rating it was given, so the runs that did their task can be told
/// from those that merely came to an end.
package airhacks.zsmith.transcripts;
