package airhacks.zsmith.decider;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/// Generated from the capability spec in [airhacks.zsmith.decider] — do not edit.
/// Marks the boundary method or test that realizes the given requirement statements.
@Documented
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface Requirement {

    /// One constant per statement id in the spec's `## Requirements`.
    enum Rn {
        /// When the lightmetal decision provider is on the classpath, the BC shall answer that the decider is available.
        R1_1("R1.1", "When the lightmetal decision provider is on the classpath, the BC shall answer that the decider is available."),
        /// If the lightmetal decision provider is not on the classpath, then the BC shall answer that the decider is unavailable and name the missing `lightmetal.jar`.
        R1_2("R1.2", "If the lightmetal decision provider is not on the classpath, then the BC shall answer that the decider is unavailable and name the missing `lightmetal.jar`."),

        /// When a state and at least one question are submitted, the BC shall answer one answer per question, in the order of the questions.
        R2_1("R2.1", "When a state and at least one question are submitted, the BC shall answer one answer per question, in the order of the questions."),
        /// When a noul question is answered, the BC shall answer the question's name and the probability of true.
        R2_2("R2.2", "When a noul question is answered, the BC shall answer the question's name and the probability of true."),
        /// When a choice question is answered, the BC shall answer the question's name, the chosen option, the probability of every option and a confidence.
        R2_3("R2.3", "When a choice question is answered, the BC shall answer the question's name, the chosen option, the probability of every option and a confidence."),
        /// When a score question is answered, the BC shall answer the question's name, the expected level, the probability of every level and a confidence.
        R2_4("R2.4", "When a score question is answered, the BC shall answer the question's name, the expected level, the probability of every level and a confidence."),
        /// When a decision completes, the BC shall answer the name of the model that served it, the input and output tokens and the elapsed time.
        R2_5("R2.5", "When a decision completes, the BC shall answer the name of the model that served it, the input and output tokens and the elapsed time."),
        /// The BC shall send the state and every question of one decision in one request.
        R2_6("R2.6", "The BC shall send the state and every question of one decision in one request."),
        /// The BC shall send each question with its name, its type and its instructions.
        R2_7("R2.7", "The BC shall send each question with its name, its type and its instructions."),
        /// The BC shall send a choice question with every option and the description of each option.
        R2_8("R2.8", "The BC shall send a choice question with every option and the description of each option."),
        /// The BC shall send a score question with its levels in the submitted order.
        R2_9("R2.9", "The BC shall send a score question with its levels in the submitted order."),
        /// The BC shall answer every answer, whatever its confidence.
        R2_10("R2.10", "The BC shall answer every answer, whatever its confidence."),
        /// The BC shall send a request as submitted, also when the state is blank or a question is malformed.
        R2_11("R2.11", "The BC shall send a request as submitted, also when the state is blank or a question is malformed."),
        /// If lightmetal rejects a request, then the BC shall fail the decision with lightmetal's message and not send the request again.
        R2_12("R2.12", "If lightmetal rejects a request, then the BC shall fail the decision with lightmetal's message and not send the request again."),
        /// If the decider is unavailable, then the BC shall fail the decision and name the missing `lightmetal.jar`.
        R2_13("R2.13", "If the decider is unavailable, then the BC shall fail the decision and name the missing `lightmetal.jar`."),

        /// While `lightmetal.decider.model` is configured, the BC shall send that model name with every decision.
        R3_1("R3.1", "While `lightmetal.decider.model` is configured, the BC shall send that model name with every decision."),
        /// While `lightmetal.decider.model` is not configured, the BC shall send no model name.
        R3_2("R3.2", "While `lightmetal.decider.model` is not configured, the BC shall send no model name."),

        /// When the tool is requested, the BC shall expose one handler named `decide` that fulfils the published tool contract.
        R4_1("R4.1", "When the tool is requested, the BC shall expose one handler named `decide` that fulfils the published tool contract."),
        /// The BC shall describe the tool's input as a state and named questions, each question with a type, instructions and criteria.
        R4_2("R4.2", "The BC shall describe the tool's input as a state and named questions, each question with a type, instructions and criteria."),
        /// When the agent's model calls the tool, the BC shall decide the submitted state and questions as one decision.
        R4_3("R4.3", "When the agent's model calls the tool, the BC shall decide the submitted state and questions as one decision."),
        /// When the decision completes, the BC shall answer the tool call with one line per question, in question order, with the question's name, its type and its chosen value.
        R4_4("R4.4", "When the decision completes, the BC shall answer the tool call with one line per question, in question order, with the question's name, its type and its chosen value."),
        /// Where an answer carries a confidence, the BC shall add the confidence to that answer's line.
        R4_5("R4.5", "Where an answer carries a confidence, the BC shall add the confidence to that answer's line."),
        /// If the decision fails, then the BC shall answer the tool call with the reason of the failure.
        R4_6("R4.6", "If the decision fails, then the BC shall answer the tool call with the reason of the failure."),

        /// When a decision completes, the BC shall record it with the run id, turn and depth it ran under, the model, the input and output tokens and the elapsed time.
        R5_1("R5.1", "When a decision completes, the BC shall record it with the run id, turn and depth it ran under, the model, the input and output tokens and the elapsed time."),
        /// When a decision completes, the BC shall add its tokens to the tally of the run it ran under.
        R5_2("R5.2", "When a decision completes, the BC shall add its tokens to the tally of the run it ran under."),

        /// While no decision has been submitted, the BC shall load no model.
        R6_1("R6.1", "While no decision has been submitted, the BC shall load no model."),
        /// The BC shall send every decision of one process to the same decision provider.
        R6_2("R6.2", "The BC shall send every decision of one process to the same decision provider."),
        /// When the process ends, the BC shall release the decision provider.
        R6_3("R6.3", "When the process ends, the BC shall release the decision provider.");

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
