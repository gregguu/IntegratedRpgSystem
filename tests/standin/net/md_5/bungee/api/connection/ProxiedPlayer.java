package net.md_5.bungee.api.connection;
import net.md_5.bungee.api.CommandSender; import net.md_5.bungee.api.config.ServerInfo;
public interface ProxiedPlayer extends Connection, CommandSender {
  void connect(ServerInfo target); String getName(); PendingConnection getPendingConnection(); Server getServer(); java.util.UUID getUniqueId();
  boolean hasPermission(String permission); void sendMessage(net.md_5.bungee.api.chat.BaseComponent message);
}
