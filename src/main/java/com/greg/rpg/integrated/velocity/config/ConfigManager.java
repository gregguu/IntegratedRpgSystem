package com.greg.rpg.integrated.velocity.config;

import com.greg.rpg.integrated.velocity.IntegratedRpgSystem;
import com.greg.rpg.integrated.velocity.util.YamlConfig;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;

public class ConfigManager {
    private final IntegratedRpgSystem plugin;
    private YamlConfig config;
    private File configFile;
    private String redisHost;
    private int redisPort;
    private String redisPassword;
    private String pterodactylApiUrl;
    private String pterodactylApiKey;
    private String pterodactylUserId;
    private int queueSendDelay;
    private int serverDataRefresh;
    private boolean debug;
    private String hubQueue;
    private int partyLeaderGraceSeconds;
    private String priorityMode;
    private String staffPermission;
    private final Map<String, ConfigManager.PriorityEntry> priorityEntries = new LinkedHashMap<>();
    private final Map<String, ConfigManager.RegularQueueConfig> regularQueues = new LinkedHashMap<>();
    private final Map<String, ConfigManager.ClusterConfig> clusters = new LinkedHashMap<>();
    private final Map<String, ConfigManager.MinigameConfig> minigames = new LinkedHashMap<>();
    private final Map<String, ConfigManager.ServerConfig> servers = new LinkedHashMap<>();
    private final Map<String, String> messages = new HashMap<>();

    public ConfigManager(IntegratedRpgSystem plugin) {
        this.plugin = plugin;
    }

    public void load() {
        if (!this.plugin.getDataFolder().exists() && !this.plugin.getDataFolder().mkdirs()) {
            this.plugin.getLogger().warn("Could not create plugin data folder.");
        }

        this.configFile = new File(this.plugin.getDataFolder(), "config.yml");
        if (!this.configFile.exists()) {
            // Coming from Waterfall: its folder is plugins/IntegratedRpgSystem, Velocity's is plugins/integratedrpgsystem
            File old = new File(new File(this.plugin.getDataFolder().getAbsoluteFile().getParentFile(), "IntegratedRpgSystem"), "config.yml");
            if (old.isFile()) {
                try {
                    Files.copy(old.toPath(), this.configFile.toPath());
                    this.plugin.getLogger().info("Copied config.yml from " + old.getParentFile().getPath() + " (the BungeeCord/Waterfall folder).");
                } catch (IOException e) {
                    this.plugin.getLogger().warn("Could not copy the BungeeCord/Waterfall config.yml: " + e.getMessage());
                }
            }
        }

        if (!this.configFile.exists()) {
            try (InputStream in = this.plugin.getResourceAsStream("bungee-config.yml")) {
                if (in != null) {
                    Files.copy(in, this.configFile.toPath(), StandardCopyOption.REPLACE_EXISTING);
                }
            } catch (IOException e) {
                this.plugin.getLogger().error("Failed to write default config.yml: " + e.getMessage());
            }
        }

        try {
            this.config = YamlConfig.load(this.configFile);
        } catch (IOException e) {
            this.plugin.getLogger().error("Failed to load config.yml: " + e.getMessage());
            this.config = new YamlConfig();
        }

        this.parse();
    }

    public void reload() {
        this.load();
    }

    private void parse() {
        this.priorityEntries.clear();
        this.regularQueues.clear();
        this.clusters.clear();
        this.minigames.clear();
        this.servers.clear();
        this.messages.clear();
        this.redisHost = this.config.getString("redis.host", "localhost");
        this.redisPort = this.config.getInt("redis.port", 6379);
        boolean redisPwEnabled = this.config.getBoolean("redis.password.enabled", false);
        this.redisPassword = redisPwEnabled ? this.config.getString("redis.password.password", "") : null;
        this.pterodactylApiUrl = stripTrailingSlash(this.config.getString("pterodactyl.api_url", ""));
        this.pterodactylApiKey = this.config.getString("pterodactyl.api_key", "");
        this.pterodactylUserId = this.config.getString("pterodactyl.user_id", "1");
        this.queueSendDelay = this.config.getInt("queue_send_delay", 1);
        this.serverDataRefresh = this.config.getInt("server_data_refresh", 5);
        this.debug = this.config.getBoolean("debug", false);
        this.hubQueue = this.config.getString("hub_queue", "lobby");
        this.partyLeaderGraceSeconds = this.config.getInt("party_leader_grace_seconds", 300);
        this.priorityMode = this.config.getString("priority.mode", "PERMISSIONS");
        this.staffPermission = this.config.getString("priority.staff_permission", "integrated.staff");
        YamlConfig permSection = this.config.getSection("priority.permission");
        if (permSection != null) {
            for (String key : permSection.getKeys()) {
                String perm = permSection.getString(key + ".permission", "");
                int prio = permSection.getInt(key + ".priority", 0);
                this.priorityEntries.put(key, new ConfigManager.PriorityEntry(key, perm, prio));
            }
        }

        YamlConfig sv = this.config.getSection("servers");
        if (sv != null) {
            for (String key : sv.getKeys()) {
                ConfigManager.ServerConfig s = new ConfigManager.ServerConfig();
                s.name = key;
                s.maxPlayers = sv.getInt(key + ".max_players", 100);
                s.permission = sv.getString(key + ".permission", "");
                this.servers.put(key, s);
            }
        }

        YamlConfig rq = this.config.getSection("regular_queues");
        if (rq != null) {
            for (String key : rq.getKeys()) {
                ConfigManager.RegularQueueConfig r = new ConfigManager.RegularQueueConfig();
                r.name = key;
                String single = rq.getString(key + ".server", "");
                List<String> multi = rq.getStringList(key + ".servers");
                r.servers = new ArrayList<>();
                if (!single.isEmpty()) {
                    r.servers.add(single);
                }

                for (String m : multi) {
                    if (!r.servers.contains(m)) {
                        r.servers.add(m);
                    }
                }

                if (r.servers.isEmpty()) {
                    r.servers.add(key);
                }

                r.bufferSize = rq.getInt(key + ".buffer_size", 0);
                r.playerSendInterval = rq.getInt(key + ".player_send_interval", 1);
                r.permission = rq.getString(key + ".permission", "");
                this.regularQueues.put(key, r);
            }
        }

        YamlConfig cl = this.config.getSection("clusters");
        if (cl != null) {
            for (String key : cl.getKeys()) {
                ConfigManager.ClusterConfig c = new ConfigManager.ClusterConfig();
                c.name = key;
                c.displayName = cl.getString(key + ".display_name", key);
                c.servers = new ArrayList<>(cl.getStringList(key + ".servers"));
                c.defaultServer = cl.getString(key + ".default_server", c.servers.isEmpty() ? "" : c.servers.get(0));
                c.bufferSize = cl.getInt(key + ".buffer_size", 0);
                c.playerSendInterval = cl.getInt(key + ".player_send_interval", 1);
                c.permission = cl.getString(key + ".permission", "");
                this.clusters.put(key, c);
            }
        }

        YamlConfig mg = this.config.getSection("minigames");
        if (mg != null) {
            for (String key : mg.getKeys()) {
                ConfigManager.MinigameConfig mx = new ConfigManager.MinigameConfig();
                mx.name = key;
                mx.enabled = mg.getBoolean(key + ".enabled", true);
                mx.displayName = mg.getString(key + ".display_name", "");
                mx.icon = mg.getString(key + ".icon", "ENDER_EYE");
                mx.description = new ArrayList<>(mg.getStringList(key + ".description"));
                mx.baseServerName = mg.getString(key + ".base_server_name", key);
                mx.staticServers = new ArrayList<>(mg.getStringList(key + ".static_servers"));
                mx.minInstances = mg.getInt(key + ".min_instances", 1);
                mx.maxInstances = mg.getInt(key + ".max_instances", 5);
                mx.maxPlayers = mg.getInt(key + ".max_players", 16);
                mx.startThreshold = mg.getInt(key + ".start_threshold", 80);
                mx.pickPermission = mg.getString(key + ".pick_permission", "integrated.minigame.pick");
                mx.spectateEnabled = mg.getBoolean(key + ".spectate", true);
                mx.maxSpectators = mg.getInt(key + ".max_spectators", 8);
                mx.spectatePermission = mg.getString(key + ".spectate_permission", "");
                mx.autoscale = mg.getBoolean(key + ".autoscale", true);
                mx.terminateIdle = mg.getBoolean(key + ".terminate_idle", true);
                mx.scaleMode = mg.getString(key + ".scale_mode", "capacity").trim().toLowerCase();
                mx.launchCooldownSeconds = mg.getInt(key + ".launch_cooldown", 180);
                mx.templateRepo = mg.getString(key + ".template_repo", "");
                mx.templateBranch = mg.getString(key + ".template_branch", "main");
                mx.templateToken = mg.getString(key + ".template_token", "");
                mx.templateMap = mg.getString(key + ".template_map", "");
                mx.host = mg.getString(key + ".host", "localhost");
                mx.basePort = mg.getInt(key + ".base_port", 25600);
                mx.nestId = mg.getString(key + ".nest_id", "1");
                mx.eggId = mg.getString(key + ".egg_id", "15");
                mx.locationId = mg.getString(key + ".location_id", mg.getString(key + ".node_id", "1"));
                mx.portRange = mg.getString(key + ".port_range", "25500-25600");
                mx.dockerImage = mg.getString(key + ".docker_image", "ghcr.io/pterodactyl/yolks:java_17");
                mx.startupCommand = mg.getString(key + ".startup_command", "java -Xms128M -Xmx{{SERVER_MEMORY}}M -jar {{SERVER_JARFILE}}");
                mx.memoryMb = mg.getInt(key + ".memory", 1024);
                mx.swapMb = mg.getInt(key + ".swap", 0);
                mx.diskMb = mg.getInt(key + ".disk", 3072);
                mx.cpuPct = mg.getInt(key + ".cpu", 100);
                mx.startOnCompletion = mg.getBoolean(key + ".start_on_completion", true);
                YamlConfig envSection = mg.getSection(key + ".environment");
                if (envSection != null) {
                    for (String envKey : envSection.getKeys()) {
                        Object raw = envSection.get(envKey);
                        mx.environment.put(envKey, raw == null ? "" : raw.toString());
                    }
                }

                this.minigames.put(key, mx);
            }
        }

        YamlConfig ms = this.config.getSection("messages");
        if (ms != null) {
            for (String key : ms.getKeys()) {
                this.messages.put(key, ms.getString(key, ""));
            }
        }
    }

    private static String stripTrailingSlash(String s) {
        return s != null && s.endsWith("/") ? s.substring(0, s.length() - 1) : s;
    }

    public String getRedisHost() {
        return this.redisHost;
    }

    public int getRedisPort() {
        return this.redisPort;
    }

    public String getRedisPassword() {
        return this.redisPassword;
    }

    public String getPterodactylApiUrl() {
        return this.pterodactylApiUrl;
    }

    public String getPterodactylApiKey() {
        return this.pterodactylApiKey;
    }

    public String getPterodactylUserId() {
        return this.pterodactylUserId;
    }

    public int getQueueSendDelay() {
        return this.queueSendDelay;
    }

    public int getServerDataRefresh() {
        return this.serverDataRefresh;
    }

    public boolean isDebug() {
        return this.debug;
    }

    public String getHubQueue() {
        return this.hubQueue;
    }

    public int getPartyLeaderGraceSeconds() {
        return this.partyLeaderGraceSeconds;
    }

    public String getPriorityMode() {
        return this.priorityMode;
    }

    public String getStaffPermission() {
        return this.staffPermission;
    }

    public Collection<ConfigManager.PriorityEntry> getPriorityEntries() {
        return this.priorityEntries.values();
    }

    public Map<String, ConfigManager.RegularQueueConfig> getRegularQueues() {
        return this.regularQueues;
    }

    public Map<String, ConfigManager.ClusterConfig> getClusters() {
        return this.clusters;
    }

    public Map<String, ConfigManager.MinigameConfig> getMinigames() {
        return this.minigames;
    }

    public Map<String, ConfigManager.ServerConfig> getServers() {
        return this.servers;
    }

    public ConfigManager.ClusterConfig findClusterOf(String serverName) {
        if (serverName == null) {
            return null;
        } else {
            for (ConfigManager.ClusterConfig c : this.clusters.values()) {
                if (c.servers.contains(serverName)) {
                    return c;
                }
            }

            return null;
        }
    }

    public ConfigManager.MinigameConfig findMinigameOf(String serverName) {
        if (serverName == null) {
            return null;
        } else {
            for (ConfigManager.MinigameConfig m : this.minigames.values()) {
                if (m.staticServers.contains(serverName)) {
                    return m;
                }

                if (serverName.startsWith(m.baseServerName + "_")) {
                    return m;
                }
            }

            return null;
        }
    }

    public String getMessage(String key, String def) {
        return this.messages.getOrDefault(key, def);
    }

    public String getMessage(String key, String def, Map<String, String> placeholders) {
        String raw = this.getMessage(key, def);
        if (placeholders != null) {
            for (Entry<String, String> e : placeholders.entrySet()) {
                raw = raw.replace("%" + e.getKey() + "%", e.getValue());
            }
        }

        return raw;
    }

    public static class ClusterConfig {
        public String name;
        public String displayName;
        public String defaultServer;
        public List<String> servers;
        public int bufferSize;
        public int playerSendInterval;
        public String permission;
    }

    public static class MinigameConfig {
        public String name;
        public boolean enabled;
        public String displayName;
        public String icon;
        public List<String> description = new ArrayList<>();
        public String baseServerName;
        public List<String> staticServers = new ArrayList<>();
        public int minInstances;
        public int maxInstances;
        public int maxPlayers;
        public int startThreshold;
        public int basePort;
        public String pickPermission;
        public boolean spectateEnabled;
        public int maxSpectators;
        public String spectatePermission;
        public boolean autoscale;
        public boolean terminateIdle;
        public String scaleMode;
        public int launchCooldownSeconds;
        public String templateRepo;
        public String templateBranch;
        public String templateToken;
        public String templateMap;
        public String host;
        public String nestId;
        public String eggId;
        public String locationId;
        public String portRange;
        public String dockerImage;
        public String startupCommand;
        public int memoryMb;
        public int swapMb;
        public int diskMb;
        public int cpuPct;
        public boolean startOnCompletion;
        public Map<String, String> environment = new HashMap<>();
    }

    public static class PriorityEntry {
        public final String name;
        public final String permission;
        public final int priority;

        public PriorityEntry(String name, String permission, int priority) {
            this.name = name;
            this.permission = permission;
            this.priority = priority;
        }
    }

    public static class RegularQueueConfig {
        public String name;
        public List<String> servers;
        public int bufferSize;
        public int playerSendInterval;
        public String permission;
    }

    public static class ServerConfig {
        public String name;
        public int maxPlayers;
        public String permission;
    }
}
