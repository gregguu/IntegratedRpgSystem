package net.md_5.bungee.api.plugin;
public class Plugin {
  public static net.md_5.bungee.api.ProxyServer nextProxy; public static java.util.logging.Logger nextLogger; public static java.io.File nextDataFolder;
  private final net.md_5.bungee.api.ProxyServer proxy = nextProxy; private final java.util.logging.Logger logger = nextLogger; private final java.io.File dataFolder = nextDataFolder;
  public Plugin() { }
  public void onEnable() { } public void onDisable() { }
  public final net.md_5.bungee.api.ProxyServer getProxy() { return proxy; }
  public java.util.logging.Logger getLogger() { return logger; }
  public final java.io.File getDataFolder() { return dataFolder; }
  public final java.io.InputStream getResourceAsStream(String name) { return getClass().getClassLoader().getResourceAsStream(name); }
}
