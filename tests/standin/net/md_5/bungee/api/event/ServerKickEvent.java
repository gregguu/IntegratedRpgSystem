package net.md_5.bungee.api.event;
import net.md_5.bungee.api.config.ServerInfo; import net.md_5.bungee.api.connection.ProxiedPlayer;
public class ServerKickEvent {
  private final ProxiedPlayer player; private final ServerInfo kickedFrom; private ServerInfo cancelServer; private boolean cancelled;
  public ServerKickEvent(ProxiedPlayer player, ServerInfo kickedFrom) { this.player = player; this.kickedFrom = kickedFrom; }
  public ProxiedPlayer getPlayer() { return player; } public ServerInfo getKickedFrom() { return kickedFrom; }
  public void setCancelServer(ServerInfo server) { this.cancelServer = server; } public ServerInfo getCancelServer() { return cancelServer; }
  public void setCancelled(boolean cancelled) { this.cancelled = cancelled; } public boolean isCancelled() { return cancelled; }
}
