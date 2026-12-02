package com.greg.rpg.integrated.velocity.queue;

import java.util.UUID;

public class QueuePlayer implements Comparable<QueuePlayer> {
    private final UUID uuid;
    private final String name;
    private final int priority;
    private final long joinTime;
    private final boolean spectator;
    private final String requestedServer;
    private long disconnectTime;
    private String partyId;
    private int partySize = 1;

    public QueuePlayer(UUID uuid, String name, int priority) {
        this(uuid, name, priority, false, null);
    }

    public QueuePlayer(UUID uuid, String name, int priority, boolean spectator, String requestedServer) {
        this.uuid = uuid;
        this.name = name;
        this.priority = priority;
        this.joinTime = System.currentTimeMillis();
        this.spectator = spectator;
        this.requestedServer = requestedServer != null && !requestedServer.isEmpty() ? requestedServer : null;
        this.disconnectTime = 0L;
    }

    public UUID getUuid() {
        return this.uuid;
    }

    public String getName() {
        return this.name;
    }

    public int getPriority() {
        return this.priority;
    }

    public long getJoinTime() {
        return this.joinTime;
    }

    public boolean isSpectator() {
        return this.spectator;
    }

    public String getPartyId() {
        return this.partyId;
    }

    public int getPartySize() {
        return this.partySize;
    }

    public void setParty(String partyId, int partySize) {
        this.partyId = partyId;
        this.partySize = Math.max(1, partySize);
    }

    public String getRequestedServer() {
        return this.requestedServer;
    }

    public long getDisconnectTime() {
        return this.disconnectTime;
    }

    public void markDisconnected() {
        this.disconnectTime = System.currentTimeMillis();
    }

    public void markReconnected() {
        this.disconnectTime = 0L;
    }

    public boolean isDisconnected() {
        return this.disconnectTime > 0L;
    }

    public int compareTo(QueuePlayer other) {
        int byPrio = Integer.compare(other.priority, this.priority);
        if (byPrio != 0) {
            return byPrio;
        } else {
            int byTime = Long.compare(this.joinTime, other.joinTime);
            return byTime != 0 ? byTime : this.uuid.compareTo(other.uuid);
        }
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        } else {
            return !(o instanceof QueuePlayer) ? false : this.uuid.equals(((QueuePlayer)o).uuid);
        }
    }

    @Override
    public int hashCode() {
        return this.uuid.hashCode();
    }
}
