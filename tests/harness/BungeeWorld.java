import net.md_5.bungee.api.CommandSender;
import net.md_5.bungee.api.ProxyServer;
import net.md_5.bungee.api.chat.BaseComponent;
import net.md_5.bungee.api.chat.TextComponent;
import net.md_5.bungee.api.config.ServerInfo;
import net.md_5.bungee.api.connection.PendingConnection;
import net.md_5.bungee.api.connection.ProxiedPlayer;
import net.md_5.bungee.api.connection.Server;
import net.md_5.bungee.api.event.PlayerDisconnectEvent;
import net.md_5.bungee.api.event.PluginMessageEvent;
import net.md_5.bungee.api.event.PostLoginEvent;
import net.md_5.bungee.api.event.ServerConnectEvent;
import net.md_5.bungee.api.event.ServerKickEvent;
import net.md_5.bungee.api.event.ServerSwitchEvent;
import net.md_5.bungee.api.plugin.Command;
import net.md_5.bungee.api.plugin.Listener;
import net.md_5.bungee.api.plugin.Plugin;
import net.md_5.bungee.api.plugin.PluginManager;
import net.md_5.bungee.api.plugin.TabExecutor;
import net.md_5.bungee.api.scheduler.ScheduledTask;
import net.md_5.bungee.api.scheduler.TaskScheduler;
import net.md_5.bungee.event.EventHandler;

import java.io.File;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.net.InetSocketAddress;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

/** The original plugin on a fake BungeeCord/Waterfall that fires events the way that proxy does. */
final class BungeeWorld extends World {
    private final Map<String, BServer> servers = new LinkedHashMap<>();
    private final Map<String, BPlayer> players = new LinkedHashMap<>();
    private final PluginManager pluginManager = new PluginManager();
    private final Set<String> channels = new TreeSet<>();
    private com.greg.rpg.integrated.bungee.IntegratedRpgSystem plugin;

    final class BServer implements ServerInfo {
        final String name;
        BServer(String name) { this.name = name; }
        public String getName() { return name; }
        public Collection<ProxiedPlayer> getPlayers() {
            List<ProxiedPlayer> on = new ArrayList<>();
            for (BPlayer player : players.values()) if (player.server != null && player.server.info == this) on.add(player);
            return on;
        }
    }

    final class BConnection implements Server {
        final BServer info;
        BConnection(BServer info) { this.info = info; }
        public ServerInfo getInfo() { return info; }
        public void sendData(String channel, byte[] data) { say("TO-SERVER " + info.name + " " + channel + " " + data.length); }
    }

    public static final class Profile {
        public Property[] getProperties() { return new Property[] {new Property()}; }
    }
    public static final class Property {
        public String getName() { return "textures"; }
        public String getValue() { return "skin-value"; }
        public String getSignature() { return "skin-signature"; }
    }
    public static final class Pending implements PendingConnection {
        public Profile getLoginProfile() { return new Profile(); }
    }

    final class BPlayer implements ProxiedPlayer {
        final String name; final UUID id; final Set<String> permissions = new TreeSet<>();
        BConnection server;
        BPlayer(String name, UUID id) { this.name = name; this.id = id; }
        public void connect(ServerInfo target) { BungeeWorld.this.connect(this, (BServer) target, ServerConnectEvent.Reason.PLUGIN); }
        public String getName() { return name; }
        public PendingConnection getPendingConnection() { return new Pending(); }
        public Server getServer() { return server; }
        public UUID getUniqueId() { return id; }
        public boolean hasPermission(String permission) { return permissions.contains(permission); }
        public void sendMessage(BaseComponent message) { say("MSG " + name + ": " + plain(((TextComponent) message).text)); }
    }

    private final CommandSender console = new CommandSender() {
        public String getName() { return "CONSOLE"; }
        public boolean hasPermission(String permission) { return true; }
        public void sendMessage(BaseComponent message) { say("MSG CONSOLE: " + plain(((TextComponent) message).text)); }
    };

    private final ProxyServer proxy = new ProxyServer() {
        public ServerInfo constructServerInfo(String name, InetSocketAddress address, String motd, boolean restricted) { return new BServer(name); }
        public int getOnlineCount() { return players.size(); }
        public ProxiedPlayer getPlayer(String name) { return players.get(name.toLowerCase(Locale.ROOT)); }
        public ProxiedPlayer getPlayer(UUID uuid) {
            for (BPlayer player : players.values()) if (player.id.equals(uuid)) return player;
            return null;
        }
        public Collection<ProxiedPlayer> getPlayers() { return new ArrayList<>(players.values()); }
        public PluginManager getPluginManager() { return pluginManager; }
        public TaskScheduler getScheduler() {
            return (owner, task, delay, period, unit) -> {
                boolean[] flag = new boolean[1];
                tasks.add(task);
                cancelled.add(flag);
                return () -> flag[0] = true;
            };
        }
        public ServerInfo getServerInfo(String name) { return servers.get(name.toLowerCase(Locale.ROOT)); }
        @SuppressWarnings({"unchecked", "rawtypes"})
        public Map<String, ServerInfo> getServers() { return (Map) new NamedServers(); }
        public void registerChannel(String channel) { channels.add(channel); }
    };

    // proxy's server map - case insensitive lookups, listed under the configured names
    private final class NamedServers extends java.util.AbstractMap<String, BServer> {
        public Set<Map.Entry<String, BServer>> entrySet() {
            Map<String, BServer> named = new LinkedHashMap<>();
            for (BServer server : servers.values()) named.put(server.name, server);
            return named.entrySet();
        }
        public BServer put(String name, BServer server) {
            say("REGISTER " + name);
            return servers.put(name.toLowerCase(Locale.ROOT), server);
        }
        public BServer remove(Object name) {
            say("UNREGISTER " + name);
            return servers.remove(String.valueOf(name).toLowerCase(Locale.ROOT));
        }
    }

    String kind() { return "BungeeCord"; }

    void start(File dataFolder) {
        Logger logger = Logger.getAnonymousLogger();
        logger.setUseParentHandlers(false);
        logger.addHandler(new Handler() {
            public void publish(LogRecord record) {
                if (record.getLevel().intValue() >= Level.WARNING.intValue()) say("LOG " + (record.getLevel() == Level.SEVERE ? "ERROR" : "WARN") + ": " + record.getMessage());
            }
            public void flush() { }
            public void close() { }
        });
        Plugin.nextProxy = proxy;
        Plugin.nextLogger = logger;
        Plugin.nextDataFolder = dataFolder;
        plugin = new com.greg.rpg.integrated.bungee.IntegratedRpgSystem();
        plugin.onEnable();
    }

    void stop() { plugin.onDisable(); }

    Object configManager() { return plugin.getConfigManager(); }

    Collection<String> servers() {
        List<String> names = new ArrayList<>();
        for (BServer server : servers.values()) names.add(server.name);
        return names;
    }

    void addServer(String name) { servers.put(name.toLowerCase(Locale.ROOT), new BServer(name)); }

    private void fire(Object event) {
        for (Listener listener : new ArrayList<>(pluginManager.listeners)) {
            for (Method method : listener.getClass().getMethods()) {
                if (method.isAnnotationPresent(EventHandler.class) && method.getParameterTypes()[0] == event.getClass()) {
                    try {
                        method.invoke(listener, event);
                    } catch (InvocationTargetException e) {
                        say("EVENT-ERROR " + e.getCause());
                    } catch (IllegalAccessException e) {
                        throw new RuntimeException(e);
                    }
                }
            }
        }
    }

    private BPlayer player(String name) { return players.get(name.toLowerCase(Locale.ROOT)); }

    void join(String name, UUID id, String defaultServer, String... permissions) {
        BPlayer player = new BPlayer(name, id);
        player.permissions.addAll(Arrays.asList(permissions));
        players.put(name.toLowerCase(Locale.ROOT), player);
        say("JOIN " + name);
        fire(new PostLoginEvent(player));
        connect(player, servers.get(defaultServer.toLowerCase(Locale.ROOT)), ServerConnectEvent.Reason.JOIN_PROXY);
    }

    void connect(String player, String server) {
        connect(player(player), servers.get(server.toLowerCase(Locale.ROOT)), ServerConnectEvent.Reason.COMMAND);
    }

    private void connect(BPlayer player, BServer target, ServerConnectEvent.Reason reason) {
        pause();
        ServerConnectEvent event = new ServerConnectEvent(player, target, reason);
        fire(event);
        if (event.isCancelled()) {
            say("CANCELLED " + player.name + " -> " + target.name);
            return;
        }
        BServer actual = (BServer) event.getTarget();
        if (player.server != null && player.server.info == actual) {
            say("ALREADY " + player.name + " on " + actual.name);
            return;
        }
        if (down.contains(actual.name)) {
            ServerKickEvent kick = new ServerKickEvent(player, actual);
            fire(kick);
            if (kick.isCancelled() && kick.getCancelServer() != null) {
                connect(player, (BServer) kick.getCancelServer(), ServerConnectEvent.Reason.KICK_REDIRECT);
            } else if (player.server != null) {
                say("REFUSED " + player.name + " by " + actual.name);
            } else {
                say("DISCONNECTED " + player.name);
                quit(player.name);
            }
            return;
        }
        player.server = new BConnection(actual);
        say("CONNECT " + player.name + " -> " + actual.name);
        fire(new ServerSwitchEvent(player));
    }

    void kick(String name) {
        BPlayer player = player(name);
        say("KICKED " + name + " from " + player.server.info.name);
        ServerKickEvent kick = new ServerKickEvent(player, player.server.info);
        fire(kick);
        if (kick.isCancelled() && kick.getCancelServer() != null) {
            connect(player, (BServer) kick.getCancelServer(), ServerConnectEvent.Reason.KICK_REDIRECT);
        } else {
            say("DISCONNECTED " + name);
            quit(name);
        }
    }

    void quit(String name) {
        BPlayer player = player(name);
        if (player == null) return;
        say("QUIT " + name);
        fire(new PlayerDisconnectEvent(player));
        players.remove(name.toLowerCase(Locale.ROOT));
    }

    private Command find(String label) {
        for (Command command : pluginManager.commands) {
            if (command.getName().equalsIgnoreCase(label)) return command;
            for (String alias : command.getAliases()) if (alias.equalsIgnoreCase(label)) return command;
        }
        return null;
    }

    private CommandSender sender(String name) { return name.equals("CONSOLE") ? console : player(name); }

    void command(String senderName, String line) {
        say("COMMAND " + senderName + ": /" + line);
        CommandSender sender = sender(senderName);
        String[] split = line.split(" ", -1);
        Command command = find(split[0]);
        if (command == null) {
            say("UNKNOWN-COMMAND");
        } else if (!command.hasPermission(sender)) {
            sender.sendMessage(new TextComponent("§cYou do not have permission to execute this command!"));
        } else {
            command.execute(sender, Arrays.copyOfRange(split, 1, split.length));
        }
    }

    void tab(String senderName, String line) {
        CommandSender sender = sender(senderName);
        String[] split = line.split(" ", -1);
        Command command = find(split[0]);
        List<String> results = new ArrayList<>();
        if (command != null && command.hasPermission(sender) && line.contains(" ") && command instanceof TabExecutor) {
            for (String suggestion : ((TabExecutor) command).onTabComplete(sender, Arrays.copyOfRange(split, 1, split.length))) results.add(suggestion);
        }
        say("TAB " + senderName + ": /" + line + " -> " + results);
    }

    void serverMessage(String viaPlayer, byte[] data) {
        BPlayer player = player(viaPlayer);
        PluginMessageEvent event = new PluginMessageEvent(player.server, player, "rpg:integrated", data);
        fire(event);
        if (!event.isCancelled()) say("PASSED-ON to " + viaPlayer);
    }

    void clientMessage(String name, byte[] data) {
        BPlayer player = player(name);
        PluginMessageEvent event = new PluginMessageEvent(player, player.server, "rpg:integrated", data);
        fire(event);
        if (!event.isCancelled()) say("PASSED-ON to server");
    }

    String serverOf(String name) {
        BPlayer player = player(name);
        return player == null ? "(offline)" : player.server == null ? "(none)" : player.server.info.name;
    }
}
