import net.md_5.bungee.api.plugin.Plugin;

import java.io.File;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.logging.Logger;

/** Same config.yml read by the original (through BungeeCord's real Configuration classes) and by the port. */
public class ConfigTest {
    static int checks = 0, failures = 0;

    static void check(boolean ok, String what) {
        checks++;
        if (!ok) {
            failures++;
            System.out.println("FAIL: " + what);
        }
    }

    static String bungee(File folder) {
        Logger logger = Logger.getAnonymousLogger();
        logger.setUseParentHandlers(false);
        Plugin.nextProxy = null;
        Plugin.nextLogger = logger;
        Plugin.nextDataFolder = folder;
        com.greg.rpg.integrated.bungee.IntegratedRpgSystem plugin = new com.greg.rpg.integrated.bungee.IntegratedRpgSystem();
        com.greg.rpg.integrated.bungee.config.ConfigManager config = new com.greg.rpg.integrated.bungee.config.ConfigManager(plugin);
        config.load();
        return World.describe(config);
    }

    static String velocity(File folder) {
        org.slf4j.Logger logger = (org.slf4j.Logger) Proxy.newProxyInstance(ConfigTest.class.getClassLoader(), new Class<?>[] {org.slf4j.Logger.class}, (self, method, args) -> null);
        com.greg.rpg.integrated.velocity.IntegratedRpgSystem plugin = new com.greg.rpg.integrated.velocity.IntegratedRpgSystem(null, logger, folder.toPath());
        com.greg.rpg.integrated.velocity.config.ConfigManager config = new com.greg.rpg.integrated.velocity.config.ConfigManager(plugin);
        config.load();
        return World.describe(config);
    }

    static void compare(String name, String yaml) throws Exception {
        File a = Files.createTempDirectory("cfg-b-").toFile(), b = Files.createTempDirectory("cfg-v-").toFile();
        if (yaml != null) {
            Files.write(new File(a, "config.yml").toPath(), yaml.getBytes(StandardCharsets.UTF_8));
            Files.write(new File(b, "config.yml").toPath(), yaml.getBytes(StandardCharsets.UTF_8));
        }
        String left, right;
        try {
            left = bungee(a);
        } catch (RuntimeException e) {
            left = "throws " + e.getClass().getSimpleName();
        }
        try {
            right = velocity(b);
        } catch (RuntimeException e) {
            right = "throws " + e.getClass().getSimpleName();
        }
        boolean same = left.equals(right);
        System.out.println((same ? "same   " : "DIFFER ") + name + " (" + left.split("\n").length + " values)");
        check(same, name);
        if (!same) {
            String[] l = left.split("\n"), r = right.split("\n");
            int shown = 0;
            for (int i = 0; i < Math.max(l.length, r.length) && shown < 12; i++) {
                String x = i < l.length ? l[i] : "(nothing)", y = i < r.length ? r[i] : "(nothing)";
                if (!x.equals(y)) {
                    System.out.println("  B | " + x + "\n  V | " + y);
                    shown++;
                }
            }
        }
        if (yaml == null) {
            check(new File(a, "config.yml").isFile() && new File(b, "config.yml").isFile(), name + ": the default config.yml is written on both");
            check(Files.readString(new File(a, "config.yml").toPath()).equals(Files.readString(new File(b, "config.yml").toPath())), name + ": and it is the same file");
        }
    }

    public static void main(String[] args) throws Exception {
        String shipped = new String(ConfigTest.class.getClassLoader().getResourceAsStream("bungee-config.yml").readAllBytes(), StandardCharsets.UTF_8);
        compare("no config.yml yet (the default is written)", null);
        compare("the config.yml shipped in the jar", shipped);
        compare("the shipped one with the first minigame switched on", shipped.replaceFirst("enabled: false", "enabled: true"));
        compare("an empty file", "");
        compare("only comments", "# nothing here\n");
        compare("values of the wrong type, missing sections, odd keys", String.join("\n",
                "redis:", "  host: 10", "  port: \"6380\"", "  password:", "    enabled: \"yes\"", "    password: 12345",
                "pterodactyl:", "  api_url: \"https://panel.example.com///\"", "  user_id: 7",
                "hub_queue: [a, b]", "queue_send_delay: 2.9", "server_data_refresh: null", "debug: \"true\"", "party_leader_grace_seconds: 1e3",
                "priority:", "  staff_permission: 5", "  permission:", "    1:", "      permission: \"p.one\"", "      priority: \"high\"",
                "    two:", "      priority: 7", "    three: {}", "    null: {permission: x, priority: 1}",
                "servers:", "  Hub.One:", "    max_players: 5", "  plain:", "  7:", "    max_players: 3.7", "    permission: 42",
                "regular_queues:", "  one:", "    server: \"solo\"", "  both:", "    server: \"solo\"", "    servers: [\"a\", \"solo\", 3, null, \"b\"]",
                "    buffer_size: \"3\"", "    player_send_interval: -1", "  none: {}", "  empty:", "    servers: []",
                "clusters:", "  c1:", "    servers: \"notalist\"", "  c2:", "    servers: [x, y]", "    default_server: 9", "    display_name: 3",
                "  c3:", "    servers: []",
                "minigames:", "  mg:", "    enabled: 1", "    scale_mode: \"  CAPACITY  \"", "    node_id: \"9\"", "    egg_id: 15", "    description: \"one line\"",
                "    static_servers: [mg_1, 2]", "    environment:", "      A: 1", "      B: true", "      C: [1, 2]", "      D:", "      E: \"text\"",
                "  mg2:", "    location_id: \"L\"", "    node_id: \"N\"", "    base_port: \"25600\"", "    memory: 2048.5",
                "messages:", "  added: \"&aJoined %queue%\"", "  number: 5", "  nested:", "    inner: \"x\"", "  dotted.key: \"y\"", "  empty: \"\"", ""));
        compare("a list where a mapping should be (both refuse it)", "- a\n- b\n");
        // Known difference: where a section should be and a plain value is, BungeeCord throws a ClassCastException
        // and the plugin doesn't start. The port reads it as an empty section
        for (String broken : new String[] {"servers: 5\n", "minigames:\n  mg:\n    environment: \"none\"\n", "servers:\n  listy: [1, 2]\n"}) {
            File a = Files.createTempDirectory("cfg-b-").toFile(), b = Files.createTempDirectory("cfg-v-").toFile();
            Files.write(new File(a, "config.yml").toPath(), broken.getBytes(StandardCharsets.UTF_8));
            Files.write(new File(b, "config.yml").toPath(), broken.getBytes(StandardCharsets.UTF_8));
            boolean originalFails = false;
            try {
                bungee(a);
            } catch (ClassCastException e) {
                originalFails = true;
            }
            check(originalFails && velocity(b).contains("hubQueue: lobby"), "KNOWN DIFFERENCE: a plain value where a section belongs: " + broken.trim().replace("\n", " / "));
        }

        // Coming from Waterfall - Velocity's folder is new and the old one is right next to it
        File plugins = Files.createTempDirectory("plugins-").toFile();
        File old = new File(plugins, "IntegratedRpgSystem");
        old.mkdirs();
        Files.write(new File(old, "config.yml").toPath(), shipped.replace("hub_queue: \"lobby\"", "hub_queue: \"moved\"").getBytes(StandardCharsets.UTF_8));
        File fresh = new File(plugins, "integratedrpgsystem");
        String moved = velocity(fresh);
        check(moved.contains("hubQueue: moved"), "the Waterfall config.yml next door is taken over");
        check(new File(old, "config.yml").isFile(), "and left where it was");
        Files.write(new File(old, "config.yml").toPath(), shipped.getBytes(StandardCharsets.UTF_8));
        check(velocity(fresh).contains("hubQueue: moved"), "an existing Velocity config.yml is never overwritten");

        System.out.println(checks + " checks, " + failures + " failures");
        System.exit(failures > 0 ? 1 : 0);
    }
}
