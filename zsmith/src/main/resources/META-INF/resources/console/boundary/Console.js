import BElement from "../../BElement.js";
import { html } from "lit-html";
import "./Transcript.js";
import "./Prompt.js";

class Console extends BElement {
    extractState() {
        return {};
    }
    view() {
        return html`
        <b-console-transcript></b-console-transcript>
        <b-console-prompt></b-console-prompt>
        `;
    }
}
customElements.define('b-console', Console);
