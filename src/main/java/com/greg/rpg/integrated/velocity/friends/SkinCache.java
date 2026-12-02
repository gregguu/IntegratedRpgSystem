package com.greg.rpg.integrated.velocity.friends;

import com.greg.rpg.integrated.velocity.IntegratedRpgSystem;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.util.GameProfile;
import java.util.UUID;

public class SkinCache {
    private static final int TTL_SECONDS = 2592000;
    private final IntegratedRpgSystem plugin;
    private boolean warned = false;

    public SkinCache(IntegratedRpgSystem plugin) {
        this.plugin = plugin;
    }

    public void capture(Player player) {
        UUID id = player.getUniqueId();
        String encoded = this.extract(player);
        if (encoded != null) {
            this.plugin.getRedisManager().asyncRun(j -> j.setex("skin:" + id, (long)TTL_SECONDS, encoded));
        }
    }

    private String extract(Player player) {
        try {
            for (GameProfile.Property property : player.getGameProfileProperties()) {
                if ("textures".equals(property.getName())) {
                    String value = property.getValue();
                    if (value != null && !value.isEmpty()) {
                        String signature = property.getSignature();
                        // Velocity gives an empty signature for unsigned properties where BungeeCord gave none
                        return signature == null || signature.isEmpty() ? value : value + "|" + signature;
                    }

                    return null;
                }
            }
        } catch (Throwable t) {
            if (!this.warned) {
                this.warned = true;
                this.plugin
                    .getLogger()
                    .info("Could not read login skin profile (" + t.getClass().getSimpleName() + "); friend heads will fall back to a default skin.");
            }
        }

        return null;
    }
}
