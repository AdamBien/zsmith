package airhacks.zsmith.http;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/// Generated from the capability spec in [airhacks.zsmith.http] — do not edit.
/// Marks the boundary method or test that realizes the given requirement statements.
@Documented
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface Requirement {

    /// One constant per statement id in the spec's `## Requirements`.
    enum Rn {
        /// When the server is started with a port, the BC shall listen on that port on every network interface.
        R1_1("R1.1", "When the server is started with a port, the BC shall listen on that port on every network interface."),
        /// The BC shall answer the port it listens on.
        R1_2("R1.2", "The BC shall answer the port it listens on."),
        /// If the port cannot be opened, then the BC shall fail the start and name the port.
        R1_3("R1.3", "If the port cannot be opened, then the BC shall fail the start and name the port."),
        /// When the server is stopped, the BC shall accept no further call.
        R1_4("R1.4", "When the server is stopped, the BC shall accept no further call."),

        /// When a client submits a message, the BC shall answer the text the conversation answers.
        R2_1("R2.1", "When a client submits a message, the BC shall answer the text the conversation answers."),
        /// If the message is empty, then the BC shall refuse the call.
        R2_2("R2.2", "If the message is empty, then the BC shall refuse the call."),
        /// If a chat call submits no text, then the BC shall refuse the call and name the accepted kind of call.
        R2_3("R2.3", "If a chat call submits no text, then the BC shall refuse the call and name the accepted kind of call."),
        /// If the conversation fails, then the BC shall answer a failure with the message of that failure.
        R2_4("R2.4", "If the conversation fails, then the BC shall answer a failure with the message of that failure."),
        /// If the conversation answers nothing, then the BC shall answer an empty text.
        R2_5("R2.5", "If the conversation answers nothing, then the BC shall answer an empty text."),

        /// When a client calls act with a seed, the BC shall run the conversation from that seed.
        R3_1("R3.1", "When a client calls act with a seed, the BC shall run the conversation from that seed."),
        /// If a client calls act without a seed, then the BC shall run the conversation from the seed `go`.
        R3_2("R3.2", "If a client calls act without a seed, then the BC shall run the conversation from the seed `go`."),
        /// If an act call submits no text, then the BC shall refuse the call and name the accepted kind of call.
        R3_3("R3.3", "If an act call submits no text, then the BC shall refuse the call and name the accepted kind of call."),
        /// If the conversation fails, then the BC shall answer a failure with the message of that failure.
        R3_4("R3.4", "If the conversation fails, then the BC shall answer a failure with the message of that failure."),

        /// When a call carries a session id, the BC shall run the call in the conversation of that session.
        R4_1("R4.1", "When a call carries a session id, the BC shall run the call in the conversation of that session."),
        /// If a call carries no session id or a blank one, then the BC shall create a fresh session id for it.
        R4_2("R4.2", "If a call carries no session id or a blank one, then the BC shall create a fresh session id for it."),
        /// The BC shall answer every chat call and every act call with the session id it ran in.
        R4_3("R4.3", "The BC shall answer every chat call and every act call with the session id it ran in."),
        /// While a call of a session runs, the BC shall hold the next call of that session until the first ends.
        R4_4("R4.4", "While a call of a session runs, the BC shall hold the next call of that session until the first ends."),
        /// The BC shall run calls of different sessions at the same time.
        R4_5("R4.5", "The BC shall run calls of different sessions at the same time."),

        /// Where the console is switched on, when a browser asks for the root address, the BC shall deliver the page of the console.
        R5_1("R5.1", "Where the console is switched on, when a browser asks for the root address, the BC shall deliver the page of the console."),
        /// Where the console is switched on, the BC shall deliver each file of the console with the content type of its kind.
        R5_2("R5.2", "Where the console is switched on, the BC shall deliver each file of the console with the content type of its kind."),
        /// If the console is not switched on, then the BC shall answer the root address and every console file as not found.
        R5_3("R5.3", "If the console is not switched on, then the BC shall answer the root address and every console file as not found."),
        /// If a request names a file outside the console, then the BC shall answer not found.
        R5_4("R5.4", "If a request names a file outside the console, then the BC shall answer not found."),
        /// If a request names the spec file of the console, then the BC shall answer not found.
        R5_5("R5.5", "If a request names the spec file of the console, then the BC shall answer not found."),
        /// If a request names a console file that does not exist, then the BC shall answer not found.
        R5_6("R5.6", "If a request names a console file that does not exist, then the BC shall answer not found."),
        /// If a request for a console file is not a read, then the BC shall refuse it and name the accepted kind of call.
        R5_7("R5.7", "If a request for a console file is not a read, then the BC shall refuse it and name the accepted kind of call.");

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
