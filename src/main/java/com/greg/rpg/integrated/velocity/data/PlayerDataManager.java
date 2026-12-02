package com.greg.rpg.integrated.velocity.data;

import com.greg.rpg.integrated.velocity.IntegratedRpgSystem;
import java.util.UUID;

public class PlayerDataManager {
    private static final int LAST_SERVER_TTL = 2592000;
    private static final int TRANSFER_TTL = 300;
    private static final int LAST_QUEUE_TTL = 3600;
    private static final int LAST_DISCONNECT_TTL = 3600;
    private static final int MARKER_TTL = 30;
    private static final int WARP_LOC_TTL = 60;
    private static final int SPECTATE_TTL = 60;
    private final IntegratedRpgSystem plugin;

    public PlayerDataManager(IntegratedRpgSystem plugin) {
        this.plugin = plugin;
    }

    private String key(UUID id, String suffix) {
        return "player:" + id + ":" + suffix;
    }

    private String clusterKey(String cluster, UUID id, String suffix) {
        return "cluster:" + cluster + ":player:" + id + ":" + suffix;
    }

    public void setLastServer(UUID id, String server) {
        this.plugin.getRedisManager().setEx(this.key(id, "lastServer"), server, 2592000);
    }

    public String getLastServer(UUID id) {
        return this.plugin.getRedisManager().get(this.key(id, "lastServer"));
    }

    public void setClusterLastServer(String cluster, UUID id, String server) {
        this.plugin.getRedisManager().setEx(this.clusterKey(cluster, id, "lastServer"), server, 2592000);
    }

    public String getClusterLastServer(String cluster, UUID id) {
        return this.plugin.getRedisManager().get(this.clusterKey(cluster, id, "lastServer"));
    }

    public void setTransferMarker(String cluster, UUID id) {
        this.plugin.getRedisManager().setEx(this.clusterKey(cluster, id, "xfer"), String.valueOf(System.currentTimeMillis()), 30);
    }

    public void setWarpLocation(String cluster, UUID id, String locString) {
        this.plugin.getRedisManager().setEx(this.clusterKey(cluster, id, "warpLoc"), locString, 60);
    }

    public void setSpectateFlag(UUID id, String server) {
        this.plugin.getRedisManager().setEx("spectate:" + id, server, 60);
    }

    public void setTransferTarget(UUID id, String server) {
        this.plugin.getRedisManager().setEx(this.key(id, "transferTarget"), server, 300);
    }

    public String getTransferTarget(UUID id) {
        return this.plugin.getRedisManager().get(this.key(id, "transferTarget"));
    }

    public void clearTransferTarget(UUID id) {
        this.plugin.getRedisManager().del(this.key(id, "transferTarget"));
    }

    public void setLastQueue(UUID id, String queueName) {
        this.plugin.getRedisManager().setEx(this.key(id, "lastQueue"), queueName, 3600);
    }

    public String getLastQueue(UUID id) {
        return this.plugin.getRedisManager().get(this.key(id, "lastQueue"));
    }

    public void clearLastQueue(UUID id) {
        this.plugin.getRedisManager().del(this.key(id, "lastQueue"));
    }

    public void setLastDisconnect(UUID id, long timestamp) {
        this.plugin.getRedisManager().setEx(this.key(id, "lastDisconnect"), String.valueOf(timestamp), 3600);
    }

    public long getLastDisconnect(UUID id) {
        String v = this.plugin.getRedisManager().get(this.key(id, "lastDisconnect"));
        if (v == null) {
            return 0L;
        } else {
            try {
                return Long.parseLong(v);
            } catch (NumberFormatException e) {
                return 0L;
            }
        }
    }
}
