package com.greg.rpg.integrated.velocity.friends;

import com.velocitypowered.api.proxy.Player;
import com.greg.rpg.integrated.velocity.IntegratedRpgSystem;
import com.greg.rpg.integrated.lib.gson.JsonObject;
import com.greg.rpg.integrated.lib.gson.JsonParser;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

public class PresenceManager {
    public static final String CHANNEL = "irpg:friends";
    private final IntegratedRpgSystem plugin;
    private final SkinCache skinCache;

    public PresenceManager(IntegratedRpgSystem plugin) {
        this.plugin = plugin;
        this.skinCache = new SkinCache(plugin);
    }

    public void handleJoin(Player p) {
        this.skinCache.capture(p);
        UUID id = p.getUniqueId();
        String name = p.getUsername();
        this.plugin.getRedisManager().asyncRun(j -> {
            j.set("nameuuid:" + name.toLowerCase(Locale.ROOT), id.toString());
            j.set("uuidname:" + id, name);
            JsonObject o = new JsonObject();
            o.addProperty("o", true);
            o.addProperty("s", "");
            o.addProperty("t", readLastSeen(j.get("presence:" + id)));
            j.set("presence:" + id, o.toString());
            if ("ONLINE".equals(statusOf(j.get("friendprefs:" + id)))) {
                Set<String> friends = j.smembers("friends:" + id);
                if (friends != null) {
                    for (String friend : friends) {
                        j.publish("irpg:friends", "ONLINE|" + friend + "|" + name);
                    }
                }
            }
        });
    }

    public void handleServerChange(UUID id, String server) {
        this.plugin.getRedisManager().asyncRun(j -> {
            String raw = j.get("presence:" + id);
            JsonObject o = new JsonObject();
            o.addProperty("o", true);
            o.addProperty("s", server == null ? "" : server);
            o.addProperty("t", readLastSeen(raw));
            j.set("presence:" + id, o.toString());
        });
    }

    public void handleQuit(UUID id) {
        long now = System.currentTimeMillis();
        this.plugin.getRedisManager().asyncRun(j -> {
            String prefs = j.get("friendprefs:" + id);
            boolean invisible = "INVISIBLE".equals(statusOf(prefs));
            long lastSeen = invisible ? readLastSeen(j.get("presence:" + id)) : now;
            JsonObject o = new JsonObject();
            o.addProperty("o", false);
            o.addProperty("s", "");
            o.addProperty("t", lastSeen);
            j.set("presence:" + id, o.toString());
        });
    }

    private static long readLastSeen(String raw) {
        if (raw == null) {
            return 0L;
        } else {
            try {
                JsonObject o = JsonParser.parseString(raw).getAsJsonObject();
                return o.has("t") ? o.get("t").getAsLong() : 0L;
            } catch (Exception e) {
                return 0L;
            }
        }
    }

    private static String statusOf(String prefsRaw) {
        if (prefsRaw == null) {
            return "ONLINE";
        } else {
            try {
                JsonObject o = JsonParser.parseString(prefsRaw).getAsJsonObject();
                return o.has("v") ? o.get("v").getAsString() : "ONLINE";
            } catch (Exception e) {
                return "ONLINE";
            }
        }
    }
}
