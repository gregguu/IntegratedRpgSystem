package com.greg.rpg.integrated.velocity.commands;

import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.command.CommandSource;
import com.greg.rpg.integrated.velocity.util.Text;
import com.greg.rpg.integrated.velocity.util.ProxyUtil;
import com.greg.rpg.integrated.velocity.IntegratedRpgSystem;
import com.greg.rpg.integrated.velocity.config.ConfigManager;
import com.greg.rpg.integrated.velocity.queue.QueueType;
import com.greg.rpg.integrated.velocity.queue.ServerQueue;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

public class BroadcastCommand extends ProxyCommand {
    private final IntegratedRpgSystem plugin;

    public BroadcastCommand(IntegratedRpgSystem plugin) {
        super("broadcast", "integrated.broadcast", new String[]{"bc", "alert"});
        this.plugin = plugin;
    }

    public void execute(CommandSource sender, String[] args) {
        if (args.length == 0) {
            this.send(sender, "&7Usage: &e/broadcast [server|cluster|minigame] <message>");
            this.send(sender, "&7Targets: &e" + String.join("&7, &e", this.knownTargets()));
        } else {
            String first = args[0].toLowerCase(Locale.ROOT);
            Set<String> targets = this.resolveTargets(first);
            String label = first;
            int messageStart = 0;
            if (targets == null) {
                targets = null;
                label = "everyone";
            } else {
                messageStart = 1;
                if (args.length < 2) {
                    this.send(sender, "&7Usage: &e/broadcast " + args[0] + " <message>");
                    return;
                }
            }

            StringBuilder sb = new StringBuilder();

            for (int i = messageStart; i < args.length; i++) {
                if (sb.length() > 0) {
                    sb.append(' ');
                }

                sb.append(args[i]);
            }

            String message = sb.toString();
            if (message.trim().isEmpty()) {
                this.send(sender, "&cNothing to broadcast.");
            } else {
                Map<String, String> ph = new HashMap<>();
                ph.put("message", message);
                ph.put("sender", ProxyUtil.name(sender));
                String rendered = color(this.plugin.getConfigManager().getMessage("broadcast_format", "&8[&cBroadcast&8] &f%message%", ph));
                int delivered = 0;

                for (Player p : this.plugin.getProxy().getAllPlayers()) {
                    if (targets == null || ProxyUtil.serverName(p) != null && targets.contains(ProxyUtil.serverName(p))) {
                        p.sendMessage(Text.of(rendered));
                        delivered++;
                    }
                }

                Map<String, String> ph2 = new HashMap<>();
                ph2.put("count", String.valueOf(delivered));
                ph2.put("target", label);
                this.send(sender, this.plugin.getConfigManager().getMessage("broadcast_sent", "&7Broadcast sent to &e%count%&7 player(s) on &e%target%&7.", ph2));
            }
        }
    }

    private Set<String> resolveTargets(String name) {
        if (!name.equals("global") && !name.equals("all") && !name.equals("*")) {
            ConfigManager cfg = this.plugin.getConfigManager();

            for (String server : this.plugin.serverNames()) {
                if (server.equalsIgnoreCase(name)) {
                    Set<String> out = new HashSet<>();
                    out.add(server);
                    return out;
                }
            }

            for (ConfigManager.ClusterConfig cluster : cfg.getClusters().values()) {
                if (cluster.name.equalsIgnoreCase(name)) {
                    return new HashSet<>(cluster.servers);
                }
            }

            for (ConfigManager.MinigameConfig mg : cfg.getMinigames().values()) {
                if (mg.name.equalsIgnoreCase(name)) {
                    ServerQueue q = this.plugin.getQueueManager().getQueue(mg.name);
                    Set<String> out = new HashSet<>(mg.staticServers);
                    if (q != null && q.getType() == QueueType.MINIGAME) {
                        out.addAll(q.getTargetServers());
                    }

                    return out;
                }
            }

            return null;
        } else {
            return null;
        }
    }

    private List<String> knownTargets() {
        List<String> out = new ArrayList<>();
        out.add("global");
        out.addAll(this.plugin.serverNames());

        for (ConfigManager.ClusterConfig c : this.plugin.getConfigManager().getClusters().values()) {
            out.add(c.name);
        }

        for (ConfigManager.MinigameConfig m : this.plugin.getConfigManager().getMinigames().values()) {
            out.add(m.name);
        }

        return out;
    }

    public Iterable<String> onTabComplete(CommandSource sender, String[] args) {
        if (args.length != 1) {
            return new ArrayList<>();
        } else {
            List<String> out = new ArrayList<>();
            String prefix = args[0].toLowerCase(Locale.ROOT);

            for (String t : this.knownTargets()) {
                if (t.toLowerCase(Locale.ROOT).startsWith(prefix)) {
                    out.add(t);
                }
            }

            return out;
        }
    }

    private void send(CommandSource s, String raw) {
        s.sendMessage(Text.of(color(raw)));
    }

    private static String color(String s) {
        return s.replace('&', '§');
    }
}
