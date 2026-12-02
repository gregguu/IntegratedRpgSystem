import com.velocitypowered.api.command.Command;
import com.velocitypowered.api.command.CommandManager;
import com.velocitypowered.api.command.CommandMeta;
import com.velocitypowered.api.command.CommandSource;
import com.velocitypowered.api.command.SimpleCommand;
import com.velocitypowered.api.event.EventManager;
import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.event.connection.DisconnectEvent;
import com.velocitypowered.api.event.connection.PluginMessageEvent;
import com.velocitypowered.api.event.connection.PostLoginEvent;
import com.velocitypowered.api.event.player.KickedFromServerEvent;
import com.velocitypowered.api.event.player.PlayerChooseInitialServerEvent;
import com.velocitypowered.api.event.player.ServerConnectedEvent;
import com.velocitypowered.api.event.player.ServerPreConnectEvent;
import com.velocitypowered.api.proxy.ConnectionRequestBuilder;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ProxyServer;
import com.velocitypowered.api.proxy.ServerConnection;
import com.velocitypowered.api.proxy.messages.ChannelIdentifier;
import com.velocitypowered.api.proxy.messages.ChannelRegistrar;
import com.velocitypowered.api.proxy.server.RegisteredServer;
import com.velocitypowered.api.proxy.server.ServerInfo;
import com.velocitypowered.api.scheduler.ScheduledTask;
import com.velocitypowered.api.scheduler.Scheduler;
import com.velocitypowered.api.util.GameProfile;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.slf4j.Logger;

import java.io.File;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.net.InetSocketAddress;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

/**
 * The port on a fake Velocity that fires events in the same order Velocity's source does (ConnectedPlayer,
 * AuthSessionHandler). Real API classes and event objects, only the proxy internals are faked.
 */
final class VelocityWorld extends World {
    private final Map<String, VServer> servers = new LinkedHashMap<>();
    private final Map<String, VPlayer> players = new LinkedHashMap<>();
    private final List<Object> listeners = new ArrayList<>();
    private final Map<String, SimpleCommand> commands = new LinkedHashMap<>();
    private final Set<String> channels = new TreeSet<>();
    private com.greg.rpg.integrated.velocity.IntegratedRpgSystem plugin;

    // Interface implemented on the spot, anything the plugin calls that isn't here fails loudly
    @SuppressWarnings("unchecked")
    private static <T> T fake(Class<T> type, String label, InvocationHandler calls) {
        return (T) Proxy.newProxyInstance(VelocityWorld.class.getClassLoader(), new Class<?>[] {type}, (self, method, args) -> {
            switch (method.getName()) {
                case "equals": return self == args[0];
                case "hashCode": return System.identityHashCode(self);
                case "toString": return label;
                default:
                    Object result = calls.invoke(self, method, args == null ? new Object[0] : args);
                    if (result == MISSING) throw new UnsupportedOperationException(type.getSimpleName() + "." + method.getName() + " is not provided by the test proxy");
                    return result;
            }
        });
    }

    private static final Object MISSING = new Object();

    private static String text(Component component) {
        return PlainTextComponentSerializer.plainText().serialize(component);
    }

    final class VServer {
        final String name;
        final ServerInfo info;
        final RegisteredServer registered;
        VServer(ServerInfo serverInfo) {
            this.name = serverInfo.getName();
            this.info = serverInfo;
            this.registered = fake(RegisteredServer.class, "server " + name, (self, method, args) -> {
                switch (method.getName()) {
                    case "getServerInfo": return info;
                    case "getPlayersConnected": {
                        List<Player> on = new ArrayList<>();
                        for (VPlayer player : players.values()) if (player.current == this) on.add(player.handle);
                        return on;
                    }
                    default: return MISSING;
                }
            });
        }
    }

    final class VPlayer {
        final String name; final UUID id; final Set<String> permissions = new TreeSet<>();
        VServer current;
        final Player handle;
        VPlayer(String name, UUID id) {
            this.name = name;
            this.id = id;
            this.handle = fake(Player.class, "player " + name, (self, method, args) -> {
                switch (method.getName()) {
                    case "getUniqueId": return id;
                    case "getUsername": return name;
                    case "hasPermission": return permissions.contains((String) args[0]);
                    case "getCurrentServer": return current == null ? Optional.empty() : Optional.of(connection(this, current));
                    case "sendMessage":
                        if (args.length == 1 && args[0] instanceof Component) {
                            say("MSG " + name + ": " + text((Component) args[0]));
                            return null;
                        }
                        return MISSING;
                    case "createConnectionRequest": {
                        VServer target = server((RegisteredServer) args[0]);
                        return fake(ConnectionRequestBuilder.class, "request", (request, m, a) -> {
                            if (m.getName().equals("fireAndForget")) {
                                VelocityWorld.this.connect(this, target, current);
                                return null;
                            }
                            return MISSING;
                        });
                    }
                    case "getGameProfileProperties":
                        return List.of(new GameProfile.Property("textures", "skin-value", "skin-signature"));
                    default: return MISSING;
                }
            });
        }
    }

    private ServerConnection connection(VPlayer player, VServer server) {
        return fake(ServerConnection.class, "connection", (self, method, args) -> {
            switch (method.getName()) {
                case "getServerInfo": return server.info;
                case "getServer": return server.registered;
                case "getPlayer": return player.handle;
                case "sendPluginMessage":
                    say("TO-SERVER " + server.name + " " + ((ChannelIdentifier) args[0]).getId() + " " + ((byte[]) args[1]).length);
                    return true;
                default: return MISSING;
            }
        });
    }

    private VServer server(RegisteredServer registered) {
        for (VServer server : servers.values()) if (server.registered == registered) return server;
        throw new IllegalStateException("not a server of this proxy: " + registered);
    }

    private final CommandSource console = fake(CommandSource.class, "console", (self, method, args) -> {
        switch (method.getName()) {
            case "hasPermission": return true;
            case "sendMessage":
                if (args.length == 1 && args[0] instanceof Component) {
                    say("MSG CONSOLE: " + text((Component) args[0]));
                    return null;
                }
                return MISSING;
            default: return MISSING;
        }
    });

    private final ProxyServer proxy = fake(ProxyServer.class, "proxy", (self, method, args) -> {
        switch (method.getName()) {
            case "getPlayer":
                if (args[0] instanceof UUID) {
                    for (VPlayer player : players.values()) if (player.id.equals(args[0])) return Optional.of(player.handle);
                    return Optional.empty();
                } else {
                    VPlayer player = players.get(((String) args[0]).toLowerCase(Locale.US));
                    return player == null ? Optional.empty() : Optional.of(player.handle);
                }
            case "getAllPlayers": {
                List<Player> all = new ArrayList<>();
                for (VPlayer player : players.values()) all.add(player.handle);
                return all;
            }
            case "getPlayerCount": return players.size();
            case "getServer": {
                VServer server = servers.get(((String) args[0]).toLowerCase(Locale.US));
                return server == null ? Optional.empty() : Optional.of(server.registered);
            }
            case "getAllServers": {
                List<RegisteredServer> all = new ArrayList<>();
                for (VServer server : servers.values()) all.add(server.registered);
                return all;
            }
            case "registerServer": {
                // ServerMap.register: same name + same address = same server, another address gets refused
                ServerInfo info = (ServerInfo) args[0];
                VServer existing = servers.get(info.getName().toLowerCase(Locale.US));
                if (existing != null && !existing.info.equals(info)) throw new IllegalArgumentException("Server with name " + info.getName() + " already registered");
                if (existing != null) return existing.registered;
                say("REGISTER " + info.getName());
                VServer created = new VServer(info);
                servers.put(info.getName().toLowerCase(Locale.US), created);
                return created.registered;
            }
            case "unregisterServer": {
                ServerInfo info = (ServerInfo) args[0];
                VServer existing = servers.get(info.getName().toLowerCase(Locale.US));
                if (existing == null) throw new IllegalArgumentException("Server with name " + info.getName() + " is not registered!");
                if (!existing.info.equals(info)) throw new IllegalArgumentException("Trying to remove server with differing information");
                say("UNREGISTER " + info.getName());
                servers.remove(info.getName().toLowerCase(Locale.US));
                return null;
            }
            case "getEventManager":
                return fake(EventManager.class, "events", (events, m, a) -> {
                    if (m.getName().equals("register") && a.length == 2) {
                        listeners.add(a[1]);
                        return null;
                    }
                    return MISSING;
                });
            case "getCommandManager":
                return fake(CommandManager.class, "commands", (manager, m, a) -> {
                    if (m.getName().equals("metaBuilder") && a[0] instanceof String) return metaBuilder((String) a[0]);
                    if (m.getName().equals("register") && a.length == 2) {
                        for (String alias : ((CommandMeta) a[0]).getAliases()) commands.put(alias.toLowerCase(Locale.ROOT), (SimpleCommand) (Command) a[1]);
                        return null;
                    }
                    return MISSING;
                });
            case "getScheduler":
                return fake(Scheduler.class, "scheduler", (scheduler, m, a) -> {
                    if (m.getName().equals("buildTask") && a[1] instanceof Runnable) return taskBuilder((Runnable) a[1]);
                    return MISSING;
                });
            case "getChannelRegistrar":
                return fake(ChannelRegistrar.class, "channels", (registrar, m, a) -> {
                    if (m.getName().equals("register")) {
                        for (ChannelIdentifier identifier : (ChannelIdentifier[]) a[0]) channels.add(identifier.getId());
                        return null;
                    }
                    return MISSING;
                });
            default: return MISSING;
        }
    });

    private CommandMeta.Builder metaBuilder(String name) {
        List<String> aliases = new ArrayList<>(List.of(name));
        CommandMeta.Builder[] builder = new CommandMeta.Builder[1];
        builder[0] = fake(CommandMeta.Builder.class, "meta builder", (self, method, args) -> {
            switch (method.getName()) {
                case "aliases": aliases.addAll(Arrays.asList((String[]) args[0])); return builder[0];
                case "plugin": return builder[0];
                case "build":
                    return fake(CommandMeta.class, "meta", (meta, m, a) -> m.getName().equals("getAliases") ? aliases : MISSING);
                default: return MISSING;
            }
        });
        return builder[0];
    }

    private Scheduler.TaskBuilder taskBuilder(Runnable task) {
        Scheduler.TaskBuilder[] builder = new Scheduler.TaskBuilder[1];
        builder[0] = fake(Scheduler.TaskBuilder.class, "task builder", (self, method, args) -> {
            switch (method.getName()) {
                case "delay": case "repeat": return builder[0];
                case "schedule": {
                    boolean[] flag = new boolean[1];
                    tasks.add(task);
                    cancelled.add(flag);
                    return fake(ScheduledTask.class, "task", (scheduled, m, a) -> {
                        if (m.getName().equals("cancel")) {
                            flag[0] = true;
                            return null;
                        }
                        return MISSING;
                    });
                }
                default: return MISSING;
            }
        });
        return builder[0];
    }

    String kind() { return "Velocity"; }

    void start(File dataFolder) {
        Logger logger = fake(Logger.class, "logger", (self, method, args) -> {
            switch (method.getName()) {
                case "info": case "debug": return null;
                case "warn": say("LOG WARN: " + args[0]); return null;
                case "error": say("LOG ERROR: " + args[0] + (args.length > 1 ? " " + args[1] : "")); return null;
                default: return MISSING;
            }
        });
        plugin = new com.greg.rpg.integrated.velocity.IntegratedRpgSystem(proxy, logger, dataFolder.toPath());
        plugin.onEnable();
    }

    void stop() { plugin.onDisable(); }

    Object configManager() { return plugin.getConfigManager(); }

    Collection<String> servers() {
        return new ArrayList<>(plugin.serverNames());
    }

    void addServer(String name) {
        servers.put(name.toLowerCase(Locale.US), new VServer(new ServerInfo(name, InetSocketAddress.createUnresolved(name, 25565))));
    }

    private void fire(Object event) {
        for (Object listener : new ArrayList<>(listeners)) {
            for (Method method : listener.getClass().getMethods()) {
                if (method.isAnnotationPresent(Subscribe.class) && method.getParameterTypes()[0] == event.getClass()) {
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

    private VPlayer player(String name) { return players.get(name.toLowerCase(Locale.US)); }

    // AuthSessionHandler: PostLoginEvent, then connectToInitialServer
    void join(String name, UUID id, String defaultServer, String... permissions) {
        VPlayer player = new VPlayer(name, id);
        player.permissions.addAll(Arrays.asList(permissions));
        players.put(name.toLowerCase(Locale.US), player);
        say("JOIN " + name);
        fire(new PostLoginEvent(player.handle));
        PlayerChooseInitialServerEvent choose = new PlayerChooseInitialServerEvent(player.handle, servers.get(defaultServer.toLowerCase(Locale.US)).registered);
        fire(choose);
        Optional<RegisteredServer> first = choose.getInitialServer();
        if (first.isEmpty()) {
            say("DISCONNECTED " + name);
            quit(name);
        } else {
            connect(player, server(first.get()), null);
        }
    }

    void connect(String player, String server) {
        VPlayer p = player(player);
        connect(p, servers.get(server.toLowerCase(Locale.US)), p.current);
    }

    private enum Outcome { SUCCESS, ALREADY, CANCELLED, FAILED }

    // ConnectedPlayer.ConnectionRequestBuilderImpl.internalConnect and what comes after
    private Outcome connect(VPlayer player, VServer target, VServer previous) {
        pause();
        if (player.current == target) {
            say("ALREADY " + player.name + " on " + target.name);
            return Outcome.ALREADY;
        }
        ServerPreConnectEvent event = new ServerPreConnectEvent(player.handle, target.registered, previous == null ? null : previous.registered);
        fire(event);
        Optional<RegisteredServer> destination = event.getResult().getServer();
        if (destination.isEmpty()) {
            say("CANCELLED " + player.name + " -> " + target.name);
            return Outcome.CANCELLED;
        }
        VServer actual = server(destination.get());
        if (player.current == actual) {
            say("ALREADY " + player.name + " on " + actual.name);
            return Outcome.ALREADY;
        }
        if (down.contains(actual.name)) {
            kicked(player, actual);
            return Outcome.FAILED;
        }
        fire(new ServerConnectedEvent(player.handle, actual.registered, previous == null ? null : previous.registered));
        player.current = actual;
        say("CONNECT " + player.name + " -> " + actual.name);
        return Outcome.SUCCESS;
    }

    // ConnectedPlayer.handleConnectionException and handleKickEvent
    private void kicked(VPlayer player, VServer from) {
        boolean kickedFromCurrent = player.current == null || player.current == from;
        Component friendly = Component.text("(the proxy's own kick message)");
        KickedFromServerEvent.ServerKickResult result = kickedFromCurrent
                ? KickedFromServerEvent.DisconnectPlayer.create(friendly)   // no other server to try
                : KickedFromServerEvent.Notify.create(friendly);
        KickedFromServerEvent event = new KickedFromServerEvent(player.handle, from.registered, Component.text("kicked"), !kickedFromCurrent, result);
        fire(event);
        VServer previous = player.current;
        if (kickedFromCurrent) player.current = null;
        KickedFromServerEvent.ServerKickResult decided = event.getResult();
        if (decided instanceof KickedFromServerEvent.DisconnectPlayer) {
            say("DISCONNECTED " + player.name);
            quit(player.name);
        } else if (decided instanceof KickedFromServerEvent.RedirectPlayer redirect) {
            Outcome outcome = connect(player, server(redirect.getServer()), previous);
            if (outcome == Outcome.SUCCESS) {
                Component message = redirect.getMessageComponent();
                if (message == null) message = friendly;
                if (message != Component.empty()) say("MSG " + player.name + ": " + text(message));
            } else if (outcome == Outcome.CANCELLED) {
                say("DISCONNECTED " + player.name);
                quit(player.name);
            }
        } else if (decided instanceof KickedFromServerEvent.Notify notify) {
            if (event.kickedDuringServerConnect() && previous != null) {
                if (notify.getMessageComponent() == friendly) say("REFUSED " + player.name + " by " + from.name);
                else say("MSG " + player.name + ": " + text(notify.getMessageComponent()));
            } else {
                say("DISCONNECTED " + player.name);
                quit(player.name);
            }
        }
    }

    void kick(String name) {
        VPlayer player = player(name);
        say("KICKED " + name + " from " + player.current.name);
        kicked(player, player.current);
    }

    // ConnectedPlayer.teardown
    void quit(String name) {
        VPlayer player = player(name);
        if (player == null) return;
        say("QUIT " + name);
        DisconnectEvent.LoginStatus status = player.current == null ? DisconnectEvent.LoginStatus.PRE_SERVER_JOIN : DisconnectEvent.LoginStatus.SUCCESSFUL_LOGIN;
        players.remove(name.toLowerCase(Locale.US));
        fire(new DisconnectEvent(player.handle, status));
    }

    private CommandSource sender(String name) { return name.equals("CONSOLE") ? console : player(name).handle; }

    // Splits the words after the command like Velocity's StringArrayArgumentType
    private static String[] arguments(String line) {
        int space = line.indexOf(' ');
        String rest = space < 0 ? "" : line.substring(space + 1);
        return rest.isEmpty() ? new String[0] : rest.split(" ", -1);
    }

    private SimpleCommand.Invocation invocation(String senderName, String line) {
        String alias = line.split(" ", -1)[0];
        return fake(SimpleCommand.Invocation.class, "invocation", (self, method, args) -> {
            switch (method.getName()) {
                case "source": return sender(senderName);
                case "arguments": return arguments(line);
                case "alias": return alias;
                default: return MISSING;
            }
        });
    }

    void command(String senderName, String line) {
        say("COMMAND " + senderName + ": /" + line);
        SimpleCommand command = commands.get(line.split(" ", -1)[0].toLowerCase(Locale.ROOT));
        SimpleCommand.Invocation invocation = invocation(senderName, line);
        if (command == null || !command.hasPermission(invocation)) {
            say("UNKNOWN-COMMAND");
        } else {
            command.execute(invocation);
        }
    }

    void tab(String senderName, String line) {
        SimpleCommand command = commands.get(line.split(" ", -1)[0].toLowerCase(Locale.ROOT));
        SimpleCommand.Invocation invocation = invocation(senderName, line);
        List<String> results = new ArrayList<>();
        if (command != null && line.contains(" ") && command.hasPermission(invocation)) results.addAll(command.suggest(invocation));
        say("TAB " + senderName + ": /" + line + " -> " + results);
    }

    private static final ChannelIdentifier CHANNEL = com.velocitypowered.api.proxy.messages.MinecraftChannelIdentifier.from("rpg:integrated");

    // BackendPlaySessionHandler: only registered channels reach plugins, everything else goes straight through
    void serverMessage(String viaPlayer, byte[] data) {
        VPlayer player = player(viaPlayer);
        boolean forward = true;
        if (channels.contains(CHANNEL.getId())) {
            PluginMessageEvent event = new PluginMessageEvent(connection(player, player.current), player.handle, CHANNEL, data);
            fire(event);
            forward = event.getResult().isAllowed();
        }
        if (forward) say("PASSED-ON to " + viaPlayer);
    }

    void clientMessage(String name, byte[] data) {
        VPlayer player = player(name);
        boolean forward = true;
        if (channels.contains(CHANNEL.getId())) {
            PluginMessageEvent event = new PluginMessageEvent(player.handle, connection(player, player.current), CHANNEL, data);
            fire(event);
            forward = event.getResult().isAllowed();
        }
        if (forward) say("PASSED-ON to server");
    }

    String serverOf(String name) {
        VPlayer player = player(name);
        return player == null ? "(offline)" : player.current == null ? "(none)" : player.current.name;
    }
}
