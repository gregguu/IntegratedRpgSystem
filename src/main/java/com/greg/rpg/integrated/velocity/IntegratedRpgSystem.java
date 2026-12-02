package com.greg.rpg.integrated.velocity;

import com.google.inject.Inject;
import com.greg.rpg.integrated.velocity.commands.BroadcastCommand;
import com.greg.rpg.integrated.velocity.commands.HubCommand;
import com.greg.rpg.integrated.velocity.commands.PlayCommand;
import com.greg.rpg.integrated.velocity.commands.ProxyCommands;
import com.greg.rpg.integrated.velocity.commands.SpectateCommand;
import com.greg.rpg.integrated.velocity.config.ConfigManager;
import com.greg.rpg.integrated.velocity.data.PlayerDataManager;
import com.greg.rpg.integrated.velocity.data.RedisManager;
import com.greg.rpg.integrated.velocity.data.ServerDataManager;
import com.greg.rpg.integrated.velocity.friends.PresenceManager;
import com.greg.rpg.integrated.velocity.listeners.ProxyEventListener;
import com.greg.rpg.integrated.velocity.messaging.PluginMessagingManager;
import com.greg.rpg.integrated.velocity.minigame.PterodactylMinigameManager;
import com.greg.rpg.integrated.velocity.party.PartyLifecycle;
import com.greg.rpg.integrated.velocity.party.PartyLookup;
import com.greg.rpg.integrated.velocity.queue.PriorityQueueManager;
import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.event.proxy.ProxyInitializeEvent;
import com.velocitypowered.api.event.proxy.ProxyShutdownEvent;
import com.velocitypowered.api.plugin.Plugin;
import com.velocitypowered.api.plugin.annotation.DataDirectory;
import com.velocitypowered.api.proxy.ProxyServer;
import com.velocitypowered.api.proxy.server.RegisteredServer;
import com.velocitypowered.api.proxy.server.ServerInfo;
import com.velocitypowered.api.scheduler.ScheduledTask;
import java.io.File;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.slf4j.Logger;

/**
 * Proxy side of IntegratedRpgSystem for Velocity. Same managers as the Waterfall version, same Redis keys
 * and same plugin message channel, so the server side doesn't care which proxy it's behind.
 */
@Plugin(
    id = "integratedrpgsystem",
    name = "IntegratedRpgSystem",
    version = "2.0.0",
    description = "Cross-server queue, player data, and Pterodactyl-driven minigame scaling.",
    authors = {"Greg"}
)
public class IntegratedRpgSystem {
    private static IntegratedRpgSystem instance;
    private final ProxyServer proxy;
    private final Logger logger;
    private final Path dataDirectory;
    private ConfigManager configManager;
    private RedisManager redisManager;
    private ServerDataManager serverDataManager;
    private PlayerDataManager playerDataManager;
    private PriorityQueueManager queueManager;
    private PterodactylMinigameManager minigameManager;
    private PluginMessagingManager messagingManager;
    private PresenceManager presenceManager;
    private PartyLookup partyLookup;
    private PartyLifecycle partyLifecycle;

    @Inject
    public IntegratedRpgSystem(ProxyServer proxy, Logger logger, @DataDirectory Path dataDirectory) {
        this.proxy = proxy;
        this.logger = logger;
        this.dataDirectory = dataDirectory;
    }

    @Subscribe
    public void onProxyInitialize(ProxyInitializeEvent event) {
        this.onEnable();
    }

    @Subscribe
    public void onProxyShutdown(ProxyShutdownEvent event) {
        this.onDisable();
    }

    public void onEnable() {
        instance = this;
        this.configManager = new ConfigManager(this);
        this.configManager.load();
        this.redisManager = new RedisManager(this, this.configManager.getRedisHost(), this.configManager.getRedisPort(), this.configManager.getRedisPassword());
        this.serverDataManager = new ServerDataManager(this);
        this.playerDataManager = new PlayerDataManager(this);
        this.queueManager = new PriorityQueueManager(this);
        this.minigameManager = new PterodactylMinigameManager(this);
        this.minigameManager.start();
        this.queueManager.initializeFromConfig();
        this.presenceManager = new PresenceManager(this);
        this.partyLookup = new PartyLookup(this);
        this.partyLifecycle = new PartyLifecycle(this);
        this.partyLifecycle.start();
        this.messagingManager = new PluginMessagingManager(this);
        this.messagingManager.register();
        this.proxy.getEventManager().register(this, new ProxyEventListener(this));
        new ProxyCommands(this).register(this);
        new PlayCommand(this).register(this);
        new SpectateCommand(this).register(this);
        new HubCommand(this).register(this);
        new BroadcastCommand(this).register(this);
        this.getLogger().info("IntegratedRpgSystem (Velocity) enabled.");
    }

    public void onDisable() {
        if (this.partyLifecycle != null) {
            this.partyLifecycle.shutdown();
        }

        if (this.queueManager != null) {
            this.queueManager.shutdown();
        }

        if (this.minigameManager != null) {
            this.minigameManager.shutdown();
        }

        if (this.serverDataManager != null) {
            this.serverDataManager.shutdown();
        }

        if (this.redisManager != null) {
            this.redisManager.shutdown();
        }

        this.getLogger().info("IntegratedRpgSystem (Velocity) disabled.");
    }

    public static IntegratedRpgSystem getInstance() {
        return instance;
    }

    public ProxyServer getProxy() {
        return this.proxy;
    }

    public Logger getLogger() {
        return this.logger;
    }

    public File getDataFolder() {
        return this.dataDirectory.toFile();
    }

    public InputStream getResourceAsStream(String name) {
        return this.getClass().getClassLoader().getResourceAsStream(name);
    }

    public Set<String> serverNames() {
        Set<String> names = new LinkedHashSet<>();

        for (RegisteredServer server : this.proxy.getAllServers()) {
            names.add(server.getServerInfo().getName());
        }

        return names;
    }

    // Adds a server to the proxy. Same name replaces the old one (like BungeeCord's server map did)
    public void registerServer(String name, InetSocketAddress address) {
        ServerInfo info = new ServerInfo(name, address);
        RegisteredServer existing = this.proxy.getServer(name).orElse(null);
        if (existing != null && !existing.getServerInfo().equals(info)) {
            try {
                this.proxy.unregisterServer(existing.getServerInfo());
            } catch (RuntimeException e) {
                // already removed by something else
            }
        }

        this.proxy.registerServer(info);
    }

    // Takes a server off the proxy if it's there. Players on it stay connected, same as BungeeCord
    public void unregisterServer(String name) {
        RegisteredServer existing = this.proxy.getServer(name).orElse(null);
        if (existing != null) {
            try {
                this.proxy.unregisterServer(existing.getServerInfo());
            } catch (RuntimeException e) {
                // already removed by something else
            }
        }
    }

    // Repeating task that never overlaps itself - if a run is still going (slow redis or panel call)
    // the next one gets skipped instead of starting beside it. Same as BungeeCord
    public ScheduledTask schedule(Runnable task, long delay, long period, TimeUnit unit) {
        AtomicBoolean running = new AtomicBoolean();
        return this.proxy.getScheduler().buildTask(this, () -> {
            if (running.compareAndSet(false, true)) {
                try {
                    task.run();
                } catch (Throwable t) {
                    this.logger.error("A scheduled task failed", t);
                } finally {
                    running.set(false);
                }
            }
        }).delay(delay, unit).repeat(period, unit).schedule();
    }

    public ConfigManager getConfigManager() {
        return this.configManager;
    }

    public RedisManager getRedisManager() {
        return this.redisManager;
    }

    public ServerDataManager getServerDataManager() {
        return this.serverDataManager;
    }

    public PlayerDataManager getPlayerDataManager() {
        return this.playerDataManager;
    }

    public PriorityQueueManager getQueueManager() {
        return this.queueManager;
    }

    public PterodactylMinigameManager getMinigameManager() {
        return this.minigameManager;
    }

    public PluginMessagingManager getMessagingManager() {
        return this.messagingManager;
    }

    public PresenceManager getPresenceManager() {
        return this.presenceManager;
    }

    public PartyLookup getPartyLookup() {
        return this.partyLookup;
    }

    public PartyLifecycle getPartyLifecycle() {
        return this.partyLifecycle;
    }
}
