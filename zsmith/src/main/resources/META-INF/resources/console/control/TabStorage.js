import store from "../../store.js";
import { initialState } from "../entity/ConsoleReducer.js";

const KEY = "zsmith.console";

/**
 * The conversation this browser tab kept: transcript, session id and inputs.
 * The prompt's text and an open call are not kept — a call does not outlive its page.
 * @returns {import("../entity/ConsoleReducer.js").ConsoleState | null} null for a new tab
 */
export const load = () => {
    try {
        const kept = JSON.parse(sessionStorage.getItem(KEY));
        if (!kept) return null;
        const inputs = kept.inputs ?? [];
        return {
            ...initialState,
            transcript: kept.transcript ?? [],
            session: kept.session ?? "",
            history: { inputs, shown: inputs.length }
        };
    } catch (cause) {
        console.error(new Error("the kept conversation is unreadable", { cause }));
        return null;
    }
};

/** Keeps the conversation for the life of the tab, on every change of it. */
export const keepInTab = () => {
    store.subscribe(() => {
        const { console: { transcript, session, history: { inputs } } } = store.getState();
        try {
            sessionStorage.setItem(KEY, JSON.stringify({ transcript, session, inputs }));
        } catch (cause) {
            console.error(new Error("the conversation cannot be kept", { cause }));
        }
    });
};
