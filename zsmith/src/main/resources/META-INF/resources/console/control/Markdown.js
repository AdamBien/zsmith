/**
 * @typedef {{type: "text", text: string}
 *   | {type: "code", text: string}
 *   | {type: "bold"|"italic", children: Inline[]}
 *   | {type: "link", href: string, children: Inline[]}} Inline
 */

/**
 * @typedef {{type: "heading", level: number, children: Inline[]}
 *   | {type: "paragraph", children: Inline[]}
 *   | {type: "code", text: string}
 *   | {type: "list", ordered: boolean, items: Inline[][]}
 *   | {type: "quote", children: Inline[]}} Block
 */

const FENCE = /^\s*(```|~~~)/;
const HEADING = /^(#{1,6})\s+(.*?)\s*#*\s*$/;
const BULLET = /^\s*[-*+]\s+(.*)$/;
const NUMBER = /^\s*\d+[.)]\s+(.*)$/;
const QUOTE = /^\s*>\s?(.*)$/;

// the alternatives in the order they win: code keeps its content literal, a link is found
// before the emphasis inside it, and two markers before one
const INLINE = /`([^`]+)`|\[([^\]]+)\]\(([^)\s]+)\)|\*\*(.+?)\*\*|__(.+?)__|\*([^*\s][^*]*?)\*|\b_([^_\s][^_]*?)_\b/;

/**
 * Whether a link's address is a web address — the only kind a link is made for.
 * @param {string} address
 * @returns {boolean}
 */
const webAddress = (address) => {
    try {
        return ["http:", "https:"].includes(new URL(address).protocol);
    } catch {
        return false;
    }
};

/**
 * @param {string} text one line or one joined paragraph
 * @returns {Inline[]}
 */
export const inlines = (text) => {
    const match = INLINE.exec(text);
    if (!match) return text ? [{ type: "text", text }] : [];
    const [found, code, label, address, bold, boldAlt, italic, italicAlt] = match;
    const before = text.slice(0, match.index);
    const after = text.slice(match.index + found.length);
    const head = before ? [{ type: "text", text: before }] : [];
    return [...head, inline(found, code, label, address, bold ?? boldAlt, italic ?? italicAlt), ...inlines(after)];
};

const inline = (found, code, label, address, bold, italic) => {
    if (code !== undefined) return { type: "code", text: code };
    if (bold !== undefined) return { type: "bold", children: inlines(bold) };
    if (italic !== undefined) return { type: "italic", children: inlines(italic) };
    if (webAddress(address)) return { type: "link", href: address, children: inlines(label) };
    return { type: "text", text: found };
};

/**
 * Reads the core set of Markdown: headings, paragraphs, bold, italic, inline code,
 * fenced code blocks, ordered and unordered lists, links and block quotes. Everything
 * else — markup included — stays text.
 * @param {string} markdown
 * @returns {Block[]}
 */
export const blocks = (markdown) => {
    const lines = markdown.replaceAll("\r\n", "\n").split("\n");
    /** @type {Block[]} */
    const result = [];
    let at = 0;
    const take = (pattern) => {
        const taken = [];
        while (at < lines.length && pattern.test(lines[at])) {
            taken.push(pattern.exec(lines[at])[1]);
            at++;
        }
        return taken;
    };
    while (at < lines.length) {
        const line = lines[at];
        if (!line.trim()) {
            at++;
        } else if (FENCE.test(line)) {
            const fence = FENCE.exec(line)[1];
            const code = [];
            at++;
            while (at < lines.length && !lines[at].trim().startsWith(fence)) code.push(lines[at++]);
            at++;
            result.push({ type: "code", text: code.join("\n") });
        } else if (HEADING.test(line)) {
            const [, marks, title] = HEADING.exec(line);
            result.push({ type: "heading", level: marks.length, children: inlines(title) });
            at++;
        } else if (BULLET.test(line)) {
            result.push({ type: "list", ordered: false, items: take(BULLET).map(inlines) });
        } else if (NUMBER.test(line)) {
            result.push({ type: "list", ordered: true, items: take(NUMBER).map(inlines) });
        } else if (QUOTE.test(line)) {
            result.push({ type: "quote", children: inlines(take(QUOTE).join(" ")) });
        } else {
            const paragraph = [];
            while (at < lines.length && lines[at].trim() && !startsBlock(lines[at])) paragraph.push(lines[at++].trim());
            result.push({ type: "paragraph", children: inlines(paragraph.join(" ")) });
        }
    }
    return result;
};

const startsBlock = (line) =>
    [FENCE, HEADING, BULLET, NUMBER, QUOTE].some(pattern => pattern.test(line));
