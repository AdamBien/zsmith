package airhacks.zsmith.dreaming;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/// Generated from the capability spec in [airhacks.zsmith.dreaming] — do not edit.
/// Marks the boundary method or test that realizes the given requirement statements.
@Documented
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface Requirement {

    /// One constant per statement id in the spec's `## Requirements`.
    enum Rn {
        /// When a dream of an agent's memory store is requested, the BC shall produce a candidate store from the memories that agent learned and its unread transcripts.
        R1_1("R1.1", "When a dream of an agent's memory store is requested, the BC shall produce a candidate store from the memories that agent learned and its unread transcripts."),
        /// The BC shall leave the dreamt memory store unchanged.
        R1_2("R1.2", "The BC shall leave the dreamt memory store unchanged."),
        /// The BC shall read at most a configured count of unread transcripts, newest first.
        R1_3("R1.3", "The BC shall read at most a configured count of unread transcripts, newest first."),
        /// If the agent has no unread transcript, then the BC shall produce the candidate store from the memories alone.
        R1_4("R1.4", "If the agent has no unread transcript, then the BC shall produce the candidate store from the memories alone."),
        /// If the agent has neither a memory nor an unread transcript, then the BC shall report that there is nothing to dream and produce no candidate store.
        R1_5("R1.5", "If the agent has neither a memory nor an unread transcript, then the BC shall report that there is nothing to dream and produce no candidate store."),
        /// If a dream changes no memory and proposes no gap report, then the BC shall report that and produce no candidate store.
        R1_6("R1.6", "If a dream changes no memory and proposes no gap report, then the BC shall report that and produce no candidate store."),
        /// The BC shall keep memories about the user out of the candidate store of an agent.
        R1_7("R1.7", "The BC shall keep memories about the user out of the candidate store of an agent."),
        /// If an unread transcript cannot be read, then the BC shall skip it and dream from the rest.
        R1_8("R1.8", "If an unread transcript cannot be read, then the BC shall skip it and dream from the rest."),

        /// When several memories of one type state the same fact, the BC shall merge them into one memory of that type.
        R2_1("R2.1", "When several memories of one type state the same fact, the BC shall merge them into one memory of that type."),
        /// The BC shall give a merged memory the time of its most recent source.
        R2_2("R2.2", "The BC shall give a merged memory the time of its most recent source."),
        /// When a later memory or a transcript supersedes a memory, the BC shall leave the superseded memory out of the candidate store.
        R2_3("R2.3", "When a later memory or a transcript supersedes a memory, the BC shall leave the superseded memory out of the candidate store."),
        /// The BC shall carry every memory that is neither merged nor superseded into the candidate store with its statement, type and time unchanged.
        R2_4("R2.4", "The BC shall carry every memory that is neither merged nor superseded into the candidate store with its statement, type and time unchanged."),
        /// When a transcript shows a fact that no memory states, the BC shall add the fact to the candidate store as a memory carrying the time of the dream.
        R2_5("R2.5", "When a transcript shows a fact that no memory states, the BC shall add the fact to the candidate store as a memory carrying the time of the dream."),

        /// Where steering instructions are supplied, the BC shall hand them to the model as guidance for the dream.
        R3_1("R3.1", "Where steering instructions are supplied, the BC shall hand them to the model as guidance for the dream."),

        /// When a dream of the shared memory store is requested, the BC shall produce a candidate store from the shared memories about the user alone.
        R4_1("R4.1", "When a dream of the shared memory store is requested, the BC shall produce a candidate store from the shared memories about the user alone."),
        /// The BC shall read no transcript for a dream of the shared memory store.
        R4_2("R4.2", "The BC shall read no transcript for a dream of the shared memory store."),

        /// The BC shall keep a dream report with the candidate store, listing every merged, superseded and added memory and every proposed gap report.
        R5_1("R5.1", "The BC shall keep a dream report with the candidate store, listing every merged, superseded and added memory and every proposed gap report."),
        /// The BC shall name the source memories of every merged memory in the dream report.
        R5_2("R5.2", "The BC shall name the source memories of every merged memory in the dream report."),
        /// The BC shall name, for every superseded memory, the memory or the run that superseded it.
        R5_3("R5.3", "The BC shall name, for every superseded memory, the memory or the run that superseded it."),
        /// The BC shall name, for every added memory, the run that showed it.
        R5_4("R5.4", "The BC shall name, for every added memory, the run that showed it."),
        /// When a review is requested, the BC shall return the dream report of the waiting candidate store.
        R5_5("R5.5", "When a review is requested, the BC shall return the dream report of the waiting candidate store."),
        /// If a review is requested while no candidate store waits, then the BC shall report that none waits.
        R5_6("R5.6", "If a review is requested while no candidate store waits, then the BC shall report that none waits."),

        /// The BC shall hold at most one waiting candidate store per memory store.
        R6_1("R6.1", "The BC shall hold at most one waiting candidate store per memory store."),
        /// When a dream succeeds while a candidate store waits, the BC shall replace the waiting candidate store.
        R6_2("R6.2", "When a dream succeeds while a candidate store waits, the BC shall replace the waiting candidate store."),
        /// If the model fails during a dream, then the BC shall report the failure and produce no candidate store.
        R6_3("R6.3", "If the model fails during a dream, then the BC shall report the failure and produce no candidate store."),
        /// If the model proposes a change that cannot be applied, then the BC shall fail the dream and produce no candidate store.
        R6_4("R6.4", "If the model proposes a change that cannot be applied, then the BC shall fail the dream and produce no candidate store."),
        /// If a dream fails, then the BC shall keep an earlier waiting candidate store unchanged.
        R6_5("R6.5", "If a dream fails, then the BC shall keep an earlier waiting candidate store unchanged."),

        /// When the transcripts show the same mistake in at least 2 sessions, the BC shall propose a gap report on the agent's instructions with the candidate store.
        R7_1("R7.1", "When the transcripts show the same mistake in at least 2 sessions, the BC shall propose a gap report on the agent's instructions with the candidate store."),
        /// The BC shall write no gap report to the improvements backlog before the dream is adopted.
        R7_2("R7.2", "The BC shall write no gap report to the improvements backlog before the dream is adopted."),
        /// The BC shall name in a gap report every run whose transcript showed the mistake.
        R7_3("R7.3", "The BC shall name in a gap report every run whose transcript showed the mistake."),
        /// If a transcript names no session, then the BC shall count its run as a session of its own.
        R7_4("R7.4", "If a transcript names no session, then the BC shall count its run as a session of its own."),
        /// Where the transcripts name a harness, the BC shall hand the model the instructions, the tool definitions and the skills of the harness that the most recent of them names.
        R7_5("R7.5", "Where the transcripts name a harness, the BC shall hand the model the instructions, the tool definitions and the skills of the harness that the most recent of them names."),
        /// If the text of that harness is not kept, then the BC shall dream without it.
        R7_6("R7.6", "If the text of that harness is not kept, then the BC shall dream without it."),
        /// The BC shall hand the model, with every transcript, why its run ended and, where the run was rated, the rating and its reason.
        R7_7("R7.7", "The BC shall hand the model, with every transcript, why its run ended and, where the run was rated, the rating and its reason."),

        /// When adoption is requested, the BC shall make the waiting candidate store the memory store that later sessions read.
        R8_1("R8.1", "When adoption is requested, the BC shall make the waiting candidate store the memory store that later sessions read."),
        /// When a dream is adopted, the BC shall keep the replaced memory store as a dated backup.
        R8_2("R8.2", "When a dream is adopted, the BC shall keep the replaced memory store as a dated backup."),
        /// When a dream is adopted, the BC shall add every memory stored after the dream started to the adopted memory store.
        R8_3("R8.3", "When a dream is adopted, the BC shall add every memory stored after the dream started to the adopted memory store."),
        /// When a dream is adopted, the BC shall report its proposed gap reports to the improvements backlog of the agent.
        R8_4("R8.4", "When a dream is adopted, the BC shall report its proposed gap reports to the improvements backlog of the agent."),
        /// When a dream is adopted, the BC shall mark the transcripts the dream read as read.
        R8_5("R8.5", "When a dream is adopted, the BC shall mark the transcripts the dream read as read."),
        /// If adoption is requested while no candidate store waits, then the BC shall reject the adoption.
        R8_6("R8.6", "If adoption is requested while no candidate store waits, then the BC shall reject the adoption."),

        /// When a discard is requested, the BC shall drop the waiting candidate store and its dream report.
        R9_1("R9.1", "When a discard is requested, the BC shall drop the waiting candidate store and its dream report."),
        /// The BC shall leave the transcripts of a discarded dream unread.
        R9_2("R9.2", "The BC shall leave the transcripts of a discarded dream unread."),
        /// If a discard is requested while no candidate store waits, then the BC shall report that nothing was discarded.
        R9_3("R9.3", "If a discard is requested while no candidate store waits, then the BC shall report that nothing was discarded.");

        private final String id;
        private final String statement;

        Rn(String id, String statement) {
            this.id = id;
            this.statement = statement;
        }

        public String statement() {
            return this.statement;
        }

        @Override
        public String toString() {
            return this.id;
        }
    }

    Rn[] value();
}
