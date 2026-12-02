package com.greg.rpg.integrated.velocity.listeners;

import com.greg.rpg.integrated.velocity.IntegratedRpgSystem;
import com.greg.rpg.integrated.velocity.config.ConfigManager;
import com.greg.rpg.integrated.velocity.queue.ServerQueue;
import com.greg.rpg.integrated.velocity.util.ProxyUtil;
import com.greg.rpg.integrated.velocity.util.Text;
import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.event.connection.DisconnectEvent;
import com.velocitypowered.api.event.connection.PostLoginEvent;
import com.velocitypowered.api.event.player.KickedFromServerEvent;
import com.velocitypowered.api.event.player.PlayerChooseInitialServerEvent;
import com.velocitypowered.api.event.player.ServerConnectedEvent;
import com.velocitypowered.api.event.player.ServerPreConnectEvent;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.server.RegisteredServer;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.kyori.adventure.text.Component;

/**
 * Proxy events. One BungeeCord event is two here: ServerConnectEvent with JOIN_PROXY is
 * PlayerChooseInitialServerEvent, and every other connection is ServerPreConnectEvent. The first
 * ServerPreConnectEvent after a join is that same connection again (already decided) so it's let through.
 */
public class ProxyEventListener {
    private final IntegratedRpgSystem plugin;
    // players whose first server was just picked, their next connection is that pick going through
    private final Set<UUID> joining = ConcurrentHashMap.newKeySet();

    public ProxyEventListener(IntegratedRpgSystem plugin) {
        this.plugin = plugin;
    }

    @Subscribe
    public void onPostLogin(PostLoginEvent event) {
        Player p = event.getPlayer();
        ServerQueue restored = this.plugin.getQueueManager().handleReconnect(p);
        if (restored != null) {
            Map<String, String> ph = new HashMap<>();
            ph.put("queue", restored.getName());
            p.sendMessage(Text.of(color(this.plugin.getConfigManager().getMessage("rejoined_queue", "&7You have rejoined the queue for &a%queue%&7.", ph))));
        }

        this.plugin.getPlayerDataManager().setLastDisconnect(p.getUniqueId(), 0L);
        this.plugin.getPresenceManager().handleJoin(p);
    }

    // BungeeCord: ServerConnectEvent with JOIN_PROXY. Player isn't on a server yet
    @Subscribe
    public void onChooseInitialServer(PlayerChooseInitialServerEvent event) {
        Player p = event.getPlayer();
        UUID id = p.getUniqueId();
        this.joining.add(id);
        RegisteredServer target = event.getInitialServer().orElse(null);
        if (target != null && this.blockedByMaintenance(p, target.getServerInfo().getName())) {
            String hub = this.plugin.getQueueManager().resolveHub(p);
            RegisteredServer hubInfo = hub == null ? null : this.plugin.getProxy().getServer(hub).orElse(null);
            if (hubInfo != null) {
                event.setInitialServer(hubInfo);
                return;
            }
        }

        String transfer = this.plugin.getPlayerDataManager().getTransferTarget(id);
        if (transfer != null && !transfer.isEmpty()) {
            RegisteredServer info = this.plugin.getProxy().getServer(transfer).orElse(null);
            if (info != null && !info.equals(target)) {
                event.setInitialServer(info);
            }

            this.plugin.getPlayerDataManager().clearTransferTarget(id);
        } else {
            String last = this.plugin.getPlayerDataManager().getLastServer(id);
            if (last != null && this.plugin.getConfigManager().findClusterOf(last) != null && !this.plugin.getQueueManager().hasStaffBypass(p)) {
                RegisteredServer info = this.plugin.getProxy().getServer(last).orElse(null);
                if (info != null) {
                    event.setInitialServer(info);
                    return;
                }
            }

            String hub = this.plugin.getQueueManager().resolveHub(p);
            if (hub != null) {
                RegisteredServer info = this.plugin.getProxy().getServer(hub).orElse(null);
                if (info != null) {
                    event.setInitialServer(info);
                }
            }
        }
    }

    // BungeeCord: ServerConnectEvent with any other reason
    @Subscribe
    public void onServerPreConnect(ServerPreConnectEvent event) {
        Player p = event.getPlayer();
        UUID id = p.getUniqueId();
        if (this.joining.remove(id)) {
            return;
        }

        RegisteredServer original = event.getResult().getServer().orElse(null);
        if (original == null) {
            return;
        }

        RegisteredServer target = original;
        if (this.blockedByMaintenance(p, target.getServerInfo().getName())) {
            Map<String, String> ph = new HashMap<>();
            ph.put("server", target.getServerInfo().getName());
            if (ProxyUtil.serverName(p) != null) {
                event.setResult(ServerPreConnectEvent.ServerResult.denied());
                p.sendMessage(Text.of(color(this.plugin.getConfigManager().getMessage("server_maintenance", "&a%server%&c is under maintenance right now.", ph))));
                return;
            }

            String hub = this.plugin.getQueueManager().resolveHub(p);
            RegisteredServer hubInfo = hub == null ? null : this.plugin.getProxy().getServer(hub).orElse(null);
            if (hubInfo != null) {
                event.setResult(ServerPreConnectEvent.ServerResult.allowed(hubInfo));
                return;
            }
        }

        String transfer = this.plugin.getPlayerDataManager().getTransferTarget(id);
        if (transfer != null && !transfer.isEmpty()) {
            RegisteredServer info = this.plugin.getProxy().getServer(transfer).orElse(null);
            if (info != null && !info.equals(target)) {
                target = info;
                event.setResult(ServerPreConnectEvent.ServerResult.allowed(info));
            }

            this.plugin.getPlayerDataManager().clearTransferTarget(id);
            this.markIfIntraCluster(p, target.getServerInfo().getName());
        } else {
            this.markIfIntraCluster(p, target.getServerInfo().getName());
        }
    }

    private boolean blockedByMaintenance(Player p, String targetServer) {
        if (targetServer == null) {
            return false;
        } else {
            return !this.plugin.getServerDataManager().getGameState(targetServer).isMaintenance() ? false : !p.hasPermission("integrated.maintenance.bypass");
        }
    }

    private void markIfIntraCluster(Player p, String targetServer) {
        String current = ProxyUtil.serverName(p);
        if (current != null) {
            if (!current.equals(targetServer)) {
                ConfigManager.ClusterConfig currentCluster = this.plugin.getConfigManager().findClusterOf(current);
                ConfigManager.ClusterConfig targetCluster = this.plugin.getConfigManager().findClusterOf(targetServer);
                if (currentCluster != null && targetCluster != null && currentCluster.name.equals(targetCluster.name)) {
                    this.plugin.getPlayerDataManager().setTransferMarker(currentCluster.name, p.getUniqueId());
                }
            }
        }
    }

    // BungeeCord: ServerKickEvent
    @Subscribe
    public void onServerKick(KickedFromServerEvent event) {
        Player p = event.getPlayer();
        String current = ProxyUtil.serverName(p);
        if (current != null) {
            String from = event.getServer().getServerInfo().getName();
            if (!this.plugin.getQueueManager().isHubServer(from)) {
                String hub = this.plugin.getQueueManager().resolveHub(p);
                if (hub != null) {
                    RegisteredServer info = this.plugin.getProxy().getServer(hub).orElse(null);
                    if (info != null) {
                        Component message = Text.of(
                            color(this.plugin.getConfigManager().getMessage("kicked_to_hub", "&cThat server went down. Sending you to the hub.", null))
                        );
                        if (hub.equals(current) && event.kickedDuringServerConnect()) {
                            // Refused by the server they were trying to reach while already in that hub, so they stay put
                            event.setResult(KickedFromServerEvent.Notify.create(message));
                        } else {
                            // Empty text stops Velocity from adding its own "you were moved" line
                            event.setResult(KickedFromServerEvent.RedirectPlayer.create(info, Component.empty()));
                            this.plugin.getPlayerDataManager().setTransferTarget(p.getUniqueId(), hub);
                            p.sendMessage(message);
                        }
                    }
                }
            }
        }
    }

    // BungeeCord: ServerSwitchEvent
    @Subscribe
    public void onServerConnected(ServerConnectedEvent event) {
        Player p = event.getPlayer();
        String server = event.getServer().getServerInfo().getName();
        this.plugin.getPlayerDataManager().setLastServer(p.getUniqueId(), server);
        this.plugin.getPresenceManager().handleServerChange(p.getUniqueId(), server);
        ConfigManager.ClusterConfig cluster = this.plugin.getConfigManager().findClusterOf(server);
        if (cluster != null) {
            this.plugin.getPlayerDataManager().setClusterLastServer(cluster.name, p.getUniqueId(), server);
        }
    }

    // BungeeCord: PlayerDisconnectEvent
    @Subscribe
    public void onDisconnect(DisconnectEvent event) {
        // Only players who made it to PostLoginEvent, the rest never really joined as far as we care
        DisconnectEvent.LoginStatus status = event.getLoginStatus();
        if (status != DisconnectEvent.LoginStatus.SUCCESSFUL_LOGIN && status != DisconnectEvent.LoginStatus.PRE_SERVER_JOIN) {
            return;
        }

        UUID id = event.getPlayer().getUniqueId();
        this.joining.remove(id);
        ServerQueue q = this.plugin.getQueueManager().findQueue(id);
        if (q != null) {
            q.markDisconnected(id);
        }

        String server = ProxyUtil.serverName(event.getPlayer());
        if (server != null) {
            this.plugin.getPlayerDataManager().setLastServer(id, server);
            ConfigManager.ClusterConfig cluster = this.plugin.getConfigManager().findClusterOf(server);
            if (cluster != null) {
                this.plugin.getPlayerDataManager().setClusterLastServer(cluster.name, id, server);
            }
        }

        this.plugin.getPlayerDataManager().setLastDisconnect(id, System.currentTimeMillis());
        this.plugin.getPresenceManager().handleQuit(id);
    }

    private static String color(String s) {
        return s.replace('&', '§');
    }
}
