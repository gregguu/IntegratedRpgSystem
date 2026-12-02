package com.greg.rpg.integrated.velocity.commands;

import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.command.CommandSource;
import com.greg.rpg.integrated.velocity.util.Text;
import com.greg.rpg.integrated.velocity.IntegratedRpgSystem;
import com.greg.rpg.integrated.velocity.config.ConfigManager;
import com.greg.rpg.integrated.velocity.queue.QueueType;
import com.greg.rpg.integrated.velocity.queue.ServerQueue;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

public class PlayCommand extends ProxyCommand {
    private final IntegratedRpgSystem plugin;

    public PlayCommand(IntegratedRpgSystem plugin) {
        super("play", null, new String[0]);
        this.plugin = plugin;
    }

    public void execute(CommandSource sender, String[] args) {
        if (!(sender instanceof Player)) {
            sender.sendMessage(Text.of("§cPlayers only."));
        } else {
            Player p = (Player)sender;
            if (args.length == 0) {
                p.sendMessage(Text.of("§7Usage: §e/play <minigame> [instance]"));
                this.listTypes(p);
            } else {
                String type = args[0].toLowerCase(Locale.ROOT);
                String instance = args.length > 1 ? args[1] : null;
                this.plugin.getMessagingManager().sendEnqueueFeedback(p, type, this.plugin.getQueueManager().enqueueMinigame(p, type, instance));
            }
        }
    }

    private void listTypes(Player p) {
        StringBuilder sb = new StringBuilder("§7Available: §e");
        boolean first = true;

        for (ConfigManager.MinigameConfig m : this.plugin.getConfigManager().getMinigames().values()) {
            if (m.enabled) {
                if (!first) {
                    sb.append("§7, §e");
                }

                sb.append(m.name);
                first = false;
            }
        }

        if (first) {
            sb.append("§cnone");
        }

        p.sendMessage(Text.of(sb.toString()));
    }

    public Iterable<String> onTabComplete(CommandSource sender, String[] args) {
        if (args.length == 1) {
            List<String> out = new ArrayList<>();

            for (ConfigManager.MinigameConfig m : this.plugin.getConfigManager().getMinigames().values()) {
                if (m.enabled && m.name.toLowerCase(Locale.ROOT).startsWith(args[0].toLowerCase(Locale.ROOT))) {
                    out.add(m.name);
                }
            }

            return out;
        } else {
            if (args.length == 2) {
                ServerQueue q = this.plugin.getQueueManager().getQueue(args[0].toLowerCase(Locale.ROOT));
                if (q != null && q.getType() == QueueType.MINIGAME) {
                    List<String> out = new ArrayList<>();

                    for (String s : q.getTargetServers()) {
                        if (s.toLowerCase(Locale.ROOT).startsWith(args[1].toLowerCase(Locale.ROOT))) {
                            out.add(s);
                        }
                    }

                    return out;
                }
            }

            return Collections.emptyList();
        }
    }
}
