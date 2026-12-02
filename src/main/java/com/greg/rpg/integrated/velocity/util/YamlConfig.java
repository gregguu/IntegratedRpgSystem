package com.greg.rpg.integrated.velocity.util;

import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import org.yaml.snakeyaml.Yaml;

/**
 * Reads YAML the same way BungeeCord's Configuration does so the same config.yml gives the same values:
 * dotted paths, wrong type falls back to the default, missing section = empty section, only strings
 * count in a string list.
 */
public final class YamlConfig {
    private final Map<String, Object> self = new LinkedHashMap<>();

    public YamlConfig() {
    }

    private YamlConfig(Map<?, ?> map) {
        for (Entry<?, ?> entry : map.entrySet()) {
            String key = entry.getKey() == null ? "null" : entry.getKey().toString();
            if (entry.getValue() instanceof Map) {
                this.self.put(key, new YamlConfig((Map<?, ?>)entry.getValue()));
            } else {
                this.self.put(key, entry.getValue());
            }
        }
    }

    public static YamlConfig load(File file) throws IOException {
        try (Reader reader = new InputStreamReader(Files.newInputStream(file.toPath()), StandardCharsets.UTF_8)) {
            return load(reader);
        }
    }

    public static YamlConfig load(Reader reader) {
        // Same call BungeeCord makes - the file has to be a map (or empty)
        Map<?, ?> loaded = new Yaml().loadAs(reader, LinkedHashMap.class);
        return loaded == null ? new YamlConfig() : new YamlConfig(loaded);
    }

    public Object get(String path) {
        int index = path.indexOf('.');
        if (index == -1) {
            return this.self.get(path);
        } else {
            Object section = this.self.get(path.substring(0, index));
            return section instanceof YamlConfig ? ((YamlConfig)section).get(path.substring(index + 1)) : null;
        }
    }

    public YamlConfig getSection(String path) {
        Object value = this.get(path);
        return value instanceof YamlConfig ? (YamlConfig)value : new YamlConfig();
    }

    public Collection<String> getKeys() {
        return new LinkedHashSet<>(this.self.keySet());
    }

    public String getString(String path, String def) {
        Object value = this.get(path);
        return value instanceof String ? (String)value : def;
    }

    public int getInt(String path, int def) {
        Object value = this.get(path);
        return value instanceof Number ? ((Number)value).intValue() : def;
    }

    public boolean getBoolean(String path, boolean def) {
        Object value = this.get(path);
        return value instanceof Boolean ? (Boolean)value : def;
    }

    public List<String> getStringList(String path) {
        List<String> result = new ArrayList<>();
        Object value = this.get(path);
        if (value instanceof List) {
            for (Object element : (List<?>)value) {
                if (element instanceof String) {
                    result.add((String)element);
                }
            }
        }

        return result;
    }
}
