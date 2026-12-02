package com.greg.rpg.integrated.velocity.queue;

import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.server.RegisteredServer;
import com.velocitypowered.api.scheduler.ScheduledTask;
import com.greg.rpg.integrated.velocity.util.ProxyUtil;
import com.greg.rpg.integrated.velocity.IntegratedRpgSystem;
import com.greg.rpg.integrated.velocity.config.ConfigManager;
import com.greg.rpg.integrated.velocity.party.PartyLookup;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

public class PriorityQueueManager {
    public static final long DISCONNECT_GRACE_MILLIS = 300000L;
    private final IntegratedRpgSystem plugin;
    private final Map<String, ServerQueue> queues = new ConcurrentHashMap<>();
    private ScheduledTask tickTask;
    private ScheduledTask gcTask;

    public PriorityQueueManager(IntegratedRpgSystem plugin) {
        this.plugin = plugin;
    }

    public void initializeFromConfig() {
        ConfigManager cm = this.plugin.getConfigManager();
        this.queues.clear();

        for (ConfigManager.RegularQueueConfig r : cm.getRegularQueues().values()) {
            this.queues.put(r.name, new ServerQueue(this.plugin, r.name, QueueType.REGULAR, r.servers, r.bufferSize, r.playerSendInterval, r.permission));
        }

        for (ConfigManager.ClusterConfig c : cm.getClusters().values()) {
            this.queues.put(c.name, new ServerQueue(this.plugin, c.name, QueueType.CLUSTER, c.servers, c.bufferSize, c.playerSendInterval, c.permission));
        }

        for (ConfigManager.MinigameConfig m : cm.getMinigames().values()) {
            if (m.enabled) {
                this.queues.put(m.name, new ServerQueue(this.plugin, m.name, QueueType.MINIGAME, Collections.emptyList(), 0, 1, ""));
            }
        }

        if (this.tickTask != null) {
            this.tickTask.cancel();
        }

        if (this.gcTask != null) {
            this.gcTask.cancel();
        }

        int delay = Math.max(1, cm.getQueueSendDelay());
        this.tickTask = this.plugin.schedule(this::tickAll, delay, delay, TimeUnit.SECONDS);
        this.gcTask = this.plugin.schedule(this::gc, 30L, 30L, TimeUnit.SECONDS);
    }

    public void shutdown() {
        if (this.tickTask != null) {
            this.tickTask.cancel();
        }

        if (this.gcTask != null) {
            this.gcTask.cancel();
        }
    }

    private void tickAll() {
        for (ServerQueue q : this.queues.values()) {
            try {
                q.tick();
            } catch (Throwable t) {
                this.plugin.getLogger().warn("Queue '" + q.getName() + "' tick failed: " + t.getMessage());
            }
        }
    }

    private void gc() {
        for (ServerQueue q : this.queues.values()) {
            q.evictExpiredDisconnects(300000L);
        }
    }

    public ServerQueue getQueue(String name) {
        return this.queues.get(name);
    }

    public Collection<ServerQueue> getAllQueues() {
        return this.queues.values();
    }

    public void unregisterQueue(String name) {
        this.queues.remove(name);
    }

    public ServerQueue removePlayerFromAllQueues(UUID id) {
        for (ServerQueue q : this.queues.values()) {
            if (q.remove(id)) {
                return q;
            }
        }

        return null;
    }

    public ServerQueue findQueue(UUID id) {
        for (ServerQueue q : this.queues.values()) {
            if (q.contains(id)) {
                return q;
            }
        }

        return null;
    }

    public boolean hasStaffBypass(Player player) {
        String perm = this.plugin.getConfigManager().getStaffPermission();
        return perm != null && !perm.isEmpty() && player.hasPermission(perm);
    }

    public int resolvePriority(Player player) {
        int best = 0;

        for (ConfigManager.PriorityEntry e : this.plugin.getConfigManager().getPriorityEntries()) {
            if (e.permission != null && !e.permission.isEmpty() && player.hasPermission(e.permission) && e.priority > best) {
                best = e.priority;
            }
        }

        return best;
    }

    public PriorityQueueManager.EnqueueResult enqueueChecked(Player player, String queueName) {
        ServerQueue q = this.queues.get(queueName);
        if (q == null) {
            return PriorityQueueManager.EnqueueResult.UNKNOWN_QUEUE;
        } else if (q.getType() == QueueType.MINIGAME) {
            return this.enqueueMinigame(player, queueName, null);
        } else if (q.contains(player.getUniqueId())) {
            return PriorityQueueManager.EnqueueResult.ALREADY_QUEUED;
        } else if (this.findQueue(player.getUniqueId()) != null) {
            return PriorityQueueManager.EnqueueResult.ALREADY_QUEUED;
        } else if (!this.hasStaffBypass(player) && ProxyUtil.serverName(player) != null && q.getTargetServers().contains(ProxyUtil.serverName(player))) {
            return PriorityQueueManager.EnqueueResult.ALREADY_ON_TARGET;
        } else if (!q.canJoin(player) && !this.hasStaffBypass(player)) {
            return PriorityQueueManager.EnqueueResult.NO_PERMISSION;
        } else if (this.hasStaffBypass(player)) {
            return this.staffDirect(player, q, new QueuePlayer(player.getUniqueId(), player.getUsername(), this.resolvePriority(player)));
        } else {
            QueuePlayer qp = new QueuePlayer(player.getUniqueId(), player.getUsername(), this.resolvePriority(player));
            if (!q.add(qp)) {
                return PriorityQueueManager.EnqueueResult.ALREADY_QUEUED;
            } else {
                this.plugin.getPlayerDataManager().setLastQueue(player.getUniqueId(), queueName);
                return PriorityQueueManager.EnqueueResult.OK;
            }
        }
    }

    public PriorityQueueManager.EnqueueResult enqueueMinigame(Player player, String type, String instance) {
        ServerQueue q = this.queues.get(type);
        if (q != null && q.getType() == QueueType.MINIGAME) {
            ConfigManager.MinigameConfig mg = this.plugin.getConfigManager().getMinigames().get(type);
            if (mg == null) {
                return PriorityQueueManager.EnqueueResult.UNKNOWN_QUEUE;
            } else if (q.contains(player.getUniqueId())) {
                return PriorityQueueManager.EnqueueResult.ALREADY_QUEUED;
            } else if (this.findQueue(player.getUniqueId()) != null) {
                return PriorityQueueManager.EnqueueResult.ALREADY_QUEUED;
            } else {
                if (instance != null) {
                    if (!q.getTargetServers().contains(instance)) {
                        return PriorityQueueManager.EnqueueResult.UNKNOWN_SERVER;
                    }

                    if (!this.hasStaffBypass(player) && mg.pickPermission != null && !mg.pickPermission.isEmpty() && !player.hasPermission(mg.pickPermission)) {
                        return PriorityQueueManager.EnqueueResult.NO_PERMISSION;
                    }
                }

                if (!this.hasStaffBypass(player) && ProxyUtil.serverName(player) != null && q.getTargetServers().contains(ProxyUtil.serverName(player))) {
                    return PriorityQueueManager.EnqueueResult.ALREADY_ON_TARGET;
                } else {
                    QueuePlayer qp = new QueuePlayer(player.getUniqueId(), player.getUsername(), this.resolvePriority(player), false, instance);
                    PartyLookup.Party party = this.plugin.getPartyLookup().partyOf(player.getUniqueId());
                    if (party != null && party.size() > 1) {
                        if (!party.isLeader(player.getUniqueId())) {
                            return PriorityQueueManager.EnqueueResult.PARTY_NOT_LEADER;
                        }

                        if (party.size() > mg.maxPlayers) {
                            return PriorityQueueManager.EnqueueResult.PARTY_TOO_LARGE;
                        }

                        qp.setParty(party.id, party.size());
                    }

                    if (this.hasStaffBypass(player)) {
                        return this.staffDirect(player, q, qp);
                    } else if (!q.add(qp)) {
                        return PriorityQueueManager.EnqueueResult.ALREADY_QUEUED;
                    } else {
                        this.plugin.getPlayerDataManager().setLastQueue(player.getUniqueId(), type);
                        return PriorityQueueManager.EnqueueResult.OK;
                    }
                }
            }
        } else {
            return PriorityQueueManager.EnqueueResult.UNKNOWN_QUEUE;
        }
    }

    public PriorityQueueManager.EnqueueResult enqueueSpectate(Player player, String type, String instance) {
        ServerQueue q = this.queues.get(type);
        if (q != null && q.getType() == QueueType.MINIGAME) {
            ConfigManager.MinigameConfig mg = this.plugin.getConfigManager().getMinigames().get(type);
            if (mg == null) {
                return PriorityQueueManager.EnqueueResult.UNKNOWN_QUEUE;
            } else if (!mg.spectateEnabled) {
                return PriorityQueueManager.EnqueueResult.SPECTATE_DISABLED;
            } else if (mg.spectatePermission != null
                && !mg.spectatePermission.isEmpty()
                && !player.hasPermission(mg.spectatePermission)
                && !this.hasStaffBypass(player)) {
                return PriorityQueueManager.EnqueueResult.NO_PERMISSION;
            } else if (q.contains(player.getUniqueId())) {
                return PriorityQueueManager.EnqueueResult.ALREADY_QUEUED;
            } else if (this.findQueue(player.getUniqueId()) != null) {
                return PriorityQueueManager.EnqueueResult.ALREADY_QUEUED;
            } else if (instance != null && !q.getTargetServers().contains(instance)) {
                return PriorityQueueManager.EnqueueResult.UNKNOWN_SERVER;
            } else {
                boolean anySpectatable = false;
                boolean anyRoom = false;

                for (String s : q.getTargetServers()) {
                    if ((instance == null || instance.equals(s))
                        && this.plugin.getServerDataManager().getGameState(s).isSpectatable()
                        && (!this.plugin.getServerDataManager().isSpectateLocked(s) || player.hasPermission("integrated.spectate.lockbypass"))) {
                        anySpectatable = true;
                        if (mg.maxSpectators <= 0 || this.plugin.getServerDataManager().getSpectatorCount(s) < mg.maxSpectators) {
                            anyRoom = true;
                            break;
                        }
                    }
                }

                if (!anySpectatable) {
                    return PriorityQueueManager.EnqueueResult.NOTHING_TO_SPECTATE;
                } else if (!anyRoom) {
                    return PriorityQueueManager.EnqueueResult.SPECTATE_FULL;
                } else {
                    QueuePlayer qp = new QueuePlayer(player.getUniqueId(), player.getUsername(), this.resolvePriority(player), true, instance);
                    if (this.hasStaffBypass(player)) {
                        return this.staffDirect(player, q, qp);
                    } else if (!q.add(qp)) {
                        return PriorityQueueManager.EnqueueResult.ALREADY_QUEUED;
                    } else {
                        this.plugin.getPlayerDataManager().setLastQueue(player.getUniqueId(), type);
                        return PriorityQueueManager.EnqueueResult.OK;
                    }
                }
            }
        } else {
            return PriorityQueueManager.EnqueueResult.UNKNOWN_QUEUE;
        }
    }

    private PriorityQueueManager.EnqueueResult staffDirect(Player player, ServerQueue q, QueuePlayer entry) {
        String target = q.resolveTarget(entry, player);
        if (target == null) {
            return !q.add(entry) ? PriorityQueueManager.EnqueueResult.ALREADY_QUEUED : PriorityQueueManager.EnqueueResult.OK;
        } else {
            RegisteredServer info = this.plugin.getProxy().getServer(target).orElse(null);
            if (info == null) {
                return PriorityQueueManager.EnqueueResult.UNKNOWN_SERVER;
            } else {
                if (q.getType() == QueueType.CLUSTER && ProxyUtil.serverName(player) != null) {
                    ConfigManager.ClusterConfig cluster = this.plugin.getConfigManager().getClusters().get(q.getName());
                    if (cluster != null && cluster.servers.contains(ProxyUtil.serverName(player))) {
                        this.plugin.getPlayerDataManager().setTransferMarker(cluster.name, player.getUniqueId());
                    }
                }

                if (entry.isSpectator()) {
                    this.plugin.getPlayerDataManager().setSpectateFlag(player.getUniqueId(), target);
                }

                this.plugin.getPlayerDataManager().setTransferTarget(player.getUniqueId(), target);
                player.createConnectionRequest(info).fireAndForget();
                return PriorityQueueManager.EnqueueResult.OK_BYPASSED;
            }
        }
    }

    public ServerQueue findQueueForServer(String server) {
        for (ServerQueue q : this.queues.values()) {
            if (q.getTargetServers().contains(server)) {
                return q;
            }
        }

        return null;
    }

    public boolean enqueueToServer(Player player, ServerQueue q, String server, int partySize) {
        if (q != null && !q.contains(player.getUniqueId())) {
            this.removePlayerFromAllQueues(player.getUniqueId());
            QueuePlayer qp = new QueuePlayer(player.getUniqueId(), player.getUsername(), this.resolvePriority(player), false, server);
            if (partySize > 1) {
                qp.setParty(null, partySize);
            }

            return q.add(qp);
        } else {
            return false;
        }
    }

    public ServerQueue getHubQueue() {
        return this.queues.get(this.plugin.getConfigManager().getHubQueue());
    }

    public String resolveHub(Player player) {
        ServerQueue q = this.getHubQueue();
        return q == null ? null : q.resolveFor(player);
    }

    public boolean isHubServer(String serverName) {
        ServerQueue q = this.getHubQueue();
        return q != null && q.getTargetServers().contains(serverName);
    }

    public boolean sendToHub(Player player) {
        String target = this.resolveHub(player);
        if (target == null) {
            return false;
        } else {
            RegisteredServer info = this.plugin.getProxy().getServer(target).orElse(null);
            if (info == null) {
                return false;
            } else {
                this.plugin.getPlayerDataManager().setTransferTarget(player.getUniqueId(), target);
                player.createConnectionRequest(info).fireAndForget();
                return true;
            }
        }
    }

    public ServerQueue handleReconnect(Player player) {
        UUID id = player.getUniqueId();

        for (ServerQueue q : this.queues.values()) {
            for (QueuePlayer qp : q.snapshot()) {
                if (qp.getUuid().equals(id) && qp.isDisconnected()) {
                    long since = System.currentTimeMillis() - qp.getDisconnectTime();
                    if (since <= 300000L) {
                        qp.markReconnected();
                        return q;
                    }
                }
            }
        }

        return null;
    }

    public List<QueuePlayer> allEntries(ServerQueue q) {
        return q.snapshot();
    }

    public static enum EnqueueResult {
        OK,
        OK_BYPASSED,
        UNKNOWN_QUEUE,
        UNKNOWN_SERVER,
        ALREADY_QUEUED,
        ALREADY_ON_TARGET,
        NO_PERMISSION,
        SPECTATE_DISABLED,
        NOTHING_TO_SPECTATE,
        SPECTATE_FULL,
        PARTY_NOT_LEADER,
        PARTY_TOO_LARGE;
    }
}
