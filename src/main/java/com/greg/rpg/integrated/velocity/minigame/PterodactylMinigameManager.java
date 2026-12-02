package com.greg.rpg.integrated.velocity.minigame;

import com.velocitypowered.api.scheduler.ScheduledTask;
import com.greg.rpg.integrated.velocity.IntegratedRpgSystem;
import com.greg.rpg.integrated.velocity.config.ConfigManager;
import com.greg.rpg.integrated.velocity.queue.ServerQueue;
import com.greg.rpg.integrated.common.GameState;
import com.greg.rpg.integrated.lib.gson.JsonArray;
import com.greg.rpg.integrated.lib.gson.JsonElement;
import com.greg.rpg.integrated.lib.gson.JsonObject;
import com.greg.rpg.integrated.lib.gson.JsonParser;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetSocketAddress;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import java.util.concurrent.TimeUnit;

public class PterodactylMinigameManager {
    private static final long EMPTY_TTL_MILLIS = 1800000L;
    private static final long SCALE_INTERVAL_SECONDS = 15L;
    private final IntegratedRpgSystem plugin;
    private final MinigameTypeManager types = new MinigameTypeManager();
    private final Map<String, Long> lastLaunchMillis = new HashMap<>();
    private ScheduledTask scaleTask;
    private volatile String lastLaunchError = null;

    public PterodactylMinigameManager(IntegratedRpgSystem plugin) {
        this.plugin = plugin;
    }

    public String getLastLaunchError() {
        return this.lastLaunchError;
    }

    public void start() {
        for (ConfigManager.MinigameConfig mg : this.plugin.getConfigManager().getMinigames().values()) {
            if (mg.enabled) {
                for (String existing : this.plugin.serverNames()) {
                    if (existing.startsWith(mg.baseServerName + "_") && !mg.staticServers.contains(existing)) {
                        String tail = existing.substring(mg.baseServerName.length() + 1);

                        try {
                            int n = Integer.parseInt(tail);
                            String pteroId = this.plugin.getRedisManager().get("pterodactyl:server:" + existing);
                            if (pteroId != null && !pteroId.isEmpty()) {
                                this.types.addInstance(mg.name, existing, pteroId, n);
                            } else {
                                this.plugin
                                    .getLogger()
                                    .info(
                                        "Ignoring '"
                                            + existing
                                            + "': name matches "
                                            + mg.name
                                            + " but this plugin did not create it. It will never be scaled or terminated."
                                    );
                            }
                        } catch (NumberFormatException e) {
                        }
                    }
                }
            }
        }

        this.scaleTask = this.plugin.schedule(this::scaleAll, 15L, 15L, TimeUnit.SECONDS);
    }

    public void shutdown() {
        if (this.scaleTask != null) {
            this.scaleTask.cancel();
        }
    }

    public MinigameTypeManager getTypes() {
        return this.types;
    }

    private void scaleAll() {
        for (ConfigManager.MinigameConfig mg : this.plugin.getConfigManager().getMinigames().values()) {
            if (mg.enabled && mg.autoscale) {
                try {
                    this.scaleType(mg);
                } catch (Throwable t) {
                    this.plugin.getLogger().warn("Scale failed for " + mg.name + ": " + t.getMessage());
                }
            }
        }
    }

    private void scaleType(ConfigManager.MinigameConfig mg) {
        Map<Integer, MinigameTypeManager.Instance> active = this.types.instancesOf(mg.name);
        long now = System.currentTimeMillis();
        long cooldownMillis = Math.max(0, mg.launchCooldownSeconds) * 1000L;
        Long last = this.lastLaunchMillis.get(mg.name);
        boolean cooledDown = last == null || now - last >= cooldownMillis;
        int staticCount = mg.staticServers.size();
        int totalInstances = staticCount + active.size();
        if (totalInstances < mg.minInstances) {
            if (cooledDown && active.size() < mg.maxInstances) {
                this.launch(mg);
            }
        } else {
            ServerQueue demandQueue = this.plugin.getQueueManager().getQueue(mg.name);
            int need = demandQueue == null ? 1 : demandQueue.maxWaitingPartySize();
            boolean anyJoinable = false;
            boolean allJoinableNearFull = true;

            for (String staticServer : mg.staticServers) {
                if (this.plugin.getServerDataManager().hasLiveState(staticServer)) {
                    GameState st = this.plugin.getServerDataManager().getGameState(staticServer);
                    int count = this.plugin.getServerDataManager().getPlayingCount(staticServer);
                    if (st.isJoinable() && count + need <= mg.maxPlayers) {
                        anyJoinable = true;
                        int pct = mg.maxPlayers <= 0 ? 0 : count * 100 / mg.maxPlayers;
                        if (pct < mg.startThreshold) {
                            allJoinableNearFull = false;
                        }
                    }
                }
            }

            for (MinigameTypeManager.Instance i : active.values()) {
                int count = this.plugin.getServerDataManager().getPlayingCount(i.serverName);
                if (count > 0) {
                    i.lastNonEmptyMillis = now;
                }

                if (this.plugin.getServerDataManager().hasLiveState(i.serverName)) {
                    GameState st = this.plugin.getServerDataManager().getGameState(i.serverName);
                    if (st.isJoinable() && count + need <= mg.maxPlayers) {
                        anyJoinable = true;
                        int pct = mg.maxPlayers <= 0 ? 0 : count * 100 / mg.maxPlayers;
                        if (pct < mg.startThreshold) {
                            allJoinableNearFull = false;
                        }
                    }
                }
            }

            boolean demand = demandQueue != null && demandQueue.size() > 0;
            boolean needScale;
            if ("threshold".equals(mg.scaleMode)) {
                needScale = !anyJoinable && demand || anyJoinable && allJoinableNearFull;
            } else {
                needScale = !anyJoinable && demand;
            }

            if (needScale && cooledDown && active.size() < mg.maxInstances) {
                this.launch(mg);
            }

            if (mg.terminateIdle) {
                List<MinigameTypeManager.Instance> idle = new ArrayList<>();

                for (MinigameTypeManager.Instance i : active.values()) {
                    int countx = this.plugin.getServerDataManager().getPlayingCount(i.serverName);
                    GameState st = this.plugin.getServerDataManager().getGameState(i.serverName);
                    if (countx == 0 && !st.isSpectatable() && !st.isMaintenance() && now - i.lastNonEmptyMillis > 1800000L) {
                        idle.add(i);
                    }
                }

                for (MinigameTypeManager.Instance ix : idle) {
                    if (staticCount + active.size() <= mg.minInstances) {
                        break;
                    }

                    this.terminate(mg, ix);
                }
            }
        }
    }

    public boolean launch(ConfigManager.MinigameConfig mg) {
        int n = this.types.nextFreeNumber(mg.name, mg.minInstances, mg.maxInstances);
        if (n < 0) {
            this.lastLaunchError = "max instances reached (" + mg.maxInstances + ")";
            return false;
        } else {
            String serverName = mg.baseServerName + "_" + n;
            int port = mg.basePort + (n - 1);
            this.lastLaunchMillis.put(mg.name, System.currentTimeMillis());
            this.plugin.getLogger().info("Launching minigame instance: " + serverName + " on port " + port);

            try {
                JsonObject created = this.createPterodactylServer(mg, serverName, n);
                if (created == null) {
                    return false;
                } else {
                    JsonObject attrs = created.has("attributes") ? created.getAsJsonObject("attributes") : created;
                    if (!attrs.has("id")) {
                        this.lastLaunchError = "create response had no server id";
                        this.plugin.getLogger().warn("Pterodactyl create response missing 'id'.");
                        return false;
                    } else {
                        String pteroId = attrs.get("id").getAsString();
                        this.plugin.registerServer(serverName, new InetSocketAddress(mg.host, port));
                        this.plugin.getRedisManager().set("pterodactyl:server:" + serverName, pteroId);
                        this.types.addInstance(mg.name, serverName, pteroId, n);
                        this.lastLaunchError = null;
                        return true;
                    }
                }
            } catch (IOException e) {
                this.lastLaunchError = "IO error: " + e.getMessage();
                this.plugin.getLogger().warn("Pterodactyl launch failed: " + e.getMessage());
                return false;
            }
        }
    }

    public void terminate(ConfigManager.MinigameConfig mg, MinigameTypeManager.Instance i) {
        if (mg.staticServers.contains(i.serverName)) {
            this.plugin.getLogger().warn("Refusing to terminate '" + i.serverName + "': it is listed in static_servers.");
        } else {
            String recorded = this.plugin.getRedisManager().get("pterodactyl:server:" + i.serverName);
            if (i.pterodactylId != null && !i.pterodactylId.isEmpty() && recorded != null && recorded.equals(i.pterodactylId)) {
                this.plugin.getLogger().info("Terminating minigame instance '" + i.serverName + "' (panel id " + i.pterodactylId + ") created by this plugin.");

                try {
                    this.deletePterodactylServer(i.pterodactylId);
                } catch (IOException e) {
                    this.plugin.getLogger().warn("Pterodactyl delete failed: " + e.getMessage());
                }

                this.plugin.unregisterServer(i.serverName);
                this.plugin.getRedisManager().del("pterodactyl:server:" + i.serverName);
                this.types.removeInstance(mg.name, i.instanceNumber);
            } else {
                this.plugin
                    .getLogger()
                    .warn("Refusing to terminate '" + i.serverName + "': no matching creation record, so this plugin did not create it. Untracking it instead.");
                this.types.removeInstance(mg.name, i.instanceNumber);
            }
        }
    }

    private JsonObject createPterodactylServer(ConfigManager.MinigameConfig mg, String serverName, int instanceNumber) throws IOException {
        ConfigManager cfg = this.plugin.getConfigManager();
        JsonObject body = new JsonObject();
        body.addProperty("name", serverName);
        body.addProperty("user", Integer.parseInt(cfg.getPterodactylUserId()));
        body.addProperty("egg", Integer.parseInt(mg.eggId));
        body.addProperty("docker_image", mg.dockerImage);
        body.addProperty("startup", mg.startupCommand);
        JsonObject env = new JsonObject();

        for (Entry<String, String> e : mg.environment.entrySet()) {
            env.addProperty(e.getKey(), e.getValue());
        }

        env.addProperty("SERVER_NAME", capitalize(mg.name) + " #" + instanceNumber);
        env.addProperty("SERVER_ID", serverName);
        env.addProperty("INSTANCE_NUMBER", String.valueOf(instanceNumber));
        if (mg.templateRepo != null && !mg.templateRepo.isEmpty()) {
            env.addProperty("TEMPLATE_REPO", mg.templateRepo);
            env.addProperty("TEMPLATE_BRANCH", mg.templateBranch);
            if (mg.templateToken != null && !mg.templateToken.isEmpty()) {
                env.addProperty("TEMPLATE_TOKEN", mg.templateToken);
            }

            if (mg.templateMap != null && !mg.templateMap.isEmpty()) {
                env.addProperty("TEMPLATE_MAP", mg.templateMap);
            }
        }

        body.add("environment", env);
        JsonObject limits = new JsonObject();
        limits.addProperty("memory", mg.memoryMb);
        limits.addProperty("swap", mg.swapMb);
        limits.addProperty("disk", mg.diskMb);
        limits.addProperty("io", 500);
        limits.addProperty("cpu", mg.cpuPct);
        body.add("limits", limits);
        JsonObject feature = new JsonObject();
        feature.addProperty("databases", 0);
        feature.addProperty("backups", 0);
        feature.addProperty("allocations", 0);
        body.add("feature_limits", feature);
        JsonObject deploy = new JsonObject();
        JsonArray locations = new JsonArray();
        locations.add(Integer.parseInt(mg.locationId));
        deploy.add("locations", locations);
        deploy.addProperty("dedicated_ip", false);
        JsonArray ports = new JsonArray();
        ports.add(mg.portRange);
        deploy.add("port_range", ports);
        body.add("deploy", deploy);
        body.addProperty("start_on_completion", mg.startOnCompletion);
        return this.apiRequest("POST", "/api/application/servers", body);
    }

    private void deletePterodactylServer(String identifier) throws IOException {
        this.apiRequest("DELETE", "/api/application/servers/" + identifier, null);
    }

    @SuppressWarnings("deprecation")
    private JsonObject apiRequest(String method, String path, JsonObject body) throws IOException {
        ConfigManager cfg = this.plugin.getConfigManager();
        URL url = new URL(cfg.getPterodactylApiUrl() + path);
        HttpURLConnection conn = (HttpURLConnection)url.openConnection();
        conn.setRequestMethod(method);
        conn.setRequestProperty("Authorization", "Bearer " + cfg.getPterodactylApiKey());
        conn.setRequestProperty("Content-Type", "application/json");
        conn.setRequestProperty("Accept", "application/json");
        conn.setConnectTimeout(5000);
        conn.setReadTimeout(10000);
        if (body != null) {
            conn.setDoOutput(true);
            try (OutputStream os = conn.getOutputStream()) {
                os.write(body.toString().getBytes(StandardCharsets.UTF_8));
            }
        }

        int code = conn.getResponseCode();
        if (code >= 400) {
            String err;
            try (InputStream es = conn.getErrorStream()) {
                err = es == null ? "(no body)" : readAll(es);
            }

            this.plugin.getLogger().warn("Pterodactyl " + method + " " + path + " -> " + code + ": " + err);
            String detail = extractErrorDetail(err);
            this.lastLaunchError = "HTTP " + code + (detail == null ? "" : ": " + detail);
            return null;
        } else {
            try (InputStream is = conn.getInputStream()) {
                String resp = readAll(is);
                if (resp.isEmpty()) {
                    return new JsonObject();
                }

                JsonElement el = JsonParser.parseString(resp);
                return el.isJsonObject() ? el.getAsJsonObject() : new JsonObject();
            }
        }
    }

    private static String extractErrorDetail(String body) {
        try {
            JsonElement el = JsonParser.parseString(body);
            if (!el.isJsonObject()) {
                return null;
            } else {
                JsonObject o = el.getAsJsonObject();
                if (o.has("errors") && o.get("errors").isJsonArray()) {
                    JsonArray arr = o.getAsJsonArray("errors");
                    if (arr.size() == 0) {
                        return null;
                    } else {
                        JsonObject first = arr.get(0).getAsJsonObject();
                        return first.has("detail") ? first.get("detail").getAsString() : null;
                    }
                } else {
                    return null;
                }
            }
        } catch (Exception e) {
            return null;
        }
    }

    private static String readAll(InputStream is) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        byte[] buf = new byte[1024];

        int read;
        while ((read = is.read(buf)) != -1) {
            baos.write(buf, 0, read);
        }

        return baos.toString("UTF-8");
    }

    private static String capitalize(String s) {
        return s != null && !s.isEmpty() ? Character.toUpperCase(s.charAt(0)) + s.substring(1) : s;
    }
}
