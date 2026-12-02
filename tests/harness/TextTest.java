import com.greg.rpg.integrated.velocity.util.Text;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Color coded strings as Velocity chat text - nothing lost, colors in the same spots. */
public class TextTest {
    public static void main(String[] args) throws Exception {
        int checks = 0, failures = 0;
        String shipped = new String(TextTest.class.getClassLoader().getResourceAsStream("bungee-config.yml").readAllBytes(), StandardCharsets.UTF_8);
        List<String> samples = new ArrayList<>();
        Matcher quoted = Pattern.compile("\"([^\"\\n]*&[0-9a-fk-or][^\"\\n]*)\"").matcher(shipped);
        while (quoted.find()) samples.add(quoted.group(1));
        samples.add("&8&l=== &6IntegratedRpgSystem &8&l===");
        samples.add("&7- floor_1 &e3/8 &7state &eWAITING &7template &ev2");
        samples.add("plain text, no codes");
        samples.add("&cYou do not have permission to execute this command!");
        LegacyComponentSerializer section = LegacyComponentSerializer.legacySection();
        for (String sample : samples) {
            String coded = sample.replace('&', '§');
            Component component = Text.of(coded);
            checks++;
            String plain = PlainTextComponentSerializer.plainText().serialize(component);
            if (!plain.equals(coded.replaceAll("§[0-9a-fk-or]", ""))) {
                failures++;
                System.out.println("FAIL text: " + sample + " -> " + plain);
            }
            // Read back as codes and parsed again, should be the same text and colors
            checks++;
            if (!section.deserialize(section.serialize(component)).equals(section.deserialize(coded))) {
                failures++;
                System.out.println("FAIL colours: " + sample + " -> " + section.serialize(component));
            }
        }
        Component red = Text.of("§cStop §lnow");
        checks++;
        if (red.children().isEmpty() && red.color() != NamedTextColor.RED) { failures++; System.out.println("FAIL: red is not red: " + red); }
        checks++;
        String back = section.serialize(Text.of("§cStop §lnow§r done"));
        if (!back.contains("§c") || !back.contains("§l")) { failures++; System.out.println("FAIL: codes lost: " + back); }
        checks++;
        if (Text.of("§x§f§f§0§0§0§0hex").children().isEmpty() && Text.of("§x§f§f§0§0§0§0hex").color() == null) { failures++; System.out.println("FAIL: hex colour not read"); }
        checks++;
        if (!Text.of(null).equals(Component.empty())) { failures++; System.out.println("FAIL: null text"); }
        System.out.println(samples.size() + " message texts; " + checks + " checks, " + failures + " failures");
        System.exit(failures > 0 ? 1 : 0);
    }
}
