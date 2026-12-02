package com.greg.rpg.integrated.velocity.commands;

import com.greg.rpg.integrated.velocity.IntegratedRpgSystem;
import com.greg.rpg.integrated.velocity.util.Text;
import com.velocitypowered.api.command.CommandManager;
import com.velocitypowered.api.command.CommandSource;
import com.velocitypowered.api.command.SimpleCommand;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Proxy command with a name, optional permission and aliases, run with the words after it (same shape as on BungeeCord). */
public abstract class ProxyCommand implements SimpleCommand {
    private final String name;
    private final String permission;
    private final String[] aliases;

    protected ProxyCommand(String name, String permission, String[] aliases) {
        this.name = name;
        this.permission = permission;
        this.aliases = aliases == null ? new String[0] : aliases;
    }

    public abstract void execute(CommandSource sender, String[] args);

    public Iterable<String> onTabComplete(CommandSource sender, String[] args) {
        return Collections.emptyList();
    }

    public void register(IntegratedRpgSystem plugin) {
        CommandManager manager = plugin.getProxy().getCommandManager();
        manager.register(manager.metaBuilder(this.name).aliases(this.aliases).plugin(plugin).build(), this);
    }

    private boolean allowed(CommandSource source) {
        return this.permission == null || this.permission.isEmpty() || source.hasPermission(this.permission);
    }

    @Override
    public final void execute(SimpleCommand.Invocation invocation) {
        CommandSource source = invocation.source();
        if (!this.allowed(source)) {
            // Like BungeeCord - the command exists for everyone and tells you if you can't use it
            source.sendMessage(Text.of("§cYou do not have permission to execute this command!"));
        } else {
            String[] args = invocation.arguments();
            this.execute(source, args);
        }
    }

    @Override
    public final List<String> suggest(SimpleCommand.Invocation invocation) {
        CommandSource source = invocation.source();
        if (!this.allowed(source)) {
            return Collections.emptyList();
        } else {
            // BungeeCord gives one empty word when nothing's typed after the command yet, Velocity gives none
            String[] args = invocation.arguments();
            if (args.length == 0) {
                args = new String[]{""};
            }

            List<String> out = new ArrayList<>();
            Iterable<String> suggestions = this.onTabComplete(source, args);
            if (suggestions != null) {
                for (String suggestion : suggestions) {
                    out.add(suggestion);
                }
            }

            return out;
        }
    }
}
