package com.greg.rpg.integrated.velocity.party;

import com.velocitypowered.api.scheduler.ScheduledTask;
import com.greg.rpg.integrated.velocity.IntegratedRpgSystem;
import com.greg.rpg.integrated.lib.gson.JsonArray;
import com.greg.rpg.integrated.lib.gson.JsonElement;
import com.greg.rpg.integrated.lib.gson.JsonObject;
import com.greg.rpg.integrated.lib.gson.JsonParser;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.Map.Entry;
import java.util.concurrent.TimeUnit;

public class PartyLifecycle {
    private static final String CHANNEL = "irpg:friends";
    private static final long SWEEP_SECONDS = 30L;
    private final IntegratedRpgSystem plugin;
    private ScheduledTask task;

    public PartyLifecycle(IntegratedRpgSystem plugin) {
        this.plugin = plugin;
    }

    public void start() {
        this.task = this.plugin.schedule(this::sweep, 30L, 30L, TimeUnit.SECONDS);
    }

    public void shutdown() {
        if (this.task != null) {
            this.task.cancel();
        }
    }

    private long graceMillis() {
        return this.plugin.getConfigManager().getPartyLeaderGraceSeconds() * 1000L;
    }

    private void sweep() {
        Set<String> ids = this.plugin.getRedisManager().sync(j -> j.smembers("parties:active"));
        if (ids != null && !ids.isEmpty()) {
            for (String id : ids) {
                try {
                    this.sweepParty(id);
                } catch (Throwable t) {
                    this.plugin.getLogger().warn("Party sweep failed for " + id + ": " + t.getMessage());
                }
            }
        }
    }

    private void sweepParty(String id) {
        String raw = this.plugin.getRedisManager().get("party:" + id);
        if (raw == null) {
            this.plugin.getRedisManager().asyncRun(j -> j.srem("parties:active", new String[]{id}));
        } else {
            JsonObject o;
            try {
                o = JsonParser.parseString(raw).getAsJsonObject();
            } catch (Exception e) {
                this.plugin.getRedisManager().asyncRun(j -> {
                    j.del("party:" + id);
                    j.srem("parties:active", new String[]{id});
                });
                return;
            }

            UUID leader;
            try {
                leader = UUID.fromString(o.get("l").getAsString());
            } catch (Exception e) {
                return;
            }

            List<UUID> members = new ArrayList<>();
            JsonArray memberArray = o.getAsJsonArray("m");

            for (int i = 0; i < memberArray.size(); i++) {
                try {
                    members.add(UUID.fromString(memberArray.get(i).getAsString()));
                } catch (IllegalArgumentException ignored) {
                }
            }

            Map<UUID, String> names = new LinkedHashMap<>();
            if (o.has("n")) {
                for (Entry<String, JsonElement> e : o.getAsJsonObject("n").entrySet()) {
                    try {
                        names.put(UUID.fromString(e.getKey()), e.getValue().getAsString());
                    } catch (IllegalArgumentException ignored) {
                    }
                }
            }

            long now = System.currentTimeMillis();
            long grace = this.graceMillis();
            long leaderOffline = o.has("lo") ? o.get("lo").getAsLong() : 0L;
            long allOffline = o.has("ao") ? o.get("ao").getAsLong() : 0L;
            List<UUID> online = new ArrayList<>();

            for (UUID m : members) {
                if (this.plugin.getProxy().getPlayer(m).orElse(null) != null) {
                    online.add(m);
                }
            }

            if (online.isEmpty()) {
                if (allOffline == 0L) {
                    o.addProperty("ao", now);
                    this.save(id, o);
                } else {
                    if (now - allOffline > grace) {
                        this.disband(id, members, nameOf(names, leader));
                    }
                }
            } else {
                if (allOffline != 0L) {
                    o.addProperty("ao", 0L);
                }

                boolean leaderOnline = this.plugin.getProxy().getPlayer(leader).orElse(null) != null;
                if (leaderOnline) {
                    if (leaderOffline != 0L) {
                        o.addProperty("lo", 0L);
                        this.save(id, o);
                    } else if (allOffline != 0L) {
                        this.save(id, o);
                    }
                } else if (leaderOffline == 0L) {
                    o.addProperty("lo", now);
                    this.save(id, o);
                } else if (now - leaderOffline <= grace) {
                    if (allOffline != 0L) {
                        this.save(id, o);
                    }
                } else {
                    members.remove(leader);
                    names.remove(leader);
                    this.plugin.getRedisManager().asyncRun(j -> j.del("partyof:" + leader));
                    if (members.size() <= 1) {
                        this.disband(id, members, nameOf(names, leader));
                    } else {
                        UUID newLeader = online.get(0).equals(leader) ? (online.size() > 1 ? online.get(1) : members.get(0)) : online.get(0);
                        if (!members.contains(newLeader)) {
                            newLeader = members.get(0);
                        }

                        JsonObject updated = new JsonObject();
                        updated.addProperty("l", newLeader.toString());
                        JsonArray newMembers = new JsonArray();

                        for (UUID mx : members) {
                            newMembers.add(mx.toString());
                        }

                        updated.add("m", newMembers);
                        JsonObject newNames = new JsonObject();

                        for (Entry<UUID, String> e : names.entrySet()) {
                            newNames.addProperty(e.getKey().toString(), e.getValue());
                        }

                        updated.add("n", newNames);
                        updated.addProperty("lo", 0L);
                        updated.addProperty("ao", 0L);
                        this.save(id, updated);
                        String newLeaderName = nameOf(names, newLeader);
                        List<UUID> notify = new ArrayList<>(members);
                        this.plugin.getRedisManager().asyncRun(j -> {
                            for (UUID mx : notify) {
                                j.publish("irpg:friends", "PARTYLEADER|" + mx + "|" + newLeaderName);
                            }
                        });
                        this.plugin.getLogger().info("Party " + id + " leader timed out; promoted " + newLeaderName + ".");
                    }
                }
            }
        }
    }

    private void disband(String id, List<UUID> members, String leaderName) {
        List<UUID> notify = new ArrayList<>(members);
        this.plugin.getRedisManager().asyncRun(j -> {
            for (UUID m : notify) {
                j.del("partyof:" + m);
                j.publish("irpg:friends", "PARTYDISBAND|" + m + "|" + leaderName);
            }

            j.del("party:" + id);
            j.srem("parties:active", new String[]{id});
        });
    }

    private void save(String id, JsonObject o) {
        String payload = o.toString();
        this.plugin.getRedisManager().asyncRun(j -> j.set("party:" + id, payload));
    }

    private static String nameOf(Map<UUID, String> names, UUID id) {
        String n = names.get(id);
        return n == null ? id.toString().substring(0, 8) : n;
    }
}
