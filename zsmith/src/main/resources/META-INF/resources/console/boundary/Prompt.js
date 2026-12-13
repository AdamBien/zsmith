import BElement from "../../BElement.js";
import { html } from "lit-html";
import { recallNextInput, recallPreviousInput } from "../control/InputRecall.js";
import { promptChanged, submitInput } from "../control/Submission.js";

class Prompt extends BElement {
    extractState({ console: { prompt, busy } }) {
        return { prompt, busy };
    }
    view() {
        const { prompt, busy } = this.state;
        return html`
        <form aria-busy="${busy}" @submit="${event => this.submit(event)}">
            <label for="prompt">Prompt</label>
            <input id="prompt" name="prompt" type="text" autocomplete="off" autocapitalize="off" spellcheck="false"
                   autofocus enterkeyhint="send" placeholder="message or /help"
                   .value="${prompt}"
                   @input="${({ target: { value } }) => promptChanged(value)}"
                   @keydown="${event => this.recall(event)}">
        </form>
        `;
    }
    submit(event) {
        event.preventDefault();
        submitInput();
    }
    recall(event) {
        if (event.key === "ArrowUp") recallPreviousInput();
        else if (event.key === "ArrowDown") recallNextInput();
        else return;
        event.preventDefault();
        const { target } = event;
        target.setSelectionRange(target.value.length, target.value.length);
    }
    triggerViewUpdate() {
        super.triggerViewUpdate();
        // the prompt is where a person types next, whatever just changed
        this.querySelector("input").focus({ preventScroll: true });
    }
}
customElements.define('b-console-prompt', Prompt);
