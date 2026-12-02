package com.greg.rpg.integrated.velocity.util;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;

/** Turns the plugin's legacy color coded strings (section sign codes) into Velocity chat text. */
public final class Text {
    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.builder()
        .character('§')
        .hexColors()
        .useUnusualXRepeatedCharacterHexFormat()
        .build();

    private Text() {
    }

    public static Component of(String legacy) {
        return legacy == null ? Component.empty() : LEGACY.deserialize(legacy);
    }
}
