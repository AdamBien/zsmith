package airhacks.zsmith.agent.entity;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.SortedMap;
import java.util.TreeMap;

/// Everything around the model that decides how a run plays out, apart from what the user says:
/// two runs with the same [#id] ran on the same harness, so a difference between them is not
/// the harness's doing.
///
/// `instructions` is the system prompt without the recalled memories. Those change whenever the
/// agent stores one, and an identity that moves with them would never match across two sessions.
/// `skills` holds the bodies behind the skill catalog, because an edited skill changes a run
/// without changing a word of the prompt.
///
/// What a tool does is not covered, only how it is offered: a tool whose code changes under the
/// same name, description and schema leaves the identity as it was.
public record Harness(String version, String provider, String parameters, int maxIterations,
        String instructions, String tools, String skills) {

    static final int HASH_LENGTH = 16;

    public Harness {
        if (instructions == null) {
            instructions = "";
        }
    }

    public String id() {
        return hash(String.join("\n", this.version, this.provider, hash(this.parameters),
                String.valueOf(this.maxIterations), instructionsHash(), toolsHash(), skillsHash()));
    }

    public String instructionsHash() {
        return hash(this.instructions);
    }

    public String toolsHash() {
        return hash(this.tools);
    }

    public String skillsHash() {
        return hash(this.skills);
    }

    public SortedMap<String, String> toFields() {
        var fields = new TreeMap<String, String>();
        fields.put("version", this.version);
        fields.put("provider", this.provider);
        fields.put("parameters", this.parameters);
        fields.put("maxIterations", String.valueOf(this.maxIterations));
        fields.put("instructions", this.instructions);
        fields.put("tools", this.tools);
        fields.put("skills", this.skills);
        return fields;
    }

    static String hash(String text) {
        try {
            var digest = MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest).substring(0, HASH_LENGTH);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("every JDK ships SHA-256", e);
        }
    }
}
