import { createAction } from "@reduxjs/toolkit";
import store from "../../store.js";

const CHAT_PATH = "/chat";
const ACT_PATH = "/act";
const SESSION_HEADER = "X-Session-Id";

export const callOpenedAction = createAction("callOpenedAction");
export const agentAnsweredAction = createAction("agentAnsweredAction");
export const callFailedAction = createAction("callFailedAction");

/**
 * Sends a message to the agent and adds its answer to the transcript.
 * @param {string} message
 * @returns {Promise<void>}
 */
export const sendMessage = (message) => call(CHAT_PATH, message);

/**
 * Lets the agent act, from the seed or — with an empty seed — from its own trigger.
 * @param {string} seed
 * @returns {Promise<void>}
 */
export const triggerAct = (seed) => call(ACT_PATH, seed);

/**
 * One call within the session of this tab; the first call carries no session id and
 * adopts the one the agent answers.
 * @param {string} path
 * @param {string} text
 * @returns {Promise<void>}
 */
const call = async (path, text) => {
    const { console: { session } } = store.getState();
    store.dispatch(callOpenedAction());
    try {
        const response = await fetch(path, {
            method: "POST",
            headers: session ? { [SESSION_HEADER]: session } : {},
            body: text
        });
        const answered = response.headers.get(SESSION_HEADER) ?? "";
        const answer = await response.text();
        if (response.ok) {
            store.dispatch(agentAnsweredAction({ text: answer, session: answered }));
        } else {
            store.dispatch(callFailedAction({ text: `${response.status}: ${answer}`, session: answered }));
        }
    } catch (cause) {
        console.error(new Error("the agent is unreachable", { cause }));
        store.dispatch(callFailedAction({ text: "The agent is unreachable.", session: "" }));
    }
};
