package com.greg.rpg.integrated.velocity.party;

import com.greg.rpg.integrated.velocity.IntegratedRpgSystem;
import com.greg.rpg.integrated.lib.gson.JsonArray;
import com.greg.rpg.integrated.lib.gson.JsonObject;
import com.greg.rpg.integrated.lib.gson.JsonParser;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public class PartyLookup {
    private final IntegratedRpgSystem plugin;

    public PartyLookup(IntegratedRpgSystem plugin) {
        this.plugin = plugin;
    }

    public String partyIdOf(UUID player) {
        return this.plugin.getRedisManager().get("partyof:" + player);
    }

    public PartyLookup.Party partyOf(UUID player) {
        String id = this.partyIdOf(player);
        return id != null && !id.isEmpty() ? this.byId(id) : null;
    }

    public PartyLookup.Party byId(String id) {
        String raw = this.plugin.getRedisManager().get("party:" + id);
        if (raw == null) {
            return null;
        } else {
            try {
                JsonObject o = JsonParser.parseString(raw).getAsJsonObject();
                PartyLookup.Party p = new PartyLookup.Party();
                p.id = id;
                p.leader = UUID.fromString(o.get("l").getAsString());
                JsonArray members = o.getAsJsonArray("m");

                for (int i = 0; i < members.size(); i++) {
                    try {
                        p.members.add(UUID.fromString(members.get(i).getAsString()));
                    } catch (IllegalArgumentException e) {
                    }
                }

                if (!p.members.contains(p.leader)) {
                    p.members.add(p.leader);
                }

                return p;
            } catch (Exception e) {
                return null;
            }
        }
    }

    public static class Party {
        public String id;
        public UUID leader;
        public final List<UUID> members = new ArrayList<>();

        public boolean isLeader(UUID id) {
            return this.leader != null && this.leader.equals(id);
        }

        public int size() {
            return this.members.size();
        }
    }
}
