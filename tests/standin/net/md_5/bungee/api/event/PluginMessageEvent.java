package net.md_5.bungee.api.event;
import net.md_5.bungee.api.connection.Connection;
public class PluginMessageEvent {
  private final Connection sender, receiver; private final String tag; private final byte[] data; private boolean cancelled;
  public PluginMessageEvent(Connection sender, Connection receiver, String tag, byte[] data) { this.sender = sender; this.receiver = receiver; this.tag = tag; this.data = data; }
  public byte[] getData() { return data; } public Connection getSender() { return sender; } public String getTag() { return tag; }
  public void setCancelled(boolean cancelled) { this.cancelled = cancelled; } public boolean isCancelled() { return cancelled; }
}
