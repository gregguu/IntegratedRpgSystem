package com.greg.rpg.integrated.velocity.data;

import com.velocitypowered.api.scheduler.ScheduledTask;
import com.greg.rpg.integrated.velocity.IntegratedRpgSystem;
import com.greg.rpg.integrated.velocity.config.ConfigManager;
import com.greg.rpg.integrated.velocity.queue.ServerQueue;
import com.greg.rpg.integrated.common.GameState;
import com.greg.rpg.integrated.lib.gson.JsonArray;
import com.greg.rpg.integrated.lib.gson.JsonObject;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

public class ServerDataManager {
    private static final int CACHE_TTL_SECONDS = 300;
    private static final int REDEPLOY_TTL_SECONDS = 3600;
    private static final int DIRECTORY_TTL_SECONDS = 30;
    private static final String KEY_PREFIX = "server:";
    private static final String PLAYERS_SUFFIX = ":players";
    private static final String STATE_SUFFIX = ":state";
    private static final String VERSION_SUFFIX = ":version";
    private static final String SPECTATORS_SUFFIX = ":spectators";
    private static final String SPECLOCK_SUFFIX = ":speclock";
    private static final String REDEPLOY_SUFFIX = ":redeploy";
    private final IntegratedRpgSystem plugin;
    private final ConcurrentHashMap<String, Integer> playerCounts = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, GameState> gameStates = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, String> templateVersions = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Integer> spectatorCounts = new ConcurrentHashMap<>();
    private final Set<String> spectateLocked = ConcurrentHashMap.newKeySet();
    private final Set<String> liveStates = ConcurrentHashMap.newKeySet();
    private ScheduledTask refreshTask;

    public ServerDataManager(IntegratedRpgSystem plugin) {
        this.plugin = plugin;
        int refresh = plugin.getConfigManager().getServerDataRefresh();
        this.refreshTask = plugin.schedule(this::refreshAll, refresh, refresh, TimeUnit.SECONDS);
    }

    private void refreshAll() {
        for (String server : this.plugin.serverNames()) {
            String redisVal = this.plugin.getRedisManager().get("server:" + server + ":players");
            boolean counted = false;
            if (redisVal != null) {
                try {
                    this.playerCounts.put(server, Integer.parseInt(redisVal));
                    counted = true;
                } catch (NumberFormatException e) {
                }
            }

            if (!counted) {
                this.playerCounts.put(server, this.plugin.getProxy().getServer(server).orElse(null).getPlayersConnected().size());
            }

            String stateVal = this.plugin.getRedisManager().get("server:" + server + ":state");
            if (stateVal != null) {
                this.gameStates.put(server, GameState.from(stateVal));
                this.liveStates.add(server);
            } else {
                this.gameStates.remove(server);
                this.liveStates.remove(server);
            }

            String spectatorVal = this.plugin.getRedisManager().get("server:" + server + ":spectators");
            if (spectatorVal != null) {
                try {
                    this.spectatorCounts.put(server, Integer.parseInt(spectatorVal));
                } catch (NumberFormatException e) {
                    this.spectatorCounts.remove(server);
                }
            } else {
                this.spectatorCounts.remove(server);
            }

            if ("1".equals(this.plugin.getRedisManager().get("server:" + server + ":speclock"))) {
                this.spectateLocked.add(server);
            } else {
                this.spectateLocked.remove(server);
            }

            String versionVal = this.plugin.getRedisManager().get("server:" + server + ":version");
            if (versionVal != null) {
                this.templateVersions.put(server, versionVal);
            } else {
                this.templateVersions.remove(server);
            }
        }

        this.publishDirectory();
    }

    private void publishDirectory() {
        if (this.plugin.getQueueManager() != null) {
            JsonArray types = new JsonArray();

            for (ConfigManager.MinigameConfig mg : this.plugin.getConfigManager().getMinigames().values()) {
                if (mg.enabled) {
                    ServerQueue q = this.plugin.getQueueManager().getQueue(mg.name);
                    if (q != null) {
                        JsonArray instances = new JsonArray();
                        int ingame = 0;
                        int joinable = 0;
                        int players = 0;

                        for (String server : q.getTargetServers()) {
                            if (this.hasLiveState(server)) {
                                GameState st = this.getGameState(server);
                                int count = this.getPlayingCount(server);
                                JsonObject o = new JsonObject();
                                o.addProperty("s", server);
                                o.addProperty("st", st.name());
                                o.addProperty("p", count);
                                o.addProperty("sp", this.getSpectatorCount(server));
                                o.addProperty("sm", mg.maxSpectators);
                                o.addProperty("lock", this.isSpectateLocked(server));
                                o.addProperty("m", mg.maxPlayers);
                                instances.add(o);
                                players += count;
                                if (st.isSpectatable()) {
                                    ingame++;
                                }

                                if (st.isJoinable() && count < mg.maxPlayers) {
                                    joinable++;
                                }
                            }
                        }

                        this.plugin.getRedisManager().setEx("minigame:" + mg.name + ":instances", instances.toString(), 30);
                        JsonObject typeInfo = new JsonObject();
                        typeInfo.addProperty("t", mg.name);
                        typeInfo.addProperty("d", mg.displayName != null && !mg.displayName.isEmpty() ? mg.displayName : mg.name);
                        typeInfo.addProperty("icon", mg.icon == null ? "ENDER_EYE" : mg.icon);
                        JsonArray desc = new JsonArray();

                        for (String line : mg.description) {
                            desc.add(line);
                        }

                        typeInfo.add("desc", desc);
                        typeInfo.addProperty("spectate", mg.spectateEnabled);
                        typeInfo.addProperty("pick", mg.pickPermission == null ? "" : mg.pickPermission);
                        typeInfo.addProperty("ingame", ingame);
                        typeInfo.addProperty("joinable", joinable);
                        typeInfo.addProperty("players", players);
                        typeInfo.addProperty("max", mg.maxPlayers);
                        typeInfo.addProperty("total", instances.size());
                        types.add(typeInfo);
                    }
                }
            }

            this.plugin.getRedisManager().setEx("minigame:types", types.toString(), 30);
        }
    }

    public int getPlayerCount(String serverName) {
        Integer cached = this.playerCounts.get(serverName);
        if (cached != null) {
            return cached;
        } else {
            return this.plugin.getProxy().getServer(serverName).orElse(null) != null ? this.plugin.getProxy().getServer(serverName).orElse(null).getPlayersConnected().size() : 0;
        }
    }

    public boolean isSpectateLocked(String serverName) {
        return this.spectateLocked.contains(serverName);
    }

    public int getSpectatorCount(String serverName) {
        Integer cached = this.spectatorCounts.get(serverName);
        return cached == null ? 0 : cached;
    }

    public int getPlayingCount(String serverName) {
        int total = this.getPlayerCount(serverName);
        int spectators = this.getSpectatorCount(serverName);
        return Math.max(0, total - spectators);
    }

    public GameState getGameState(String serverName) {
        GameState cached = this.gameStates.get(serverName);
        return cached != null ? cached : GameState.from(this.plugin.getRedisManager().get("server:" + serverName + ":state"));
    }

    public boolean hasLiveState(String serverName) {
        return this.liveStates.contains(serverName);
    }

    public String getTemplateVersion(String serverName) {
        return this.templateVersions.get(serverName);
    }

    public void requestRedeploy(String serverName) {
        this.plugin.getRedisManager().setEx("server:" + serverName + ":redeploy", String.valueOf(System.currentTimeMillis()), 3600);
    }

    public void setPlayerCount(String serverName, int count) {
        this.playerCounts.put(serverName, count);
        this.plugin.getRedisManager().setEx("server:" + serverName + ":players", String.valueOf(count), 300);
    }

    public void setGameState(String serverName, GameState state) {
        this.gameStates.put(serverName, state);
    }

    public void shutdown() {
        if (this.refreshTask != null) {
            this.refreshTask.cancel();
        }
    }
}
