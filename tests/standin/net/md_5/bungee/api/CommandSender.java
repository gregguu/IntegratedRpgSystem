package net.md_5.bungee.api;
public interface CommandSender { String getName(); boolean hasPermission(String permission); void sendMessage(net.md_5.bungee.api.chat.BaseComponent message); }
