package com.greg.rpg.integrated.velocity.commands;

import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.server.RegisteredServer;
import com.velocitypowered.api.command.CommandSource;
import com.greg.rpg.integrated.velocity.util.Text;
import com.greg.rpg.integrated.velocity.util.ProxyUtil;
import com.greg.rpg.integrated.velocity.IntegratedRpgSystem;
import com.greg.rpg.integrated.velocity.config.ConfigManager;
import com.greg.rpg.integrated.velocity.minigame.MinigameTypeManager;
import com.greg.rpg.integrated.velocity.queue.QueueType;
import com.greg.rpg.integrated.velocity.queue.ServerQueue;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;

public class ProxyCommands extends ProxyCommand {
    private final IntegratedRpgSystem plugin;

    public ProxyCommands(IntegratedRpgSystem plugin) {
        super("irpg", null, new String[]{"integratedrpg"});
        this.plugin = plugin;
    }

    public void execute(CommandSource sender, String[] args) {
        if (args.length == 0) {
            this.help(sender);
        } else {
            String sub = args[0].toLowerCase();
            switch (sub) {
                case "help":
                    this.help(sender);
                    break;
                case "status":
                    this.status(sender);
                    break;
                case "reload":
                    if (!sender.hasPermission("integrated.admin")) {
                        this.noPerm(sender);
                        return;
                    }

                    this.plugin.getConfigManager().reload();
                    this.plugin.getQueueManager().initializeFromConfig();
                    this.send(sender, "&aConfiguration reloaded.");
                    break;
                case "send":
                    if (!sender.hasPermission("integrated.admin")) {
                        this.noPerm(sender);
                        return;
                    }

                    this.handleSend(sender, args);
                    break;
                case "warp":
                    if (!sender.hasPermission("integrated.warp") && !sender.hasPermission("integrated.admin")) {
                        this.noPerm(sender);
                        return;
                    }

                    this.handleWarp(sender, args);
                    break;
                case "maintenance":
                    if (!sender.hasPermission("integrated.admin")) {
                        this.noPerm(sender);
                        return;
                    }

                    this.handleMaintenance(sender, args);
                    break;
                case "queue":
                    this.handleQueue(sender, args);
                    break;
                case "minigame":
                    this.handleMinigame(sender, args);
                    break;
                default:
                    this.send(sender, "&cUnknown subcommand. Try &7/irpg help");
            }
        }
    }

    private void help(CommandSource s) {
        this.send(s, "&8&l=== &6IntegratedRpgSystem &8&l===");
        this.send(s, "&e/play <minigame> [instance] &7- join the best minigame server");
        this.send(s, "&e/spectate <minigame> [instance] &7- spectate an ongoing game");
        this.send(s, "&e/irpg queue join <queue> &7- join a regular or cluster queue");
        this.send(s, "&e/irpg queue list|info|clear|leave");
        this.send(s, "&e/irpg status &7- system status");
        this.send(s, "&e/irpg reload &7- reload configuration");
        this.send(s, "&e/irpg send <player> <server> &7- send a player");
        this.send(s, "&e/irpg warp <player> <server> [world,x,y,z[,yaw,pitch]] &7- cluster warp");
        this.send(s, "&e/irpg minigame list|status|start|stop|redeploy");
        this.send(s, "&e/irpg maintenance <server> <on|off> &7- lock a server for setup");
    }

    private void status(CommandSource s) {
        this.send(s, "&8&l=== &6System Status &8&l===");
        this.send(s, "&7Queues: &e" + this.plugin.getQueueManager().getAllQueues().size());
        this.send(s, "&7Servers: &e" + this.plugin.serverNames().size());
        this.send(s, "&7Online: &e" + this.plugin.getProxy().getPlayerCount());
        this.send(s, "&7Clusters: &e" + this.plugin.getConfigManager().getClusters().size());
        this.send(s, "&7Minigame Types: &e" + this.plugin.getConfigManager().getMinigames().size());
    }

    private void handleSend(CommandSource s, String[] args) {
        if (args.length < 3) {
            this.send(s, "&7Usage: &e/irpg send <player> <server>");
        } else {
            Player p = this.plugin.getProxy().getPlayer(args[1]).orElse(null);
            if (p == null) {
                this.send(s, "&cPlayer not online.");
            } else {
                RegisteredServer info = this.plugin.getProxy().getServer(args[2]).orElse(null);
                if (info == null) {
                    this.send(s, "&cServer not found.");
                } else {
                    this.plugin.getPlayerDataManager().setTransferTarget(p.getUniqueId(), args[2]);
                    p.createConnectionRequest(info).fireAndForget();
                    this.send(s, "&aSent " + p.getUsername() + " to " + args[2]);
                }
            }
        }
    }

    private void handleWarp(CommandSource s, String[] args) {
        if (args.length < 3) {
            this.send(s, "&7Usage: &e/irpg warp <player> <server> [world,x,y,z[,yaw,pitch]]");
        } else {
            Player p = this.plugin.getProxy().getPlayer(args[1]).orElse(null);
            if (p == null) {
                this.send(s, "&cPlayer not online.");
            } else if (ProxyUtil.serverName(p) == null) {
                this.send(s, "&cPlayer is not on a server.");
            } else {
                String targetServer = args[2];
                RegisteredServer info = this.plugin.getProxy().getServer(targetServer).orElse(null);
                if (info == null) {
                    this.send(s, "&cServer not found.");
                } else {
                    String current = ProxyUtil.serverName(p);
                    ConfigManager.ClusterConfig currentCluster = this.plugin.getConfigManager().findClusterOf(current);
                    ConfigManager.ClusterConfig targetCluster = this.plugin.getConfigManager().findClusterOf(targetServer);
                    if (currentCluster != null && targetCluster != null && currentCluster.name.equals(targetCluster.name)) {
                        this.plugin.getPlayerDataManager().setTransferMarker(currentCluster.name, p.getUniqueId());
                        if (args.length > 3) {
                            this.plugin.getPlayerDataManager().setWarpLocation(currentCluster.name, p.getUniqueId(), args[3]);
                        }

                        this.plugin.getPlayerDataManager().setTransferTarget(p.getUniqueId(), targetServer);
                        p.createConnectionRequest(info).fireAndForget();
                        this.send(s, "&aWarped " + p.getUsername() + " to " + targetServer);
                    } else {
                        this.send(s, "&cBoth servers must belong to the same cluster.");
                    }
                }
            }
        }
    }

    private void handleMaintenance(CommandSource s, String[] args) {
        if (args.length < 2) {
            this.send(s, "&8&l=== &6Maintenance &8&l===");

            for (String server : this.plugin.serverNames()) {
                if (this.plugin.getServerDataManager().getGameState(server).isMaintenance()) {
                    this.send(s, "&e" + server + " &7- &6under maintenance");
                }
            }

            this.send(s, "&7Usage: &e/irpg maintenance <server> <on|off>");
        } else {
            String serverx = args[1];
            if (this.plugin.getProxy().getServer(serverx).orElse(null) == null) {
                this.send(s, "&cServer not found.");
            } else if (args.length < 3) {
                this.send(s, "&7" + serverx + " maintenance: &e" + (this.plugin.getServerDataManager().getGameState(serverx).isMaintenance() ? "on" : "off"));
            } else {
                boolean on = args[2].equalsIgnoreCase("on") || args[2].equalsIgnoreCase("true");
                if (on) {
                    this.plugin.getRedisManager().set("server:" + serverx + ":maintenance", "1");
                    this.send(s, "&6Maintenance enabled for &e" + serverx + "&7. It stops accepting players within a few seconds.");
                } else {
                    this.plugin.getRedisManager().del("server:" + serverx + ":maintenance");
                    this.send(s, "&aMaintenance disabled for &e" + serverx + "&7.");
                }
            }
        }
    }

    private void handleQueue(CommandSource s, String[] args) {
        if (args.length < 2) {
            this.send(s, "&7/irpg queue list|info|clear|join|leave");
        } else {
            String sub = args[1].toLowerCase();
            switch (sub) {
                case "list":
                    this.send(s, "&8&l=== &6Queues &8&l===");

                    for (ServerQueue qx : this.plugin.getQueueManager().getAllQueues()) {
                        this.send(s, "&e" + qx.getName() + " &7[" + qx.getType() + "] (" + qx.size() + " waiting)");
                    }
                    break;
                case "info":
                    if (args.length < 3) {
                        this.send(s, "&7Usage: &e/irpg queue info <queue>");
                        return;
                    }

                    ServerQueue q = this.plugin.getQueueManager().getQueue(args[2]);
                    if (q == null) {
                        this.send(s, "&cQueue not found.");
                        return;
                    }

                    this.send(s, "&7Queue: &e" + q.getName() + " &7[" + q.getType() + "]");
                    this.send(s, "&7Targets: &e" + q.getTargetServers());
                    this.send(s, "&7Players waiting: &e" + q.size());
                    if (q.getType() == QueueType.MINIGAME) {
                        for (String t : q.getTargetServers()) {
                            this.send(
                                s,
                                "&7- "
                                    + t
                                    + " &e"
                                    + this.plugin.getServerDataManager().getPlayerCount(t)
                                    + " &7players, state &e"
                                    + this.plugin.getServerDataManager().getGameState(t)
                            );
                        }
                    }
                    break;
                case "clear":
                    if (!s.hasPermission("integrated.admin")) {
                        this.noPerm(s);
                        return;
                    }

                    if (args.length < 3) {
                        this.send(s, "&7Usage: &e/irpg queue clear <queue>");
                        return;
                    }

                    ServerQueue qc = this.plugin.getQueueManager().getQueue(args[2]);
                    if (qc == null) {
                        this.send(s, "&cQueue not found.");
                        return;
                    }

                    qc.clear();
                    this.send(s, "&aCleared queue " + qc.getName());
                    break;
                case "join":
                    if (!(s instanceof Player)) {
                        this.send(s, "&cPlayers only.");
                        return;
                    }

                    if (args.length < 3) {
                        this.send(s, "&7Usage: &e/irpg queue join <queue>");
                        return;
                    }

                    Player pp = (Player)s;
                    this.plugin.getMessagingManager().sendEnqueueFeedback(pp, args[2], this.plugin.getQueueManager().enqueueChecked(pp, args[2]));
                    break;
                case "leave":
                    if (!(s instanceof Player)) {
                        this.send(s, "&cPlayers only.");
                        return;
                    }

                    Player ppl = (Player)s;
                    ServerQueue ql = this.plugin.getQueueManager().removePlayerFromAllQueues(ppl.getUniqueId());
                    if (ql == null) {
                        this.send(s, "&7You are not in any queue.");
                    } else {
                        this.send(s, "&7You left the queue for &e" + ql.getName());
                    }
                    break;
                default:
                    this.send(s, "&cUnknown queue subcommand.");
            }
        }
    }

    private void handleMinigame(CommandSource s, String[] args) {
        if (args.length < 2) {
            this.send(s, "&7/irpg minigame list|status|start|stop|redeploy");
        } else {
            Map<String, ConfigManager.MinigameConfig> mgs = this.plugin.getConfigManager().getMinigames();
            String sub = args[1].toLowerCase();
            switch (sub) {
                case "list":
                    this.send(s, "&8&l=== &6Minigame Types &8&l===");

                    for (ConfigManager.MinigameConfig m : mgs.values()) {
                        ServerQueue q = this.plugin.getQueueManager().getQueue(m.name);
                        int active = q == null ? 0 : q.getTargetServers().size();
                        this.send(s, "&e" + m.name + " &7- &e" + active + " &7instances " + (m.enabled ? "&a[on]" : "&c[off]"));
                    }
                    break;
                case "status":
                    if (args.length < 3) {
                        this.send(s, "&7Usage: &e/irpg minigame status <type>");
                        return;
                    }

                    ConfigManager.MinigameConfig sm = mgs.get(args[2]);
                    if (sm == null) {
                        this.send(s, "&cMinigame not found.");
                        return;
                    }

                    this.send(s, "&8&l=== &6" + sm.name + " &8&l===");
                    ServerQueue smq = this.plugin.getQueueManager().getQueue(sm.name);

                    for (String t : smq == null ? Collections.<String>emptyList() : smq.getTargetServers()) {
                        String ver = this.plugin.getServerDataManager().getTemplateVersion(t);
                        boolean live = this.plugin.getServerDataManager().hasLiveState(t);
                        this.send(
                            s,
                            "&7- "
                                + t
                                + " &e"
                                + this.plugin.getServerDataManager().getPlayerCount(t)
                                + "/"
                                + sm.maxPlayers
                                + " &7state &e"
                                + (live ? this.plugin.getServerDataManager().getGameState(t) : "OFFLINE")
                                + (ver == null ? "" : " &7template &e" + ver)
                        );
                    }
                    break;
                case "redeploy":
                    if (!s.hasPermission("integrated.admin")) {
                        this.noPerm(s);
                        return;
                    }

                    if (args.length < 3) {
                        this.send(s, "&7Usage: &e/irpg minigame redeploy <type>");
                        return;
                    }

                    ConfigManager.MinigameConfig rm = mgs.get(args[2]);
                    if (rm == null) {
                        this.send(s, "&cMinigame not found.");
                        return;
                    }

                    ServerQueue rq = this.plugin.getQueueManager().getQueue(rm.name);
                    List<String> rTargets = rq == null ? Collections.emptyList() : rq.getTargetServers();
                    if (rTargets.isEmpty()) {
                        this.send(s, "&cNo instances of " + rm.name + " found.");
                        return;
                    }

                    for (String t : rTargets) {
                        this.plugin.getServerDataManager().requestRedeploy(t);
                    }

                    this.send(
                        s,
                        "&aMarked "
                            + rTargets.size()
                            + " instance(s) of "
                            + rm.name
                            + " for redeploy. Each restarts with a fresh template once its current game ends."
                    );
                    break;
                case "start":
                    if (!s.hasPermission("integrated.admin")) {
                        this.noPerm(s);
                        return;
                    }

                    if (args.length < 3) {
                        this.send(s, "&7Usage: &e/irpg minigame start <type>");
                        return;
                    }

                    ConfigManager.MinigameConfig st = mgs.get(args[2]);
                    if (st == null) {
                        this.send(s, "&cMinigame &e" + args[2] + "&c not found in config.");
                        return;
                    }

                    boolean ok = this.plugin.getMinigameManager().launch(st);
                    if (ok) {
                        this.send(s, "&aLaunch initiated for " + st.name + ".");
                    } else {
                        String reason = this.plugin.getMinigameManager().getLastLaunchError();
                        this.send(s, "&cLaunch failed: &7" + (reason == null ? "unknown error" : reason));
                    }
                    break;
                case "stop":
                    if (!s.hasPermission("integrated.admin")) {
                        this.noPerm(s);
                        return;
                    }

                    if (args.length < 3) {
                        this.send(s, "&7Usage: &e/irpg minigame stop <server>");
                        return;
                    }

                    String target = args[2];

                    for (Entry<String, ConfigManager.MinigameConfig> e : mgs.entrySet()) {
                        for (MinigameTypeManager.Instance i : this.plugin.getMinigameManager().getTypes().instancesOf(e.getKey()).values()) {
                            if (i.serverName.equals(target)) {
                                this.plugin.getMinigameManager().terminate(e.getValue(), i);
                                this.send(s, "&aTerminated " + target);
                                return;
                            }
                        }
                    }

                    this.send(s, "&cInstance not found.");
                    break;
                default:
                    this.send(s, "&cUnknown minigame subcommand.");
            }
        }
    }

    public Iterable<String> onTabComplete(CommandSource sender, String[] args) {
        if (args.length == 1) {
            return Arrays.asList("help", "status", "reload", "send", "warp", "queue", "minigame", "maintenance");
        } else if (args.length == 2 && args[0].equalsIgnoreCase("queue")) {
            return Arrays.asList("list", "info", "clear", "join", "leave");
        } else {
            return args.length == 2 && args[0].equalsIgnoreCase("minigame")
                ? Arrays.asList("list", "status", "start", "stop", "redeploy")
                : Collections.emptyList();
        }
    }

    private void send(CommandSource s, String raw) {
        s.sendMessage(Text.of(raw.replace('&', '§')));
    }

    private void noPerm(CommandSource s) {
        this.send(s, "&cYou do not have permission.");
    }
}
