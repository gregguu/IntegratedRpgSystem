import com.greg.rpg.integrated.lib.jedis.Jedis;
import com.sun.net.httpserver.HttpServer;

import java.io.File;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Plays the same events to the original plugin on a fake BungeeCord and to the port on a fake Velocity,
 * each against a real Redis, then compares everything they did: messages, connections, cancelled
 * connections, registered servers and what's left in Redis.
 */
public class DiffTest {
    static final UUID ALICE = UUID.fromString("00000000-0000-0000-0000-00000000000a");
    static final UUID BOB = UUID.fromString("00000000-0000-0000-0000-00000000000b");
    static final UUID CAROL = UUID.fromString("00000000-0000-0000-0000-00000000000c");
    static final UUID DAVE = UUID.fromString("00000000-0000-0000-0000-00000000000d");
    static final UUID ERIN = UUID.fromString("00000000-0000-0000-0000-00000000000e");

    static final String CONFIG = String.join("\n",
            "redis:", "  host: \"localhost\"", "  port: 6380", "  password:", "    enabled: true", "    password: \"testpw\"",
            "pterodactyl:", "  api_url: \"http://127.0.0.1:18999/\"", "  api_key: \"key\"", "  user_id: \"1\"",
            "hub_queue: \"lobby\"", "party_leader_grace_seconds: 300", "queue_send_delay: 1", "server_data_refresh: 5", "debug: true",
            "priority:", "  mode: \"PERMISSIONS\"", "  staff_permission: \"integrated.staff\"", "  permission:",
            "    default:", "      permission: \"integrated.default\"", "      priority: 0",
            "    vip:", "      permission: \"integrated.vip\"", "      priority: 50",
            "servers:", "  hub1:", "    max_players: 500", "  hub2:", "    max_players: 500",
            "  floor_1:", "    max_players: 100", "    permission: \"sao_floor_1\"", "  floor_2:", "    max_players: 100", "    permission: \"sao_floor_2\"",
            "  pvp1:", "    max_players: 1",
            "regular_queues:", "  lobby:", "    servers: [\"hub1\", \"hub2\"]", "    buffer_size: 0", "    player_send_interval: 0",
            "  pvp:", "    servers: [\"pvp1\"]", "    buffer_size: 0", "    player_send_interval: 0",
            "clusters:", "  sao:", "    display_name: \"Sword Art Online\"", "    default_server: \"floor_1\"", "    servers:", "      - \"floor_1\"", "      - \"floor_2\"",
            "    buffer_size: 0", "    player_send_interval: 0",
            "minigames:", "  bedwars:", "    enabled: true", "    display_name: \"Bed Wars\"", "    icon: \"RED_BED\"", "    description:", "      - \"&7Protect your bed.\"",
            "    base_server_name: \"bedwars\"", "    static_servers: [\"bedwars_s1\"]", "    autoscale: false", "    terminate_idle: false", "    launch_cooldown: 0",
            "    min_instances: 0", "    max_instances: 2", "    max_players: 8", "    spectate: true", "    host: \"127.0.0.1\"", "    base_port: 25700",
            "    environment:", "      MODE: solo", "      ROUNDS: 3",
            "messages:", "  warping: \"&7Off you go to &a%server%&7!\"", "");

    static int checks = 0, failures = 0;

    static void check(boolean ok, String what) {
        checks++;
        if (!ok) {
            failures++;
            System.out.println("FAIL: " + what);
        }
    }

    interface Script {
        void play(World world) throws Exception;
    }

    static void redisDo(Consumer<Jedis> action) {
        try (Jedis jedis = World.redis()) {
            action.accept(jedis);
        }
    }

    static List<String> run(Supplier<World> factory, String name, Script script) throws Exception {
        redisDo(Jedis::flushAll);
        World world = factory.get();
        File folder = Files.createTempDirectory("irs-" + world.kind().toLowerCase() + "-").toFile();
        Files.write(new File(folder, "config.yml").toPath(), CONFIG.getBytes(StandardCharsets.UTF_8));
        for (String server : new String[] {"hub1", "hub2", "floor_1", "floor_2", "pvp1", "bedwars_s1"}) world.addServer(server);
        world.start(folder);
        World.settle();
        try {
            script.play(world);
            World.settle();
            world.say("SERVERS " + new TreeSet<>(world.servers()));
            world.say("REDIS at the end");
            world.log.addAll(World.dump());
            world.say("CONFIG\n" + World.describe(world.configManager()));
        } finally {
            world.stop();
        }
        return world.log;
    }

    // Runs a step then waits for the plugin's background redis writes so the next step sees them
    static void step(World world, Runnable action) {
        action.run();
        World.settle();
    }

    static void ticks(World world, int rounds) {
        for (int i = 0; i < rounds; i++) {
            world.runTasks();
            World.settle();
        }
    }

    // Clears a pending transfer target - whether the plugin already used it is a race in the plugin on both proxies
    static void forgetTransfer(UUID id) {
        World.settle();
        redisDo(jedis -> jedis.del("player:" + id + ":transferTarget"));
    }

    static void where(World world, String... players) {
        StringBuilder line = new StringBuilder("WHERE");
        for (String player : players) line.append(' ').append(player).append('=').append(world.serverOf(player));
        world.say(line.toString());
    }

    static final Map<String, Script> SCENARIOS = new LinkedHashMap<>();

    static {
        SCENARIOS.put("joining, the cluster queue, coming back", w -> {
            step(w, () -> w.join("Alice", ALICE, "hub1", "sao_floor_1"));
            where(w, "Alice");
            w.say("REDIS after first join");
            w.log.addAll(World.dump());
            step(w, () -> w.command("Alice", "irpg queue join sao"));
            ticks(w, 3);
            where(w, "Alice");
            step(w, () -> w.command("Alice", "irpg queue join sao"));
            step(w, () -> w.join("Bob", BOB, "hub1", "integrated.staff"));
            step(w, () -> w.command("Bob", "irpg queue join sao"));
            ticks(w, 2);
            where(w, "Alice", "Bob");
            forgetTransfer(ALICE);
            step(w, () -> w.connect("Alice", "floor_2"));
            w.say("REDIS after a switch inside the cluster");
            w.log.addAll(World.dump());
            step(w, () -> w.quit("Alice"));
            forgetTransfer(ALICE);
            step(w, () -> w.join("Alice", ALICE, "hub1", "sao_floor_1"));
            where(w, "Alice", "Bob");
            step(w, () -> w.quit("Bob"));
            forgetTransfer(BOB);
            step(w, () -> w.join("Bob", BOB, "hub1", "integrated.staff"));
            where(w, "Alice", "Bob");
            // Pending transfer target wins on join
            step(w, () -> w.quit("Alice"));
            redisDo(jedis -> jedis.setex("player:" + ALICE + ":transferTarget", 300L, "hub2"));
            step(w, () -> w.join("Alice", ALICE, "hub1", "sao_floor_1"));
            where(w, "Alice");
        });

        SCENARIOS.put("plugin messages from the servers", w -> {
            step(w, () -> w.join("Alice", ALICE, "hub1", "sao_floor_1"));
            step(w, () -> w.serverMessage("Alice", World.message("PlayerTransfer", ALICE, "floor_2")));
            step(w, () -> w.serverMessage("Alice", World.message("PlayerTransfer", ALICE, "nowhere")));
            step(w, () -> w.serverMessage("Alice", World.message("PlayerTransfer", ALICE, "floor_1")));
            where(w, "Alice");
            step(w, () -> w.serverMessage("Alice", World.message("ClusterWarp", ALICE, "floor_2", "world,1,2,3,0,0", "0")));
            where(w, "Alice");
            step(w, () -> w.serverMessage("Alice", World.message("ClusterWarp", ALICE, "floor_2", "world,1,2,3,0,0", "1")));
            where(w, "Alice");
            w.say("REDIS after a forced cluster warp");
            w.log.addAll(World.dump());
            step(w, () -> w.serverMessage("Alice", World.message("ClusterWarp", ALICE, "floor_2", "", "1")));
            step(w, () -> w.serverMessage("Alice", World.message("ClusterWarp", ALICE, "hub1", "", "1")));
            step(w, () -> w.serverMessage("Alice", World.message("ClusterWarp", ALICE, "floor_9", "", "1")));
            step(w, () -> w.serverMessage("Alice", World.message("ClusterWarp", ALICE, "floor_1", "", "0")));
            where(w, "Alice");
            step(w, () -> w.serverMessage("Alice", World.message("QueueAdd", ALICE, "pvp")));
            ticks(w, 2);
            where(w, "Alice");
            step(w, () -> w.serverMessage("Alice", World.message("QueueAdd", ALICE, "nosuchqueue")));
            step(w, () -> w.serverMessage("Alice", World.message("QueueAdd", ALICE, "pvp")));
            step(w, () -> w.serverMessage("Alice", World.message("MinigamePlay", ALICE, "bedwars", "")));
            ticks(w, 2);
            step(w, () -> w.command("Alice", "irpg queue leave"));
            step(w, () -> w.serverMessage("Alice", World.message("MinigamePlay", ALICE, "bedwars", "bedwars_s1")));
            step(w, () -> w.serverMessage("Alice", World.message("MinigameSpectate", ALICE, "bedwars", "")));
            step(w, () -> w.serverMessage("Alice", World.message("MinigamePlay", ALICE, "chess", "")));
            step(w, () -> w.serverMessage("Alice", World.message("PartyWarp", ALICE)));
            step(w, () -> w.serverMessage("Alice", World.message("ServerPlayerCount", "pvp1", 7)));
            step(w, () -> w.serverMessage("Alice", World.message("PlayerLastServer", ALICE, "floor_2")));
            step(w, () -> w.serverMessage("Alice", World.message("PlayerLastServer", BOB, "hub2")));
            step(w, () -> w.serverMessage("Alice", World.message("NoSuchThing", "x")));
            step(w, () -> w.serverMessage("Alice", new byte[] {1, 2, 3}));
            step(w, () -> w.clientMessage("Alice", World.message("PlayerTransfer", ALICE, "hub2")));
            where(w, "Alice");
            step(w, () -> w.command("CONSOLE", "irpg queue info pvp"));
        });

        SCENARIOS.put("maintenance", w -> {
            step(w, () -> w.join("Alice", ALICE, "hub1", "sao_floor_1"));
            step(w, () -> w.join("Carol", CAROL, "hub1", "sao_floor_1", "integrated.maintenance.bypass"));
            step(w, () -> w.command("Alice", "irpg maintenance floor_1 on"));
            step(w, () -> w.command("CONSOLE", "irpg maintenance floor_1 on"));
            ticks(w, 2);
            step(w, () -> w.command("CONSOLE", "irpg maintenance"));
            step(w, () -> w.command("CONSOLE", "irpg maintenance floor_1"));
            step(w, () -> w.command("CONSOLE", "irpg maintenance nowhere on"));
            step(w, () -> w.connect("Alice", "floor_1"));
            step(w, () -> w.connect("Carol", "floor_1"));
            where(w, "Alice", "Carol");
            step(w, () -> w.serverMessage("Alice", World.message("PlayerTransfer", ALICE, "floor_1")));
            step(w, () -> w.command("Alice", "irpg queue join sao"));
            ticks(w, 2);
            where(w, "Alice");
            step(w, () -> w.command("Alice", "irpg queue leave"));
            // Someone whose last server is under maintenance comes back
            redisDo(jedis -> jedis.setex("player:" + DAVE + ":lastServer", 3600L, "floor_1"));
            step(w, () -> w.join("Dave", DAVE, "hub1", "sao_floor_1"));
            where(w, "Dave");
            // The proxy's first choice is under maintenance
            step(w, () -> w.command("CONSOLE", "irpg maintenance hub1 on"));
            ticks(w, 2);
            step(w, () -> w.join("Erin", ERIN, "hub1"));
            where(w, "Erin");
            step(w, () -> w.command("CONSOLE", "irpg maintenance floor_1 off"));
            step(w, () -> w.command("CONSOLE", "irpg maintenance hub1 off"));
            ticks(w, 2);
            forgetTransfer(ALICE);
            step(w, () -> w.connect("Alice", "floor_1"));
            where(w, "Alice");
        });

        SCENARIOS.put("kicked by a server", w -> {
            step(w, () -> w.join("Alice", ALICE, "hub1", "sao_floor_1", "sao_floor_2"));
            step(w, () -> w.serverMessage("Alice", World.message("PlayerTransfer", ALICE, "floor_1")));
            where(w, "Alice");
            // Her server goes away
            step(w, () -> w.kick("Alice"));
            where(w, "Alice");
            forgetTransfer(ALICE);
            // From a floor she tries another floor that refuses her
            step(w, () -> w.serverMessage("Alice", World.message("PlayerTransfer", ALICE, "floor_1")));
            w.down.add("floor_2");
            forgetTransfer(ALICE);
            step(w, () -> w.connect("Alice", "floor_2"));
            where(w, "Alice");
            forgetTransfer(ALICE);
            // Kicked from a hub - plugin leaves that to the proxy
            step(w, () -> w.kick("Alice"));
            where(w, "Alice");
            // First server refuses them - also the proxy's job
            w.down.add("hub1");
            w.down.add("hub2");
            step(w, () -> w.join("Bob", BOB, "hub1"));
            where(w, "Bob");
        });

        SCENARIOS.put("refused while standing in the hub", w -> {
            step(w, () -> w.join("Alice", ALICE, "hub1", "sao_floor_1"));
            where(w, "Alice");
            w.down.add("floor_1");
            forgetTransfer(ALICE);
            step(w, () -> w.connect("Alice", "floor_1"));
            where(w, "Alice");
        });

        SCENARIOS.put("commands", w -> {
            step(w, () -> w.join("Alice", ALICE, "hub1", "sao_floor_1"));
            step(w, () -> w.join("Bob", BOB, "hub2", "integrated.staff", "integrated.admin", "integrated.broadcast", "integrated.warp"));
            for (String line : new String[] {"hub", "lobby", "play", "play bedwars", "irpg queue leave", "play nosuch", "play bedwars bedwars_s1", "spectate", "spectate bedwars",
                    "spec bedwars bedwars_s1", "broadcast hi there", "bc hi", "irpg", "irpg help", "irpg status", "irpg reload", "irpg send Bob hub1", "irpg warp Bob hub1",
                    "irpg maintenance hub1 on", "irpg queue", "irpg queue list", "irpg queue info", "irpg queue info sao", "irpg queue info nosuch", "irpg queue clear sao",
                    "irpg queue leave", "irpg queue join", "irpg queue join nosuch", "irpg minigame", "irpg minigame list", "irpg minigame status", "irpg minigame status bedwars",
                    "irpg minigame start bedwars", "irpg minigame stop x", "irpg minigame redeploy bedwars", "irpg bogus", "integratedrpg status", "IRPG STATUS", "irpg queue join pvp"}) {
                step(w, () -> w.command("Alice", line));
            }
            ticks(w, 2);
            where(w, "Alice");
            step(w, () -> w.command("Alice", "leave"));
            where(w, "Alice");
            forgetTransfer(ALICE);
            for (String line : new String[] {"broadcast", "broadcast hello world", "broadcast hub1 only the hub", "broadcast HUB1", "bc sao to the cluster", "alert global everyone",
                    "broadcast bedwars to the minigame", "broadcast    ", "irpg send", "irpg send Nobody hub1", "irpg send Alice nowhere", "irpg send alice floor_1",
                    "irpg warp", "irpg warp Alice floor_2 world,1,2,3", "irpg warp Alice hub1", "irpg warp Nobody floor_1", "irpg warp Alice nowhere", "irpg reload",
                    "irpg queue clear", "irpg queue clear nosuch", "irpg queue clear sao", "irpg minigame start", "irpg minigame start nosuch", "irpg minigame start bedwars",
                    "irpg minigame list", "irpg minigame status bedwars", "irpg minigame start bedwars", "irpg minigame start bedwars", "irpg minigame stop",
                    "irpg minigame stop bedwars_s1", "irpg minigame stop bedwars_1", "irpg minigame status bedwars", "irpg minigame redeploy", "irpg minigame redeploy nosuch",
                    "irpg minigame redeploy bedwars", "irpg queue join sao"}) {
                step(w, () -> w.command("Bob", line));
            }
            ticks(w, 2);
            where(w, "Alice", "Bob");
            for (String line : new String[] {"irpg status", "hub", "play bedwars", "spectate bedwars", "broadcast from the console", "irpg queue join sao", "irpg queue leave",
                    "irpg send Alice hub2", "irpg maintenance", "nosuchcommand"}) {
                step(w, () -> w.command("CONSOLE", line));
            }
            where(w, "Alice", "Bob");
            for (String sender : new String[] {"Alice", "Bob", "CONSOLE"}) {
                for (String line : new String[] {"irpg", "irpg ", "irpg q", "irpg queue ", "irpg queue j", "irpg minigame ", "irpg send ", "play ", "play b", "play B", "play x",
                        "play bedwars ", "play bedwars bed", "play nosuch ", "spectate ", "spectate bedwars ", "spec ", "broadcast ", "bc h", "bc s", "broadcast hub1 ", "hub ", "lobby x"}) {
                    w.tab(sender, line);
                }
            }
        });

        // Known difference in commands: a command followed by one space and nothing else.
        // BungeeCord passes one empty word, Velocity passes none
        SCENARIOS.put("KNOWN DIFFERENCE: a command with a trailing space", w -> {
            step(w, () -> w.command("CONSOLE", "irpg "));
        });

        // Other known difference: a server refuses a player who's already in the hub we'd send them to.
        // BungeeCord says they're already connected, on Velocity they just stay
        SCENARIOS.put("KNOWN DIFFERENCE: refused while standing in the hub the plugin picks", w -> {
            step(w, () -> w.join("Alice", ALICE, "hub1", "sao_floor_1"));
            step(w, () -> w.join("Bob", BOB, "hub1"));
            step(w, () -> w.join("Carol", CAROL, "hub1"));
            forgetTransfer(BOB);
            forgetTransfer(CAROL);
            step(w, () -> w.connect("Bob", "hub2"));
            step(w, () -> w.connect("Carol", "hub2"));
            ticks(w, 2);
            where(w, "Alice", "Bob", "Carol");
            w.down.add("floor_1");
            forgetTransfer(ALICE);
            step(w, () -> w.connect("Alice", "floor_1"));
            where(w, "Alice");
            w.down.clear();
            forgetTransfer(ALICE);
            step(w, () -> w.serverMessage("Alice", World.message("PlayerTransfer", ALICE, "floor_1")));
            where(w, "Alice");
        });

        SCENARIOS.put("a full server, waiting in the queue, reconnecting", w -> {
            step(w, () -> w.join("Alice", ALICE, "hub1"));
            step(w, () -> w.join("Bob", BOB, "hub1", "integrated.vip"));
            step(w, () -> w.join("Carol", CAROL, "hub2"));
            step(w, () -> w.command("Alice", "irpg queue join pvp"));
            ticks(w, 2);
            where(w, "Alice");
            step(w, () -> w.command("Carol", "irpg queue join pvp"));
            step(w, () -> w.command("Bob", "irpg queue join pvp"));
            step(w, () -> w.command("Bob", "irpg queue join sao"));
            ticks(w, 3);
            where(w, "Alice", "Bob", "Carol");
            step(w, () -> w.command("CONSOLE", "irpg queue info pvp"));
            step(w, () -> w.command("CONSOLE", "irpg queue list"));
            // Bob drops off while waiting and comes back
            step(w, () -> w.quit("Bob"));
            ticks(w, 1);
            step(w, () -> w.command("CONSOLE", "irpg queue info pvp"));
            step(w, () -> w.join("Bob", BOB, "hub1", "integrated.vip"));
            step(w, () -> w.command("CONSOLE", "irpg queue info pvp"));
            // Room opens up - higher priority goes first
            forgetTransfer(ALICE);
            step(w, () -> w.connect("Alice", "hub2"));
            ticks(w, 3);
            where(w, "Alice", "Bob", "Carol");
            forgetTransfer(BOB);
            step(w, () -> w.connect("Bob", "hub1"));
            ticks(w, 3);
            where(w, "Alice", "Bob", "Carol");
            step(w, () -> w.command("Carol", "hub"));
            where(w, "Carol");
        });
    }

    public static void main(String[] args) throws Exception {
        // Fake Pterodactyl panel so launching and stopping an instance runs all the way through
        HttpServer panel = HttpServer.create(new InetSocketAddress("127.0.0.1", 18999), 0);
        int[] created = {100};
        panel.createContext("/", exchange -> {
            exchange.getRequestBody().readAllBytes();
            byte[] body = exchange.getRequestMethod().equals("POST")
                    ? ("{\"object\":\"server\",\"attributes\":{\"id\":" + (created[0]++) + ",\"identifier\":\"abc\"}}").getBytes(StandardCharsets.UTF_8) : new byte[0];
            exchange.sendResponseHeaders(body.length == 0 ? 204 : 201, body.length == 0 ? -1 : body.length);
            if (body.length > 0) exchange.getResponseBody().write(body);
            exchange.close();
        });
        panel.start();
        boolean show = args.length > 0 && args[0].equals("show");
        try {
            for (Map.Entry<String, Script> scenario : SCENARIOS.entrySet()) {
                created[0] = 100;
                List<String> bungee = run(BungeeWorld::new, scenario.getKey(), scenario.getValue());
                created[0] = 100;
                List<String> velocity = run(VelocityWorld::new, scenario.getKey(), scenario.getValue());
                boolean known = scenario.getKey().startsWith("KNOWN DIFFERENCE");
                if (known) {
                    boolean asExpected;
                    if (scenario.getKey().contains("trailing space")) {
                        asExpected = bungee.contains("MSG CONSOLE: Unknown subcommand. Try /irpg help") && velocity.contains("MSG CONSOLE: === IntegratedRpgSystem ===");
                    } else {
                        // Same except for BungeeCord's "already connected" line
                        List<String> without = new ArrayList<>(bungee);
                        boolean removed = without.remove("ALREADY Alice on hub1");
                        asExpected = removed && without.equals(velocity) && velocity.contains("MSG Alice: That server went down. Sending you to the hub.")
                                && velocity.contains("WHERE Alice=floor_1");
                        if (!asExpected) {
                            System.out.println("  B | " + bungee);
                            System.out.println("  V | " + velocity);
                        }
                    }
                    System.out.println((asExpected ? "as expected " : "UNEXPECTED ") + scenario.getKey());
                    check(asExpected, scenario.getKey());
                    continue;
                }
                boolean same = bungee.equals(velocity);
                int messages = 0, connects = 0;
                for (String line : bungee) {
                    if (line.startsWith("MSG ")) messages++;
                    if (line.startsWith("CONNECT ")) connects++;
                }
                System.out.println((same ? "same   " : "DIFFER ") + scenario.getKey() + ": " + bungee.size() + " lines, " + messages + " messages, " + connects + " connections");
                check(same, scenario.getKey());
                check(messages > 0 || connects > 0, scenario.getKey() + " exercised the plugin");
                boolean problems = false;
                for (String line : velocity) if (line.startsWith("EVENT-ERROR") || line.startsWith("LOG ERROR")) problems = true;
                check(!problems, scenario.getKey() + ": no errors on Velocity");
                if (!same || show) {
                    List<String> a = new ArrayList<>(bungee), b = new ArrayList<>(velocity);
                    int max = Math.max(a.size(), b.size()), shown = 0;
                    for (int i = 0; i < max && shown < (show ? 100000 : 40); i++) {
                        String left = i < a.size() ? a.get(i) : "(nothing)", right = i < b.size() ? b.get(i) : "(nothing)";
                        if (show && left.equals(right)) {
                            if (!left.startsWith("CONFIG")) System.out.println("      " + left);
                        } else if (!left.equals(right)) {
                            System.out.println("  B | " + left);
                            System.out.println("  V | " + right);
                            shown++;
                        }
                    }
                }
            }
        } finally {
            panel.stop(0);
        }
        System.out.println(checks + " checks, " + failures + " failures");
        System.exit(failures > 0 ? 1 : 0);
    }
}
