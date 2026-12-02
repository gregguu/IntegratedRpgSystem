package com.greg.rpg.integrated.velocity.data;

import com.greg.rpg.integrated.velocity.IntegratedRpgSystem;
import com.greg.rpg.integrated.lib.jedis.Jedis;
import com.greg.rpg.integrated.lib.jedis.JedisPool;
import com.greg.rpg.integrated.lib.jedis.JedisPoolConfig;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.function.Function;

public class RedisManager {
    private final IntegratedRpgSystem plugin;
    private final JedisPool pool;

    public RedisManager(IntegratedRpgSystem plugin, String host, int port, String password) {
        this.plugin = plugin;
        JedisPoolConfig cfg = new JedisPoolConfig();
        cfg.setMaxTotal(64);
        cfg.setMaxIdle(16);
        cfg.setMinIdle(4);
        cfg.setTestOnBorrow(true);
        if (password != null && !password.isEmpty()) {
            this.pool = new JedisPool(cfg, host, port, 2000, password);
        } else {
            this.pool = new JedisPool(cfg, host, port, 2000);
        }

        try (Jedis j = this.pool.getResource()) {
            j.ping();
            plugin.getLogger().info("Connected to Redis at " + host + ":" + port);
        } catch (Exception e) {
            plugin.getLogger().warn("Redis ping failed at startup: " + e.getMessage());
        }
    }

    public void shutdown() {
        if (this.pool != null && !this.pool.isClosed()) {
            this.pool.close();
        }
    }

    public <T> T sync(Function<Jedis, T> fn) {
        try (Jedis j = this.pool.getResource()) {
            return fn.apply(j);
        } catch (Exception e) {
            this.plugin.getLogger().warn("Redis op failed: " + e.getMessage());
            return null;
        }
    }

    public <T> CompletableFuture<T> async(Function<Jedis, T> fn) {
        return CompletableFuture.supplyAsync(() -> this.sync(fn));
    }

    public void asyncRun(Consumer<Jedis> fn) {
        CompletableFuture.runAsync(() -> {
            try (Jedis j = this.pool.getResource()) {
                fn.accept(j);
            } catch (Exception e) {
                this.plugin.getLogger().warn("Redis op failed: " + e.getMessage());
            }
        });
    }

    public String get(String key) {
        return this.sync(j -> j.get(key));
    }

    public void setEx(String key, String value, int seconds) {
        this.asyncRun(j -> j.setex(key, (long)seconds, value));
    }

    public void set(String key, String value) {
        this.asyncRun(j -> j.set(key, value));
    }

    public void del(String key) {
        this.asyncRun(j -> j.del(key));
    }
}
