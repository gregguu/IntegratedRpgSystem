package com.greg.rpg.integrated.velocity.messaging;

import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.event.connection.PluginMessageEvent;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ServerConnection;
import com.velocitypowered.api.proxy.messages.ChannelIdentifier;
import com.velocitypowered.api.proxy.messages.MinecraftChannelIdentifier;
import com.velocitypowered.api.proxy.server.RegisteredServer;
import com.greg.rpg.integrated.velocity.util.Text;
import com.greg.rpg.integrated.velocity.util.ProxyUtil;
import com.greg.rpg.integrated.velocity.IntegratedRpgSystem;
import com.greg.rpg.integrated.velocity.config.ConfigManager;
import com.greg.rpg.integrated.velocity.party.PartyLookup;
import com.greg.rpg.integrated.velocity.queue.PriorityQueueManager;
import com.greg.rpg.integrated.velocity.queue.ServerQueue;
import com.greg.rpg.integrated.common.GameState;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public class PluginMessagingManager {
    public static final String CHANNEL = "rpg:integrated";
    private static final ChannelIdentifier IDENTIFIER = MinecraftChannelIdentifier.from(CHANNEL);
    private final IntegratedRpgSystem plugin;

    public PluginMessagingManager(IntegratedRpgSystem plugin) {
        this.plugin = plugin;
    }

    public void register() {
        this.plugin.getProxy().getChannelRegistrar().register(IDENTIFIER);
        this.plugin.getProxy().getEventManager().register(this.plugin, this);
    }

    @Subscribe
    public void onPluginMessage(PluginMessageEvent event) {
        if (IDENTIFIER.equals(event.getIdentifier())) {
            // Handled here, never forwarded to the player (or to a server if a client sent it)
            event.setResult(PluginMessageEvent.ForwardResult.handled());
            if (event.getSource() instanceof ServerConnection) {
                try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(event.getData()))) {
                    String sub = in.readUTF();
                    switch (sub) {
                        case "QueueAdd":
                            this.handleQueueAdd(in);
                            break;
                        case "MinigamePlay":
                            this.handleMinigamePlay(in);
                            break;
                        case "MinigameSpectate":
                            this.handleMinigameSpectate(in);
                            break;
                        case "ClusterWarp":
                            this.handleClusterWarp(in);
                            break;
                        case "PartyWarp":
                            this.handlePartyWarp(in);
                            break;
                        case "ServerPlayerCount":
                            this.handleServerPlayerCount(in);
                            break;
                        case "PlayerLastServer":
                            this.handlePlayerLastServer(in);
                            break;
                        case "PlayerTransfer":
                            this.handlePlayerTransfer(in);
                            break;
                        default:
                            if (this.plugin.getConfigManager().isDebug()) {
                                this.plugin.getLogger().info("Unknown subchannel: " + sub);
                            }
                    }
                } catch (Exception e) {
                    this.plugin.getLogger().warn("Failed to read plugin message: " + e.getMessage());
                }
            }
        }
    }

    private void handleQueueAdd(DataInputStream in) throws Exception {
        UUID id = UUID.fromString(in.readUTF());
        String queueName = in.readUTF();
        Player p = this.plugin.getProxy().getPlayer(id).orElse(null);
        if (p != null) {
            this.sendEnqueueFeedback(p, queueName, this.plugin.getQueueManager().enqueueChecked(p, queueName));
        }
    }

    private void handleMinigamePlay(DataInputStream in) throws Exception {
        UUID id = UUID.fromString(in.readUTF());
        String type = in.readUTF();
        String instance = in.readUTF();
        Player p = this.plugin.getProxy().getPlayer(id).orElse(null);
        if (p != null) {
            this.sendEnqueueFeedback(p, type, this.plugin.getQueueManager().enqueueMinigame(p, type, instance.isEmpty() ? null : instance));
        }
    }

    private void handleMinigameSpectate(DataInputStream in) throws Exception {
        UUID id = UUID.fromString(in.readUTF());
        String type = in.readUTF();
        String instance = in.readUTF();
        Player p = this.plugin.getProxy().getPlayer(id).orElse(null);
        if (p != null) {
            this.sendEnqueueFeedback(p, type, this.plugin.getQueueManager().enqueueSpectate(p, type, instance.isEmpty() ? null : instance));
        }
    }

    private void handleClusterWarp(DataInputStream in) throws Exception {
        UUID id = UUID.fromString(in.readUTF());
        String targetServer = in.readUTF();
        String locString = in.readUTF();
        boolean force = "1".equals(in.readUTF());
        Player p = this.plugin.getProxy().getPlayer(id).orElse(null);
        if (p != null && ProxyUtil.serverName(p) != null) {
            String current = ProxyUtil.serverName(p);
            ConfigManager.ClusterConfig currentCluster = this.plugin.getConfigManager().findClusterOf(current);
            ConfigManager.ClusterConfig targetCluster = this.plugin.getConfigManager().findClusterOf(targetServer);
            Map<String, String> ph = new HashMap<>();
            ph.put("server", targetServer);
            if (currentCluster != null && targetCluster != null && currentCluster.name.equals(targetCluster.name)) {
                RegisteredServer info = this.plugin.getProxy().getServer(targetServer).orElse(null);
                if (info == null) {
                    p.sendMessage(
                        Text.of(color(this.plugin.getConfigManager().getMessage("server_offline", "&a%server%&c is not available right now.", ph)))
                    );
                } else {
                    if (!force) {
                        ConfigManager.ServerConfig sc = this.plugin.getConfigManager().getServers().get(targetServer);
                        String requiredPerm = sc != null && sc.permission != null ? sc.permission : "";
                        if (!requiredPerm.isEmpty() && !p.hasPermission(requiredPerm) && !this.plugin.getQueueManager().hasStaffBypass(p)) {
                            p.sendMessage(
                                Text.of(color(this.plugin.getConfigManager().getMessage("transfer_denied", "&cYou haven't unlocked &a%server%&c yet.", ph)))
                            );
                            return;
                        }
                    }

                    if (!current.equals(targetServer)) {
                        this.plugin.getPlayerDataManager().setTransferMarker(currentCluster.name, id);
                        if (!locString.isEmpty()) {
                            this.plugin.getPlayerDataManager().setWarpLocation(currentCluster.name, id, locString);
                        }

                        this.plugin.getPlayerDataManager().setTransferTarget(id, targetServer);
                        p.sendMessage(Text.of(color(this.plugin.getConfigManager().getMessage("warping", "&7Warping you to &a%server%&7...", ph))));
                        p.createConnectionRequest(info).fireAndForget();
                    }
                }
            } else {
                p.sendMessage(
                    Text.of(color(this.plugin.getConfigManager().getMessage("warp_denied", "&cYou cannot warp to &a%server%&c from here.", ph)))
                );
            }
        }
    }

    private void handlePartyWarp(DataInputStream in) throws Exception {
        UUID id = UUID.fromString(in.readUTF());
        Player leader = this.plugin.getProxy().getPlayer(id).orElse(null);
        if (leader != null && ProxyUtil.serverName(leader) != null) {
            PartyLookup.Party party = this.plugin.getPartyLookup().partyOf(id);
            if (party != null && party.size() > 1) {
                if (!party.isLeader(id)) {
                    leader.sendMessage(
                        Text.of(color(this.plugin.getConfigManager().getMessage("party_not_leader", "&cOnly the party leader can start a game.", null)))
                    );
                } else {
                    String target = ProxyUtil.serverName(leader);
                    RegisteredServer info = this.plugin.getProxy().getServer(target).orElse(null);
                    if (info != null) {
                        Map<String, String> ph = new HashMap<>();
                        ph.put("server", target);
                        ConfigManager.ClusterConfig cluster = this.plugin.getConfigManager().findClusterOf(target);
                        if (cluster != null) {
                            int queued = 0;

                            for (UUID memberId : party.members) {
                                if (!memberId.equals(id)) {
                                    Player member = this.plugin.getProxy().getPlayer(memberId).orElse(null);
                                    if (member != null) {
                                        PriorityQueueManager.EnqueueResult res = this.plugin.getQueueManager().enqueueChecked(member, cluster.name);
                                        if (res != PriorityQueueManager.EnqueueResult.OK && res != PriorityQueueManager.EnqueueResult.OK_BYPASSED) {
                                            this.sendEnqueueFeedback(member, cluster.name, res);
                                        } else {
                                            queued++;
                                            member.sendMessage(
                                                Text.of(
                                                    color(
                                                        this.plugin
                                                            .getConfigManager()
                                                            .getMessage(
                                                                "party_warp_cluster",
                                                                "&7Your party leader entered &a%cluster%&7. Sending you to your own progress...",
                                                                clusterPh(cluster.displayName)
                                                            )
                                                    )
                                                )
                                            );
                                        }
                                    }
                                }
                            }

                            Map<String, String> done = new HashMap<>();
                            done.put("count", String.valueOf(queued));
                            done.put("server", cluster.displayName);
                            leader.sendMessage(
                                Text.of(
                                    color(this.plugin.getConfigManager().getMessage("party_warp_done", "&7Pulled &e%count%&7 party member(s) to &a%server%&7.", done))
                                )
                            );
                        } else {
                            List<Player> movable = new ArrayList<>();
                            ConfigManager.ServerConfig sc = this.plugin.getConfigManager().getServers().get(target);
                            String requiredPerm = sc != null && sc.permission != null ? sc.permission : "";
                            int denied = 0;

                            for (UUID memberIdx : party.members) {
                                if (!memberIdx.equals(id)) {
                                    Player member = this.plugin.getProxy().getPlayer(memberIdx).orElse(null);
                                    if (member != null && (ProxyUtil.serverName(member) == null || !target.equals(ProxyUtil.serverName(member)))) {
                                        if (!requiredPerm.isEmpty() && !member.hasPermission(requiredPerm) && !this.plugin.getQueueManager().hasStaffBypass(member)) {
                                            denied++;
                                            member.sendMessage(
                                                Text.of(
                                                    color(this.plugin.getConfigManager().getMessage("transfer_denied", "&cYou haven't unlocked &a%server%&c yet.", ph))
                                                )
                                            );
                                        } else {
                                            movable.add(member);
                                        }
                                    }
                                }
                            }

                            if (movable.isEmpty()) {
                                leader.sendMessage(
                                    Text.of(color(this.plugin.getConfigManager().getMessage("party_warp_none", "&cNobody in your party could be moved.", ph)))
                                );
                            } else {
                                ConfigManager.MinigameConfig mg = this.plugin.getConfigManager().findMinigameOf(target);
                                int capacity;
                                int used;
                                if (mg != null) {
                                    GameState state = this.plugin.getServerDataManager().getGameState(target);
                                    if (!state.isJoinable()) {
                                        leader.sendMessage(
                                            Text.of(
                                                color(
                                                    this.plugin.getConfigManager().getMessage("party_warp_full", "&a%server%&c cannot fit your whole party right now.", ph)
                                                )
                                            )
                                        );
                                        return;
                                    }

                                    capacity = mg.maxPlayers;
                                    used = this.plugin.getServerDataManager().getPlayingCount(target);
                                } else {
                                    ConfigManager.ServerConfig reg = this.plugin.getConfigManager().getServers().get(target);
                                    capacity = reg == null ? 100 : reg.maxPlayers;
                                    used = this.plugin.getServerDataManager().getPlayerCount(target);
                                }

                                if (used + movable.size() > capacity) {
                                    ServerQueue q = this.plugin.getQueueManager().findQueueForServer(target);
                                    if (q == null) {
                                        leader.sendMessage(
                                            Text.of(
                                                color(
                                                    this.plugin.getConfigManager().getMessage("party_warp_full", "&a%server%&c cannot fit your whole party right now.", ph)
                                                )
                                            )
                                        );
                                    } else {
                                        int queued = 0;

                                        for (Player member : movable) {
                                            if (this.plugin.getQueueManager().enqueueToServer(member, q, target, 1)) {
                                                queued++;
                                                member.sendMessage(
                                                    Text.of(
                                                        color(
                                                            this.plugin
                                                                .getConfigManager()
                                                                .getMessage("party_warp_queued", "&a%server%&7 is full. You are queued for it with your party.", ph)
                                                        )
                                                    )
                                                );
                                            }
                                        }

                                        Map<String, String> done = new HashMap<>();
                                        done.put("count", String.valueOf(queued));
                                        done.put("server", target);
                                        leader.sendMessage(
                                            Text.of(
                                                color(
                                                    this.plugin
                                                        .getConfigManager()
                                                        .getMessage("party_warp_queued_done", "&a%server%&7 is full, so &e%count%&7 member(s) were queued.", done)
                                                )
                                            )
                                        );
                                    }
                                } else {
                                    int moved = 0;

                                    for (Player memberx : movable) {
                                        this.plugin.getQueueManager().removePlayerFromAllQueues(memberx.getUniqueId());
                                        this.plugin.getPlayerDataManager().setTransferTarget(memberx.getUniqueId(), target);
                                        memberx.sendMessage(
                                            Text.of(
                                                color(this.plugin.getConfigManager().getMessage("party_sending", "&7Your party is being sent to &a%server%&7...", ph))
                                            )
                                        );
                                        memberx.createConnectionRequest(info).fireAndForget();
                                        moved++;
                                    }

                                    Map<String, String> ph2 = new HashMap<>();
                                    ph2.put("count", String.valueOf(moved));
                                    ph2.put("denied", String.valueOf(denied));
                                    ph2.put("server", target);
                                    leader.sendMessage(
                                        Text.of(
                                            color(
                                                this.plugin.getConfigManager().getMessage("party_warp_done", "&7Pulled &e%count%&7 party member(s) to &a%server%&7.", ph2)
                                            )
                                        )
                                    );
                                }
                            }
                        }
                    }
                }
            } else {
                leader.sendMessage(Text.of(color(this.plugin.getConfigManager().getMessage("party_warp_empty", "&cYou are not in a party.", null))));
            }
        }
    }

    private static Map<String, String> clusterPh(String displayName) {
        Map<String, String> ph = new HashMap<>();
        ph.put("cluster", displayName);
        return ph;
    }

    public void sendEnqueueFeedback(Player p, String queueName, PriorityQueueManager.EnqueueResult res) {
        Map<String, String> ph = new HashMap<>();
        ph.put("queue", queueName);
        String msg;
        switch (res) {
            case OK:
                msg = this.plugin.getConfigManager().getMessage("added", "&7You have joined the queue for &a%queue%&7.", ph);
                break;
            case OK_BYPASSED:
                msg = this.plugin.getConfigManager().getMessage("staff_bypass", "&7Staff bypass: Sending you directly to &a%queue%&7.", ph);
                break;
            case NO_PERMISSION:
                msg = this.plugin.getConfigManager().getMessage("no_permission", "&cYou don't have access to &a%queue%&c.", ph);
                break;
            case ALREADY_QUEUED:
                msg = this.plugin.getConfigManager().getMessage("already_in_queue", "&cYou are already in a queue.", null);
                break;
            case ALREADY_ON_TARGET:
                msg = this.plugin.getConfigManager().getMessage("already_on_target", "&cYou're already inside &a%queue%&c.", ph);
                break;
            case UNKNOWN_SERVER:
                msg = this.plugin.getConfigManager().getMessage("server_not_found", "&cThat server was not found in &a%queue%&c.", ph);
                break;
            case SPECTATE_DISABLED:
                msg = this.plugin.getConfigManager().getMessage("spectate_disabled", "&cSpectating is disabled for &a%queue%&c.", ph);
                break;
            case NOTHING_TO_SPECTATE:
                msg = this.plugin.getConfigManager().getMessage("nothing_to_spectate", "&cThere are no ongoing &a%queue%&c games to spectate right now.", ph);
                break;
            case SPECTATE_FULL:
                msg = this.plugin.getConfigManager().getMessage("spectate_full", "&cThose games already have the maximum number of spectators.", ph);
                break;
            case PARTY_NOT_LEADER:
                msg = this.plugin.getConfigManager().getMessage("party_not_leader", "&cOnly the party leader can start a game.", null);
                break;
            case PARTY_TOO_LARGE:
                msg = this.plugin.getConfigManager().getMessage("party_too_large", "&cYour party is too large for &a%queue%&c.", ph);
                break;
            case UNKNOWN_QUEUE:
            default:
                msg = this.plugin.getConfigManager().getMessage("queue_not_found", "&cQueue &a%queue%&c not found.", ph);
        }

        p.sendMessage(Text.of(color(msg)));
    }

    private static String color(String s) {
        return s.replace('&', '§');
    }

    private void handleServerPlayerCount(DataInputStream in) throws Exception {
        String serverName = in.readUTF();
        int count = in.readInt();
        this.plugin.getServerDataManager().setPlayerCount(serverName, count);
    }

    private void handlePlayerLastServer(DataInputStream in) throws Exception {
        UUID id = UUID.fromString(in.readUTF());
        String server = in.readUTF();
        this.plugin.getPlayerDataManager().setLastServer(id, server);
        ConfigManager.ClusterConfig cluster = this.plugin.getConfigManager().findClusterOf(server);
        if (cluster != null) {
            this.plugin.getPlayerDataManager().setClusterLastServer(cluster.name, id, server);
        }
    }

    private void handlePlayerTransfer(DataInputStream in) throws Exception {
        UUID id = UUID.fromString(in.readUTF());
        String target = in.readUTF();
        Player p = this.plugin.getProxy().getPlayer(id).orElse(null);
        if (p != null) {
            RegisteredServer info = this.plugin.getProxy().getServer(target).orElse(null);
            if (info != null) {
                ConfigManager.ServerConfig sc = this.plugin.getConfigManager().getServers().get(target);
                String requiredPerm = sc != null && sc.permission != null ? sc.permission : "";
                boolean allowed = requiredPerm.isEmpty() || p.hasPermission(requiredPerm) || this.plugin.getQueueManager().hasStaffBypass(p);
                if (!allowed) {
                    Map<String, String> ph = new HashMap<>();
                    ph.put("server", target);
                    p.sendMessage(
                        Text.of(color(this.plugin.getConfigManager().getMessage("transfer_denied", "&cYou haven't unlocked &a%server%&c yet.", ph)))
                    );
                } else {
                    this.plugin.getPlayerDataManager().setTransferTarget(id, target);
                    p.createConnectionRequest(info).fireAndForget();
                }
            }
        }
    }

    public void sendToServer(ServerConnection server, String subchannel, String... args) {
        if (server != null) {
            ByteArrayOutputStream baos = new ByteArrayOutputStream();

            try (DataOutputStream out = new DataOutputStream(baos)) {
                out.writeUTF(subchannel);

                for (String a : args) {
                    out.writeUTF(a);
                }

                server.sendPluginMessage(IDENTIFIER, baos.toByteArray());
            } catch (Exception e) {
                this.plugin.getLogger().warn("Failed to send plugin message: " + e.getMessage());
            }
        }
    }
}
