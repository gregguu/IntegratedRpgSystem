package com.greg.rpg.integrated.velocity.minigame;

import java.util.Collection;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class MinigameTypeManager {
    private final Map<String, Map<Integer, MinigameTypeManager.Instance>> instancesByType = new ConcurrentHashMap<>();

    public Map<Integer, MinigameTypeManager.Instance> instancesOf(String type) {
        return this.instancesByType.computeIfAbsent(type, k -> new ConcurrentHashMap<>());
    }

    public MinigameTypeManager.Instance addInstance(String type, String serverName, String pteroId, int number) {
        MinigameTypeManager.Instance i = new MinigameTypeManager.Instance(serverName, pteroId, number);
        this.instancesOf(type).put(number, i);
        return i;
    }

    public MinigameTypeManager.Instance removeInstance(String type, int number) {
        Map<Integer, MinigameTypeManager.Instance> m = this.instancesByType.get(type);
        return m == null ? null : m.remove(number);
    }

    public int nextFreeNumber(String type, int min, int max) {
        Map<Integer, MinigameTypeManager.Instance> m = this.instancesOf(type);

        for (int i = 1; i <= max; i++) {
            if (!m.containsKey(i)) {
                return i;
            }
        }

        return -1;
    }

    public Collection<String> allTypes() {
        return this.instancesByType.keySet();
    }

    public static class Instance {
        public final String serverName;
        public final String pterodactylId;
        public final int instanceNumber;
        public long lastNonEmptyMillis = System.currentTimeMillis();

        public Instance(String serverName, String pterodactylId, int instanceNumber) {
            this.serverName = serverName;
            this.pterodactylId = pterodactylId;
            this.instanceNumber = instanceNumber;
        }
    }
}
