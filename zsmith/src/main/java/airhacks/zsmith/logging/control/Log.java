package airhacks.zsmith.logging.control;

import java.io.PrintStream;
import java.util.EnumSet;

import airhacks.zsmith.configuration.control.ZCfg;

/// Copied from zcl, https://github.com/AdamBien/zcl — zero-dependency colour logger by Adam Bien, adapted to the channels and destinations of zsmith.
public enum Log {

    ERROR("❌", Color.RED, System.err),
    WARNING("⚠️", Color.YELLOW, System.out),
    INFO("ℹ️", Color.GREEN, System.out),
    DEBUG("🔍", Color.BASE01, System.out),
    AGENT("🤖", Color.BLUE, System.out),
    PROMPT("💬", Color.VIOLET, System.out),
    ANSWER("💡", Color.CYAN, System.out),
    TOOL("🔧", Color.MAGENTA, System.out),
    SKILL("⚡", Color.ORANGE, System.out),
    USER("👤", Color.BASE1, System.out),
    SUBAGENT("🔀", Color.BASE1, System.out),
    MEMORY("🧠", Color.BASE0, System.out),
    REQUEST("📤", Color.BASE00, System.out, "log.request"),
    RESPONSE("📥", Color.BASE00, System.out, "log.response"),
    LLM("🧩", Color.BASE01, System.out, "log.llm"),
    TOKENS("🪙", Color.BASE0, System.out);

    /// Resolved at write time rather than captured, so redirecting the process streams works.
    private final boolean toError;

    /// The conversation with the person running the agent, plus anything that has gone wrong.
    /// These are the user interface, not reporting about it, so no destination setting moves them.
    static final EnumSet<Log> PINNED = EnumSet.of(USER, ANSWER, PROMPT, ERROR, WARNING);

    enum Color {
        // Accents
        YELLOW("\033[38;2;181;137;0m"),       // Solarized Yellow #b58900
        ORANGE("\033[38;2;203;75;22m"),       // Solarized Orange #cb4b16
        RED("\033[38;2;220;50;47m"),          // Solarized Red #dc322f
        MAGENTA("\033[38;2;211;54;130m"),     // Solarized Magenta #d33682
        VIOLET("\033[38;2;108;113;196m"),     // Solarized Violet #6c71c4
        BLUE("\033[38;2;38;139;210m"),        // Solarized Blue #268bd2
        CYAN("\033[38;2;42;161;152m"),        // Solarized Cyan #2aa198
        GREEN("\033[38;2;133;153;0m"),        // Solarized Green #859900
        // Content greys — the foreground-safe Solarized base tones
        BASE01("\033[38;2;88;110;117m"),      // Solarized Base01 #586e75
        BASE00("\033[38;2;101;123;131m"),     // Solarized Base00 #657b83
        BASE0("\033[38;2;131;148;150m"),      // Solarized Base0 #839496
        BASE1("\033[38;2;147;161;161m");      // Solarized Base1 #93a1a1

        String code;

        Color(String code) {
            this.code = code;
        }
    }

    private final String emoji;
    private final String value;
    private final String configKey;
    private final static String RESET = "\u001B[0m";

    private Log(String emoji, Color color, PrintStream out) {
        this(emoji, color, out, null);
    }

    private Log(String emoji, Color color, PrintStream out, String configKey) {
        this.emoji = emoji;
        this.value = (color.code + "%s" + RESET);
        this.toError = (out == System.err);
        this.configKey = configKey;
    }

    String formatted(String raw) {
        return this.emoji + " " + this.value.formatted(raw);
    }

    void out(String message) {
        write(formatted(message), true);
    }

    void outInline(String message) {
        write(formatted(message), false);
    }

    void outEndline(String message) {
        write(" " + formatted(message), true);
    }

    /// Where output goes is a separate question from whether it is produced: a channel switched
    /// off stays off whatever the destination.
    void write(String colored, boolean newline) {
        if (this.configKey != null && !ZCfg.bool(this.configKey, false)) {
            return;
        }
        if (PINNED.contains(this)) {
            Destinations.print(console(), colored, newline);
            return;
        }
        Destinations.write(console(), colored, newline);
    }

    PrintStream console() {
        return this.toError ? System.err : System.out;
    }

    public static void error(String message) {
        Log.ERROR.out(message);
    }

    public static void error(String message, Exception e) {
        Log.ERROR.out(message + ": " + e.getMessage());
        e.printStackTrace(System.err);
    }

    public static void warning(String message) {
        Log.WARNING.out(message);
    }

    public static void info(String message) {
        Log.INFO.out(message);
    }

    public static void debug(String message) {
        Log.DEBUG.out(message);
    }

    public static void agent(String message) {
        Log.AGENT.out(message);
    }

    public static void prompt(String message) {
        Log.PROMPT.out(message);
    }

    public static void answer(String message) {
        Log.ANSWER.out(message);
    }

    public static void tool(String message) {
        Log.TOOL.out(message);
    }

    public static void toolStart(String message) {
        Log.TOOL.outEndline(message);
    }

    public static void toolEnd(String message) {
        Log.TOOL.outEndline(message);
    }

    public static void skill(String message) {
        Log.SKILL.out(message);
    }

    public static void user(String message) {
        Log.USER.out(message);
    }

    public static void subagent(String message) {
        Log.SUBAGENT.out(message);
    }

    public static void memory(String message) {
        Log.MEMORY.out(message);
    }

    public static void request(String message) {
        Log.REQUEST.out(message);
    }

    public static void response(String message) {
        Log.RESPONSE.out(message);
    }

    public static void llm(String message) {
        Log.LLM.out(message);
    }

    public static void tokens(String message) {
        Log.TOKENS.out(message);
    }

    /// Shortens a value for a log line and says how much was cut, so a long tool input or
    /// answer neither floods the console nor disappears without trace.
    public static String truncate(String text, int max) {
        return text.length() <= max ? text : text.substring(0, max) + "… (+%d chars)".formatted(text.length() - max);
    }

    public static void clearScreen() {
        System.out.println("\033c");
    }

    public static void stop(String message) {
        error(message);
        System.exit(0);
    }
}
