package net.md_5.bungee.api.scheduler;
public interface TaskScheduler { ScheduledTask schedule(net.md_5.bungee.api.plugin.Plugin owner, Runnable task, long delay, long period, java.util.concurrent.TimeUnit unit); }
