import { createReducer } from "@reduxjs/toolkit";
import { agentAnsweredAction, callFailedAction, callOpenedAction } from "../control/AgentCalls.js";
import { nextInputRecalledAction, previousInputRecalledAction } from "../control/InputRecall.js";
import {
    entryAddedAction, inputSubmittedAction, promptChangedAction, sessionStartedAction
} from "../control/Submission.js";

/**
 * @typedef {Object} Entry one line of the conversation as this tab saw it
 * @property {"person"|"agent"|"error"|"console"} kind who wrote it
 * @property {string} text as written; an agent's text is Markdown
 */

/**
 * @typedef {Entry[]} Transcript the entries in the order they were added
 */

/**
 * @typedef {string} Session the session id the agent answered, empty while none is known
 */

/**
 * @typedef {Object} InputHistory
 * @property {string[]} inputs every submitted input, oldest first
 * @property {number} shown index of the input shown in the prompt; `inputs.length` for a new input
 */

/**
 * @typedef {Object} ConsoleState
 * @property {Transcript} transcript
 * @property {Session} session
 * @property {InputHistory} history
 * @property {string} prompt the text in the prompt
 * @property {boolean} busy whether a call to the agent is open
 */

/** @type {ConsoleState} */
export const initialState = {
    transcript: [],
    session: "",
    history: { inputs: [], shown: 0 },
    prompt: "",
    busy: false
};

export const consoleReducer = createReducer(initialState, (builder) => {
    builder.addCase(promptChangedAction, (state, { payload }) => {
        state.prompt = payload;
    }).addCase(inputSubmittedAction, (state, { payload }) => {
        state.transcript.push({ kind: "person", text: payload });
        state.history.inputs.push(payload);
        state.history.shown = state.history.inputs.length;
        state.prompt = "";
    }).addCase(entryAddedAction, (state, { payload }) => {
        state.transcript.push(payload);
    }).addCase(sessionStartedAction, (state) => {
        state.session = "";
        state.transcript = [];
    }).addCase(callOpenedAction, (state) => {
        state.busy = true;
    }).addCase(agentAnsweredAction, (state, { payload: { text, session } }) => {
        state.busy = false;
        state.transcript.push({ kind: "agent", text });
        if (session) state.session = session;
    }).addCase(callFailedAction, (state, { payload: { text, session } }) => {
        state.busy = false;
        state.transcript.push({ kind: "error", text });
        if (session) state.session = session;
    }).addCase(previousInputRecalledAction, (state) => {
        const { inputs, shown } = state.history;
        if (shown === 0) return;
        state.history.shown = shown - 1;
        state.prompt = inputs[shown - 1];
    }).addCase(nextInputRecalledAction, (state) => {
        const { inputs, shown } = state.history;
        if (shown >= inputs.length) return;
        state.history.shown = shown + 1;
        state.prompt = shown + 1 === inputs.length ? "" : inputs[shown + 1];
    });
});
