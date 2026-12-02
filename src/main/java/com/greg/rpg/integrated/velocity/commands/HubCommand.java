package com.greg.rpg.integrated.velocity.commands;

import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.server.RegisteredServer;
import com.velocitypowered.api.command.CommandSource;
import com.greg.rpg.integrated.velocity.util.Text;
import com.greg.rpg.integrated.velocity.util.ProxyUtil;
import com.greg.rpg.integrated.velocity.IntegratedRpgSystem;
import com.greg.rpg.integrated.velocity.queue.PriorityQueueManager;
import com.greg.rpg.integrated.velocity.queue.ServerQueue;
import java.util.HashMap;
import java.util.Map;

public class HubCommand extends ProxyCommand {
    private final IntegratedRpgSystem plugin;

    public HubCommand(IntegratedRpgSystem plugin) {
        super("hub", null, new String[]{"lobby", "leave"});
        this.plugin = plugin;
    }

    public void execute(CommandSource sender, String[] args) {
        if (!(sender instanceof Player)) {
            sender.sendMessage(Text.of("§cPlayers only."));
        } else {
            Player p = (Player)sender;
            String hubQueueName = this.plugin.getConfigManager().getHubQueue();
            ServerQueue q = this.plugin.getQueueManager().getHubQueue();
            if (q == null) {
                Map<String, String> ph = new HashMap<>();
                ph.put("queue", hubQueueName);
                p.sendMessage(Text.of(color(this.plugin.getConfigManager().getMessage("queue_not_found", "&cQueue &a%queue%&c not found.", ph))));
            } else {
                String current = ProxyUtil.serverName(p) == null ? null : ProxyUtil.serverName(p);
                if (current != null && q.getTargetServers().contains(current)) {
                    p.sendMessage(Text.of(color(this.plugin.getConfigManager().getMessage("hub_already", "&cYou are already in the hub.", null))));
                } else {
                    this.plugin.getQueueManager().removePlayerFromAllQueues(p.getUniqueId());
                    String target = this.plugin.getQueueManager().resolveHub(p);
                    if (target != null) {
                        RegisteredServer info = this.plugin.getProxy().getServer(target).orElse(null);
                        if (info != null) {
                            Map<String, String> ph = new HashMap<>();
                            ph.put("server", target);
                            ph.put("queue", hubQueueName);
                            this.plugin.getPlayerDataManager().setTransferTarget(p.getUniqueId(), target);
                            p.sendMessage(Text.of(color(this.plugin.getConfigManager().getMessage("sending", "&7Sending you to &a%server%&7...", ph))));
                            p.createConnectionRequest(info).fireAndForget();
                            return;
                        }
                    }

                    PriorityQueueManager.EnqueueResult res = this.plugin.getQueueManager().enqueueChecked(p, hubQueueName);
                    this.plugin.getMessagingManager().sendEnqueueFeedback(p, hubQueueName, res);
                }
            }
        }
    }

    private static String color(String s) {
        return s.replace('&', '§');
    }
}
