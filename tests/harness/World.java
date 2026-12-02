import com.greg.rpg.integrated.lib.jedis.Jedis;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collection;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;

/**
 * One proxy with the plugin on it, driven through what happens to a proxy: players join, switch, get kicked,
 * type commands, servers send plugin messages, timers fire. Anything the plugin does that someone could
 * notice gets written to log in the same words by both versions, so the two logs can be compared.
 */
abstract class World {
    final List<String> log = new ArrayList<>();
    // servers refusing every connection right now
    final Set<String> down = new TreeSet<>();
    final List<Runnable> tasks = new ArrayList<>();
    final List<boolean[]> cancelled = new ArrayList<>();

    abstract String kind();
    abstract void start(File dataFolder) throws Exception;
    abstract void stop();
    abstract void addServer(String name);
    abstract void join(String name, UUID id, String defaultServer, String... permissions);
    // Connection request that doesn't come from the plugin (proxy's own /server, another plugin)
    abstract void connect(String player, String server);
    // Player's server kicks them (or goes down)
    abstract void kick(String player);
    abstract void quit(String player);
    abstract void command(String sender, String line);
    abstract void tab(String sender, String line);
    // Plugin message on our channel from the player's server
    abstract void serverMessage(String viaPlayer, byte[] data);
    // Same thing but forged by the player's client
    abstract void clientMessage(String player, byte[] data);
    abstract String serverOf(String player);
    abstract Object configManager();
    abstract Collection<String> servers();

    void say(String line) {
        log.add(line);
    }

    // Runs every repeating task once, in the order they were scheduled
    void runTasks() {
        for (int i = 0; i < tasks.size(); i++) {
            if (!cancelled.get(i)[0]) tasks.get(i).run();
        }
    }

    static String plain(String legacy) {
        return legacy.replaceAll("§[0-9a-fk-orxA-FK-ORX]", "");
    }

    static byte[] message(Object... parts) {
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            DataOutputStream out = new DataOutputStream(bytes);
            for (Object part : parts) {
                if (part instanceof Integer) out.writeInt((Integer) part);
                else out.writeUTF(String.valueOf(part));
            }
            return bytes.toByteArray();
        } catch (java.io.IOException e) {
            throw new RuntimeException(e);
        }
    }

    // Redis

    static Jedis redis() {
        Jedis jedis = new Jedis("localhost", 6380);
        jedis.auth("testpw");
        return jedis;
    }

    // Gap between the plugin asking for a connection and the proxy starting it. The plugin writes the transfer
    // target to redis in the background and reads it back when the connection starts - on a real proxy that's
    // a race the write usually wins. Here it always does, on both sides
    static void pause() {
        try {
            Thread.sleep(Long.getLong("pause", 40L));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    // Lets the background redis writes land
    static void settle() {
        try {
            Thread.sleep(Long.getLong("settle", 150L));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    // Everything in redis with clock values blanked. Keys that depend on a race in the plugin are left out
    static List<String> dump() {
        settle();
        List<String> out = new ArrayList<>();
        try (Jedis jedis = redis()) {
            for (String key : new TreeSet<>(jedis.keys("*"))) {
                if (key.endsWith(":transferTarget")) continue;
                String type = jedis.type(key);
                String value;
                switch (type) {
                    case "string": value = jedis.get(key); break;
                    case "set": value = new TreeSet<>(jedis.smembers(key)).toString(); break;
                    case "hash": value = new TreeMap<>(jedis.hgetAll(key)).toString(); break;
                    case "list": value = jedis.lrange(key, 0, -1).toString(); break;
                    default: value = "<" + type + ">";
                }
                out.add("  " + key + " = " + value.replaceAll("\\d{13}", "<time>"));
            }
        }
        return out;
    }

    // Comparing parsed config

    // Every field of an object graph as text, with the two plugins' package names made the same
    static String describe(Object root) {
        StringBuilder out = new StringBuilder();
        describe(root, "", out, new IdentityHashMap<>(), 0);
        return out.toString().replace("integrated.bungee", "integrated.X").replace("integrated.velocity", "integrated.X");
    }

    private static void describe(Object value, String indent, StringBuilder out, Map<Object, Boolean> seen, int depth) {
        if (value == null) { out.append("null\n"); return; }
        Class<?> type = value.getClass();
        if (value instanceof String || value instanceof Number || value instanceof Boolean || type.isEnum()) { out.append(value).append('\n'); return; }
        if (seen.put(value, true) != null || depth > 6) { out.append("<seen>\n"); return; }
        if (value instanceof Map) {
            out.append("map\n");
            for (Map.Entry<?, ?> entry : ((Map<?, ?>) value).entrySet()) {
                out.append(indent).append("  ").append(entry.getKey()).append(": ");
                describe(entry.getValue(), indent + "  ", out, seen, depth + 1);
            }
            return;
        }
        if (value instanceof Collection) {
            out.append("list\n");
            for (Object element : (Collection<?>) value) {
                out.append(indent).append("  - ");
                describe(element, indent + "  ", out, seen, depth + 1);
            }
            return;
        }
        if (!type.getName().startsWith("com.greg.rpg.integrated")) { out.append('<').append(type.getSimpleName()).append(">\n"); return; }
        out.append(type.getSimpleName()).append('\n');
        for (Class<?> c = type; c != null && c != Object.class; c = c.getSuperclass()) {
            for (Field field : c.getDeclaredFields()) {
                if (Modifier.isStatic(field.getModifiers())) continue;
                String name = field.getName();
                if (name.equals("plugin") || name.equals("config") || name.equals("configFile")) continue;
                try {
                    field.setAccessible(true);
                    out.append(indent).append("  ").append(name).append(": ");
                    describe(field.get(value), indent + "  ", out, seen, depth + 1);
                } catch (ReflectiveOperationException e) {
                    throw new RuntimeException(e);
                }
            }
        }
    }
}
