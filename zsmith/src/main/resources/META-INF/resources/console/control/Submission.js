import { createAction } from "@reduxjs/toolkit";
import store from "../../store.js";
import { sendMessage, triggerAct } from "./AgentCalls.js";

const HELP = [
    "/act [seed]  let the agent act on its own, or from the seed",
    "/session     show the session id of this conversation",
    "/new         forget the session and empty the transcript",
    "/help        show this list",
    "anything else is sent to the agent as a message"
].join("\n");

export const promptChangedAction = createAction("promptChangedAction");
export const promptChanged = (text) => {
    store.dispatch(promptChangedAction(text));
};

export const inputSubmittedAction = createAction("inputSubmittedAction");
export const entryAddedAction = createAction("entryAddedAction");
export const sessionStartedAction = createAction("sessionStartedAction");

const tell = (text) => store.dispatch(entryAddedAction({ kind: "console", text }));
const refuse = (text) => store.dispatch(entryAddedAction({ kind: "error", text }));

/**
 * Takes the text of the prompt as one input: a command when it starts with `/`,
 * a message to the agent otherwise. Blank text and text submitted while a call is
 * open are not an input — nothing is sent and the prompt keeps its text.
 * @returns {Promise<void>}
 */
export const submitInput = async () => {
    const { console: { prompt, busy } } = store.getState();
    const input = prompt.trim();
    if (!input || busy) return;
    store.dispatch(inputSubmittedAction(input));
    if (!input.startsWith("/")) return sendMessage(input);

    const [command] = input.split(/\s+/);
    switch (command) {
        case "/act": return triggerAct(input.slice(command.length).trim());
        case "/session": return showSession();
        case "/new": return startSession();
        case "/help": return showHelp();
        default: refuse(`Unknown command: ${input}. Type /help for the commands.`);
    }
};

export const showSession = () => {
    const { console: { session } } = store.getState();
    tell(session ? `Session: ${session}` : "No session is established yet.");
};

export const startSession = () => {
    store.dispatch(sessionStartedAction());
};

export const showHelp = () => {
    tell(HELP);
};
