package airhacks.zsmith.configuration.control;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Properties;
import java.util.stream.Stream;

/**
 * Configuration loader that reads properties in order:
 * 1. ~/.[appName]/app.properties (global)
 * 2. ./app.properties (local, overwrites global)
 * 3. System properties (highest priority)
 * 
 * <pre>
 * // Initialize once at application startup
 * ZCfg.loadBaseConfig("myapp");
 * 
 * // Access configuration values
 * var port = ZCfg.integer("server.port", 8080);
 * var debug = ZCfg.bool("debug.enabled", false);
 * var dbUrl = ZCfg.string("db.url", "localhost:5432");
 * </pre>
 *
 * <p>Copied from zcfg, https://github.com/AdamBien/zcfg — zero-dependency configuration utility by Adam Bien,
 * extended with the per-agent configuration and directories of zsmith.
 */
public class ZCfg {

    static final String PROPERTIES_FILE = "app.properties";

    static final String SANDBOX_DIR = "agent-io";

    static final String DATABASE_DIR = "memory";

    static Properties CACHE;
    public static String APP_NAME;

    /// The configuration and data directory of the application: `~/.{appName}`.
    public static Path homeDirectory() {
        return Path.of(System.getProperty("user.home"), "." + APP_NAME);
    }

    public static Path agentDirectory(String agentName) {
        return homeDirectory().resolve(agentName);
    }

    /// The browsable database of a single agent. Episodic memory and the improvement
    /// log are separate tables of this one database.
    public static Path agentDatabase(String agentName) {
        return agentDirectory(agentName).resolve(DATABASE_DIR);
    }

    /// The database every agent shares, holding what is known about the user.
    public static Path sharedDatabase() {
        return homeDirectory().resolve(DATABASE_DIR);
    }

    public static void loadBaseConfig(String appName) {
        APP_NAME = appName;
        CACHE = loadProperties(appName);
    }

    /**
     * Loads properties from global (~/.{appName}/app.properties), local (./app.properties),
     * and system properties, with each layer overwriting the previous.
     *
     * @param appName used to locate the global config directory
     * @return merged properties with system properties taking highest priority
     */
    static Properties loadProperties(String appName) {
        var properties = new Properties();

        // Load global properties from ~/.[appName]/app.properties
        var userHome = System.getProperty("user.home");
        var globalConfig = Path.of(userHome, "." + appName, PROPERTIES_FILE);
        if (Files.exists(globalConfig)) {
            loadFromFile(globalConfig, properties);
        }

        // Load local properties from ./app.properties (overwrites global)
        var localConfig = Path.of(PROPERTIES_FILE);
        if (Files.exists(localConfig)) {
            loadFromFile(localConfig, properties);
        }

        // System properties have highest priority
        properties.putAll(System.getProperties());

        return properties;
    }

    /**
     * Loads configuration for a named agent, overriding base properties with values
     * from ~/.{appName}/{agentName}/app.properties and ./{agentName}/app.properties.
     *
     * @param agentName the agent instance name used to locate its configuration
     * @throws IllegalStateException if {@link #loadBaseConfig(String)} has not been called first
     */
    public static void loadNamedAgentConfig(String agentName) {
        if (CACHE == null)
            throw new IllegalStateException("Call ZCfg.loadBaseConfig(appName) first");
        var userHome = System.getProperty("user.home");
        var globalAgentConfig = Path.of(userHome, "." + APP_NAME, agentName, PROPERTIES_FILE);
        if (Files.exists(globalAgentConfig)) {
            loadFromFile(globalAgentConfig, CACHE);
        }
        var localAgentConfig = Path.of(agentName, PROPERTIES_FILE);
        if (Files.exists(localAgentConfig)) {
            loadFromFile(localAgentConfig, CACHE);
        }
    }

static void loadFromFile(Path file, Properties properties) {
        try (var is = Files.newBufferedReader(file)) {
            properties.load(is);
        } catch (IOException e) {
            throw new IllegalStateException("Cannot load properties from: " + file, e);
        }
    }

    public static String string(String key) {
        if (CACHE == null)
            throw new IllegalStateException("Call ZCfg.loadBaseConfig(appName) first");
        return CACHE.getProperty(key);
    }

    public static String string(String key, String defaultValue) {
        if (CACHE == null)
            throw new IllegalStateException("Call ZCfg.loadBaseConfig(appName) first");
        return CACHE.getProperty(key, defaultValue);
    }

    public static String requiredString(String key) {
        var value = string(key);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("Missing required configuration: '" + key + "'");
        }
        return value;
    }

    public static Path defaultSandboxPath(String agentName) {
        var userHome = System.getProperty("user.home");
        var sandboxDir = Path.of(userHome, "." + APP_NAME, agentName, SANDBOX_DIR);
        try {
            Files.createDirectories(sandboxDir);
        } catch (IOException e) {
            throw new IllegalStateException("Cannot create sandbox directory: " + sandboxDir, e);
        }
        return sandboxDir;
    }

    public static Path sandboxPath(String agentName) {
        var configured = string("sandbox.path");
        if (configured != null && !configured.isBlank()) {
            return Path.of(configured);
        }
        return defaultSandboxPath(agentName);
    }

    public static int integer(String key, int defaultValue) {
        if (CACHE == null)
            throw new IllegalStateException("Call ZCfg.loadBaseConfig(appName) first");
        var value = CACHE.getProperty(key);
        return value != null ? Integer.parseInt(value) : defaultValue;
    }

    public static boolean bool(String key, boolean defaultValue) {
        if (CACHE == null)
            throw new IllegalStateException("Call ZCfg.loadBaseConfig(appName) first");
        var value = CACHE.getProperty(key);
        return value != null ? Boolean.parseBoolean(value) : defaultValue;
    }

    /**
     * Retrieves comma-separated values as a list, trimming whitespace from each element.
     *
     * @param key the configuration key
     * @return list of trimmed values, empty list if key doesn't exist
     */
    public static List<String> strings(String key) {
        if (CACHE == null)
            throw new IllegalStateException("Call ZCfg.loadBaseConfig(appName) first");
        var value = CACHE.getProperty(key);
        if (value == null)
            return List.of();
        return split(value);
    }

    /**
     * Retrieves comma-separated values as paths, expanding a leading {@code ~}
     * to the user's home directory.
     *
     * @param key the configuration key
     * @return list of expanded paths, empty list if key doesn't exist
     */
    public static List<Path> paths(String key) {
        return strings(key).stream()
                .map(ZCfg::expandHome)
                .toList();
    }

    static Path expandHome(String value) {
        var userHome = System.getProperty("user.home");
        if (value.equals("~")) {
            return Path.of(userHome);
        }
        if (value.startsWith("~/")) {
            return Path.of(userHome, value.substring(2));
        }
        return Path.of(value);
    }

    public static void storeAgentProperty(String agentName, String key, String value) {
        var userHome = System.getProperty("user.home");
        var agentConfigDir = Path.of(userHome, "." + APP_NAME, agentName);
        try {
            Files.createDirectories(agentConfigDir);
        } catch (IOException e) {
            throw new IllegalStateException("Cannot create config directory: " + agentConfigDir, e);
        }
        var configFile = agentConfigDir.resolve(PROPERTIES_FILE);
        var props = new Properties();
        if (Files.exists(configFile)) {
            loadFromFile(configFile, props);
        }
        props.setProperty(key, value);
        try (var writer = Files.newBufferedWriter(configFile)) {
            props.store(writer, null);
        } catch (IOException e) {
            throw new IllegalStateException("Cannot write properties to: " + configFile, e);
        }
        CACHE.setProperty(key, value);
    }

    static List<String> split(String value) {
        var values = value.split(",");
        return Stream.of(values)
                .map(String::trim)
                .toList();
    }
}