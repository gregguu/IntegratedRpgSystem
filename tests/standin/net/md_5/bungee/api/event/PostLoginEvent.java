package net.md_5.bungee.api.event;
import net.md_5.bungee.api.connection.ProxiedPlayer;
public class PostLoginEvent { private final ProxiedPlayer player; public PostLoginEvent(ProxiedPlayer p) { player = p; } public ProxiedPlayer getPlayer() { return player; } }
