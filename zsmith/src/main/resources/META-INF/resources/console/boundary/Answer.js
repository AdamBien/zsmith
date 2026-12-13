import { html } from "lit-html";
import { blocks } from "../control/Markdown.js";

/**
 * An agent's answer as rendered Markdown. Every text goes through a lit-html binding,
 * so markup in an answer is shown as text and never run.
 * @param {string} markdown
 */
export const answer = (markdown) => blocks(markdown).map(block);

/** @param {import("../control/Markdown.js").Block} node */
const block = (node) => {
    switch (node.type) {
        case "heading": return heading(node.level, node.children.map(inline));
        case "code": return html`<pre><code>${node.text}</code></pre>`;
        case "list": return node.ordered
            ? html`<ol>${node.items.map(item => html`<li>${item.map(inline)}</li>`)}</ol>`
            : html`<ul>${node.items.map(item => html`<li>${item.map(inline)}</li>`)}</ul>`;
        case "quote": return html`<blockquote>${node.children.map(inline)}</blockquote>`;
        default: return html`<p>${node.children.map(inline)}</p>`;
    }
};

// the page's h1 names the console, so an answer's headings start one level below it
const heading = (level, content) => {
    switch (level) {
        case 1: return html`<h2>${content}</h2>`;
        case 2: return html`<h3>${content}</h3>`;
        case 3: return html`<h4>${content}</h4>`;
        case 4: return html`<h5>${content}</h5>`;
        default: return html`<h6>${content}</h6>`;
    }
};

/** @param {import("../control/Markdown.js").Inline} node */
const inline = (node) => {
    switch (node.type) {
        case "code": return html`<code>${node.text}</code>`;
        case "bold": return html`<strong>${node.children.map(inline)}</strong>`;
        case "italic": return html`<em>${node.children.map(inline)}</em>`;
        case "link": return html`<a href="${node.href}" target="_blank" rel="noopener noreferrer">${node.children.map(inline)}</a>`;
        default: return node.text;
    }
};
