package com.greg.rpg.integrated.velocity.util;

import com.velocitypowered.api.command.CommandSource;
import com.velocitypowered.api.proxy.Player;

public final class ProxyUtil {
    private ProxyUtil() {
    }

    // null while they're not on a server
    public static String serverName(Player player) {
        return player.getCurrentServer().map(connection -> connection.getServerInfo().getName()).orElse(null);
    }

    // Player name, or CONSOLE for anything else
    public static String name(CommandSource source) {
        return source instanceof Player ? ((Player)source).getUsername() : "CONSOLE";
    }
}
