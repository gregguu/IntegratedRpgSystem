package net.md_5.bungee.api.connection;
public interface Server extends Connection { net.md_5.bungee.api.config.ServerInfo getInfo(); void sendData(String channel, byte[] data); }
