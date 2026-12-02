package net.md_5.bungee.api.event;
import net.md_5.bungee.api.connection.ProxiedPlayer;
public class ServerSwitchEvent { private final ProxiedPlayer player; public ServerSwitchEvent(ProxiedPlayer p) { player = p; } public ProxiedPlayer getPlayer() { return player; } }
