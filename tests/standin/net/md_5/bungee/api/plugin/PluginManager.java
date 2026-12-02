package net.md_5.bungee.api.plugin;
public class PluginManager {
  public final java.util.List<Command> commands = new java.util.ArrayList<>(); public final java.util.List<Listener> listeners = new java.util.ArrayList<>();
  public void registerCommand(Plugin plugin, Command command) { commands.add(command); }
  public void registerListener(Plugin plugin, Listener listener) { listeners.add(listener); }
}
