import BElement from "../../BElement.js";
import { html } from "lit-html";
import { answer } from "./Answer.js";

const WHO = { person: "you", agent: "agent", error: "error", console: "console" };

class Transcript extends BElement {
    extractState({ console: { transcript, busy } }) {
        return { transcript, busy };
    }
    view() {
        const { transcript, busy } = this.state;
        return html`
        <ol role="log" aria-label="Transcript">
            ${transcript.map(({ kind, text }) => html`
            <li class="${kind}">
                <span class="who">${WHO[kind]}</span>
                <div class="text">${kind === "agent" ? answer(text) : text}</div>
            </li>
            `)}
        </ol>
        ${busy ? html`<p role="status">The agent is working…</p>` : html`<p role="status"></p>`}
        `;
    }
    triggerViewUpdate() {
        const entries = this.state.transcript?.length;
        super.triggerViewUpdate();
        if (this.state.transcript.length === entries && !this.state.busy) return;
        this.lastElementChild?.scrollIntoView({ block: "end" });
    }
}
customElements.define('b-console-transcript', Transcript);
