package com.greg.rpg.integrated.velocity.queue;

import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.server.RegisteredServer;
import com.greg.rpg.integrated.velocity.util.Text;
import com.greg.rpg.integrated.velocity.util.ProxyUtil;
import com.greg.rpg.integrated.velocity.IntegratedRpgSystem;
import com.greg.rpg.integrated.velocity.config.ConfigManager;
import com.greg.rpg.integrated.velocity.minigame.MinigameTypeManager;
import com.greg.rpg.integrated.velocity.party.PartyLookup;
import com.greg.rpg.integrated.common.GameState;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentSkipListSet;

public class ServerQueue {
    private final IntegratedRpgSystem plugin;
    private final String name;
    private final QueueType type;
    private final List<String> staticTargets;
    private final int bufferSize;
    private final int playerSendInterval;
    private final String permission;
    private final ConcurrentSkipListSet<QueuePlayer> queue = new ConcurrentSkipListSet<>();
    private final ConcurrentHashMap<UUID, QueuePlayer> byId = new ConcurrentHashMap<>();
    private long lastSendMillis = 0L;

    public ServerQueue(IntegratedRpgSystem plugin, String name, QueueType type, List<String> targets, int bufferSize, int playerSendInterval, String permission) {
        this.plugin = plugin;
        this.name = name;
        this.type = type;
        this.staticTargets = new ArrayList<>(targets);
        this.bufferSize = bufferSize;
        this.playerSendInterval = Math.max(1, playerSendInterval);
        this.permission = permission == null ? "" : permission;
    }

    public String getName() {
        return this.name;
    }

    public QueueType getType() {
        return this.type;
    }

    public int size() {
        return this.queue.size();
    }

    public boolean contains(UUID id) {
        return this.byId.containsKey(id);
    }

    public String getPermission() {
        return this.permission;
    }

    public List<String> getTargetServers() {
        return this.type == QueueType.MINIGAME ? this.resolveMinigameServers() : Collections.unmodifiableList(this.staticTargets);
    }

    private List<String> resolveMinigameServers() {
        List<String> out = new ArrayList<>();
        ConfigManager.MinigameConfig mg = this.plugin.getConfigManager().getMinigames().get(this.name);
        if (mg != null) {
            for (String s : mg.staticServers) {
                if (!out.contains(s)) {
                    out.add(s);
                }
            }
        }

        if (this.plugin.getMinigameManager() != null) {
            for (MinigameTypeManager.Instance i : this.plugin.getMinigameManager().getTypes().instancesOf(this.name).values()) {
                if (!out.contains(i.serverName)) {
                    out.add(i.serverName);
                }
            }
        }

        return out;
    }

    public String permissionFor(String server) {
        ConfigManager.ServerConfig sc = this.plugin.getConfigManager().getServers().get(server);
        return sc != null && sc.permission != null ? sc.permission : "";
    }

    public boolean isServerEligible(String server, Player player) {
        String perm = this.permissionFor(server);
        return perm.isEmpty() || player.hasPermission(perm);
    }

    public boolean canJoin(Player player) {
        if (!this.permission.isEmpty() && !player.hasPermission(this.permission)) {
            return false;
        } else if (this.type == QueueType.MINIGAME) {
            return true;
        } else {
            for (String s : this.getTargetServers()) {
                if (this.isServerEligible(s, player)) {
                    return true;
                }
            }

            return false;
        }
    }

    public int getPosition(UUID id) {
        if (!this.byId.containsKey(id)) {
            return -1;
        } else {
            int pos = 1;

            for (QueuePlayer qp : this.queue) {
                if (qp.getUuid().equals(id)) {
                    return pos;
                }

                pos++;
            }

            return -1;
        }
    }

    public boolean add(QueuePlayer qp) {
        if (this.byId.putIfAbsent(qp.getUuid(), qp) != null) {
            return false;
        } else {
            this.queue.add(qp);
            return true;
        }
    }

    public boolean remove(UUID id) {
        QueuePlayer qp = this.byId.remove(id);
        if (qp == null) {
            return false;
        } else {
            this.queue.remove(qp);
            return true;
        }
    }

    public void clear() {
        this.queue.clear();
        this.byId.clear();
    }

    public boolean markDisconnected(UUID id) {
        QueuePlayer qp = this.byId.get(id);
        if (qp == null) {
            return false;
        } else {
            qp.markDisconnected();
            return true;
        }
    }

    public List<QueuePlayer> snapshot() {
        return new ArrayList<>(this.queue);
    }

    public int maxWaitingPartySize() {
        int max = 1;

        for (QueuePlayer qp : this.queue) {
            if (!qp.isDisconnected() && qp.getPartySize() > max) {
                max = qp.getPartySize();
            }
        }

        return max;
    }

    public void evictExpiredDisconnects(long graceMillis) {
        long now = System.currentTimeMillis();
        Iterator<QueuePlayer> it = this.queue.iterator();

        while (it.hasNext()) {
            QueuePlayer qp = it.next();
            if (qp.isDisconnected() && now - qp.getDisconnectTime() > graceMillis) {
                it.remove();
                this.byId.remove(qp.getUuid());
            }
        }
    }

    public boolean tick() {
        long now = System.currentTimeMillis();
        if (now - this.lastSendMillis < this.playerSendInterval * 1000L) {
            return false;
        } else {
            for (QueuePlayer head : this.queue) {
                if (!head.isDisconnected()) {
                    Player player = this.plugin.getProxy().getPlayer(head.getUuid()).orElse(null);
                    if (player == null) {
                        head.markDisconnected();
                    } else {
                        String target = this.resolveTarget(head, player);
                        if (target != null) {
                            RegisteredServer info = this.plugin.getProxy().getServer(target).orElse(null);
                            if (info != null) {
                                this.queue.remove(head);
                                this.byId.remove(head.getUuid());
                                this.dispatch(player, head, target, info);
                                this.lastSendMillis = now;
                                return true;
                            }
                        }
                    }
                }
            }

            return false;
        }
    }

    public String resolveTarget(QueuePlayer entry, Player player) {
        switch (this.type) {
            case CLUSTER:
                return this.resolveClusterTarget(entry, player);
            case MINIGAME:
                return this.resolveMinigameTarget(entry, player);
            case REGULAR:
            default:
                return this.resolveRegularTarget(entry, player);
        }
    }

    public String resolveFor(Player player) {
        return player == null ? null : this.resolveTarget(new QueuePlayer(player.getUniqueId(), player.getUsername(), 0), player);
    }

    private String resolveRegularTarget(QueuePlayer entry, Player player) {
        String requested = entry == null ? null : entry.getRequestedServer();
        if (requested == null
            || !this.staticTargets.contains(requested)
            || this.plugin.getProxy().getServer(requested).orElse(null) == null
            || player != null && !this.isServerEligible(requested, player)) {
            String best = null;
            int bestLoad = Integer.MAX_VALUE;

            for (String s : this.staticTargets) {
                if ((player == null || this.isServerEligible(s, player)) && this.plugin.getProxy().getServer(s).orElse(null) != null) {
                    int count = this.plugin.getServerDataManager().getPlayerCount(s);
                    int max = this.capacityOf(s);
                    if (count < max - this.bufferSize && count < bestLoad) {
                        bestLoad = count;
                        best = s;
                    }
                }
            }

            return best;
        } else {
            int count = this.plugin.getServerDataManager().getPlayerCount(requested);
            int need = entry.getPartySize();
            return count + need <= this.capacityOf(requested) - this.bufferSize ? requested : null;
        }
    }

    private String resolveClusterTarget(QueuePlayer entry, Player player) {
        ConfigManager.ClusterConfig cluster = this.plugin.getConfigManager().getClusters().get(this.name);
        if (cluster == null) {
            return null;
        } else {
            String target = entry.getRequestedServer();
            if (target == null) {
                String last = this.plugin.getPlayerDataManager().getClusterLastServer(cluster.name, entry.getUuid());
                if (last != null && cluster.servers.contains(last)) {
                    target = last;
                }
            }

            if (target == null || !cluster.servers.contains(target)) {
                target = cluster.defaultServer;
            }

            if (target != null && !target.isEmpty()) {
                if (player != null && !this.isServerEligible(target, player)) {
                    target = cluster.defaultServer;
                    if (player != null && !this.isServerEligible(target, player)) {
                        return null;
                    }
                }

                if (this.plugin.getProxy().getServer(target).orElse(null) == null) {
                    return null;
                } else {
                    int count = this.plugin.getServerDataManager().getPlayerCount(target);
                    return count >= this.capacityOf(target) - this.bufferSize ? null : target;
                }
            } else {
                return null;
            }
        }
    }

    private String resolveMinigameTarget(QueuePlayer entry, Player player) {
        ConfigManager.MinigameConfig mg = this.plugin.getConfigManager().getMinigames().get(this.name);
        int maxPlayers = mg == null ? 16 : mg.maxPlayers;
        List<String> instances = this.resolveMinigameServers();
        if (entry.isSpectator()) {
            int maxSpectators = mg == null ? 8 : mg.maxSpectators;
            String requested = entry.getRequestedServer();

            for (String s : instances) {
                if ((requested == null || requested.equals(s)) && this.plugin.getProxy().getServer(s).orElse(null) != null) {
                    GameState st = this.plugin.getServerDataManager().getGameState(s);
                    if (st.isSpectatable()
                        && (!this.plugin.getServerDataManager().isSpectateLocked(s) || player != null && player.hasPermission("integrated.spectate.lockbypass"))
                        && (maxSpectators <= 0 || this.plugin.getServerDataManager().getSpectatorCount(s) < maxSpectators)) {
                        return s;
                    }
                }
            }

            return null;
        } else {
            int need = entry.getPartySize();
            String requested = entry.getRequestedServer();
            if (requested == null) {
                String best = null;
                int bestCount = -1;

                for (String sx : instances) {
                    if (this.plugin.getProxy().getServer(sx).orElse(null) != null && this.plugin.getServerDataManager().hasLiveState(sx)) {
                        GameState st = this.plugin.getServerDataManager().getGameState(sx);
                        if (st.isJoinable()) {
                            int count = this.plugin.getServerDataManager().getPlayingCount(sx);
                            if (count + need <= maxPlayers && count > bestCount) {
                                bestCount = count;
                                best = sx;
                            }
                        }
                    }
                }

                return best;
            } else if (!instances.contains(requested)) {
                return null;
            } else if (this.plugin.getProxy().getServer(requested).orElse(null) == null) {
                return null;
            } else if (!this.plugin.getServerDataManager().hasLiveState(requested)) {
                return null;
            } else {
                GameState st = this.plugin.getServerDataManager().getGameState(requested);
                if (!st.isMaintenance()) {
                    if (!st.isJoinable()) {
                        return null;
                    } else {
                        int count = this.plugin.getServerDataManager().getPlayingCount(requested);
                        return count + need > maxPlayers ? null : requested;
                    }
                } else {
                    return player != null && player.hasPermission("integrated.maintenance.bypass") ? requested : null;
                }
            }
        }
    }

    private void dispatch(Player player, QueuePlayer entry, String target, RegisteredServer info) {
        if (this.type == QueueType.CLUSTER) {
            ConfigManager.ClusterConfig cluster = this.plugin.getConfigManager().getClusters().get(this.name);
            if (cluster != null && ProxyUtil.serverName(player) != null && cluster.servers.contains(ProxyUtil.serverName(player))) {
                this.plugin.getPlayerDataManager().setTransferMarker(cluster.name, entry.getUuid());
            }
        }

        if (this.type == QueueType.MINIGAME && entry.isSpectator()) {
            this.plugin.getPlayerDataManager().setSpectateFlag(entry.getUuid(), target);
        }

        this.plugin.getPlayerDataManager().setTransferTarget(entry.getUuid(), target);
        this.plugin.getPlayerDataManager().clearLastQueue(entry.getUuid());
        if (entry.getPartyId() != null) {
            PartyLookup.Party party = this.plugin.getPartyLookup().byId(entry.getPartyId());
            if (party != null) {
                for (UUID memberId : party.members) {
                    if (!memberId.equals(entry.getUuid())) {
                        Player member = this.plugin.getProxy().getPlayer(memberId).orElse(null);
                        if (member != null) {
                            this.plugin.getPlayerDataManager().setTransferTarget(memberId, target);
                            member.sendMessage(
                                Text.of(
                                    color(this.plugin.getConfigManager().getMessage("party_sending", "&7Your party is being sent to &a%server%&7...", ph2(target)))
                                )
                            );
                            member.createConnectionRequest(info).fireAndForget();
                        }
                    }
                }
            }
        }

        Map<String, String> ph = new HashMap<>();
        ph.put("queue", this.name);
        ph.put("server", target);
        String key = this.type == QueueType.MINIGAME && entry.isSpectator() ? "sending_spectate" : "sending";
        String def = this.type == QueueType.MINIGAME && entry.isSpectator() ? "&7Sending you to spectate &a%server%&7..." : "&7Sending you to &a%server%&7...";
        player.sendMessage(Text.of(color(this.plugin.getConfigManager().getMessage(key, def, ph))));
        player.createConnectionRequest(info).fireAndForget();
    }

    private static Map<String, String> ph2(String server) {
        Map<String, String> ph = new HashMap<>();
        ph.put("server", server);
        return ph;
    }

    private int capacityOf(String server) {
        ConfigManager.ServerConfig sc = this.plugin.getConfigManager().getServers().get(server);
        if (sc != null) {
            return sc.maxPlayers;
        } else {
            ConfigManager.MinigameConfig mg = this.plugin.getConfigManager().findMinigameOf(server);
            return mg != null ? mg.maxPlayers : 100;
        }
    }

    private static String color(String s) {
        return s.replace('&', '§');
    }
}
