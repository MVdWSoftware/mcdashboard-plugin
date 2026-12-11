/*
 * Copyright (c) 2026 MVdW-Software
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package org.mcdashboard;

import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.mcdashboard.auth.DeviceStore;
import org.mcdashboard.dashboard.DashboardStore;
import org.mcdashboard.placeholder.ExpansionLookup;
import org.mcdashboard.placeholder.PapiCloudLookup;
import org.mcdashboard.placeholder.PapiExpansionLookup;
import org.mcdashboard.placeholder.PapiValueSource;
import org.mcdashboard.placeholder.ValueSource;
import org.mcdashboard.platform.CommandResult;
import org.mcdashboard.platform.Log;
import org.mcdashboard.platform.Permissions;
import org.mcdashboard.platform.Platform;
import org.mcdashboard.platform.ScheduledTask;
import org.mcdashboard.qr.QrMap;
import org.mcdashboard.web.ServerStatus;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/** Spigot and Paper: PlaceholderAPI answers the placeholders and the Bukkit scheduler is the main thread. */
final class SpigotPlatform implements Platform {
    private final JavaPlugin plugin;
    private final Log log;

    SpigotPlatform(JavaPlugin plugin) {
        this.plugin = plugin;
        this.log = Log.of(plugin.getLogger());
    }

    @Override
    public Log log() {
        return log;
    }

    @Override
    public String pluginVersion() {
        return plugin.getDescription().getVersion();
    }

    @Override
    public String serverName() {
        return Bukkit.getServer().getName();
    }

    @Override
    public boolean placeholdersAvailable() {
        return Bukkit.getPluginManager().getPlugin("PlaceholderAPI") != null;
    }

    @Override
    public ValueSource values() {
        return new PapiValueSource(plugin);
    }

    @Override
    public ExpansionLookup expansions() {
        return new PapiExpansionLookup().orElse(new PapiCloudLookup());
    }

    @Override
    public Permissions permissions(DashboardStore dashboards) {
        return new PermissionSync(plugin, dashboards);
    }

    /** A name typed by a client: an online player first, then someone this server has seen before. */
    @Override
    public String playerUuid(String name) {
        Player online = Bukkit.getPlayerExact(name);
        if (online != null) return online.getUniqueId().toString();
        OfflinePlayer offline = Bukkit.getOfflinePlayer(name);
        return offline.hasPlayedBefore() ? offline.getUniqueId().toString() : null;
    }

    @Override
    public ServerStatus status() {
        return new ServerStatus(Bukkit.getMotd(), ServerStatus.icon(Path.of("server-icon.png")), Bukkit.getOnlinePlayers().size(),
                Bukkit.getMaxPlayers(), Bukkit.getVersion(), Bukkit.getPort());
    }

    @Override
    public void runSync(Runnable task) {
        Bukkit.getScheduler().runTask(plugin, task);
    }

    @Override
    public void runSyncLater(Runnable task, long ticks) {
        Bukkit.getScheduler().runTaskLater(plugin, task, ticks);
    }

    @Override
    public ScheduledTask runSyncRepeating(Runnable task, long ticks) {
        var scheduled = Bukkit.getScheduler().runTaskTimer(plugin, task, 0L, ticks);
        return scheduled::cancel;
    }

    /**
     * Runs the command on the main thread, as the console (or, with feedback wanted on Paper, as a console-like sender that
     * collects it) or as an online player. Plain Spigot cannot read a command's feedback, so it reports the command as sent.
     */
    @Override
    public CompletableFuture<CommandResult> runCommand(String command, String playerUuid, boolean capture) {
        CompletableFuture<CommandResult> future = new CompletableFuture<>();
        Bukkit.getScheduler().runTask(plugin, () -> {
            try {
                dispatch(command, playerUuid, capture, future);
            } catch (RuntimeException e) {
                future.completeExceptionally(e);
            }
        });
        return future;
    }

    private void dispatch(String command, String playerUuid, boolean capture, CompletableFuture<CommandResult> future) {
        if (playerUuid != null) {
            Player player = Bukkit.getPlayer(UUID.fromString(playerUuid));
            if (player == null) {
                future.complete(CommandResult.failed("you must be online in the game to run this action"));
            } else {
                future.complete(Bukkit.dispatchCommand(player, command) ? CommandResult.sent() : CommandResult.failed("the server did not accept the command"));
            }
            return;
        }
        List<String> lines = new ArrayList<>();
        var sender = capture ? CommandCapture.create(lines) : null;
        if (sender == null) {
            future.complete(Bukkit.dispatchCommand(Bukkit.getConsoleSender(), command) ? CommandResult.sent() : CommandResult.failed("the server does not know that command"));
        } else if (!Bukkit.dispatchCommand(sender, command)) {
            future.complete(CommandResult.failed("the server does not know that command"));
        } else {
            // Most commands answer while they run; a few answer a tick or two later.
            Bukkit.getScheduler().runTaskLater(plugin, () -> future.complete(CommandResult.captured(lines)), 2L);
        }
    }

    @Override
    public void notifyLinked(DeviceStore.Device device, String prefix, Text text) {
        Bukkit.getScheduler().runTask(plugin, () -> {
            Player p = Bukkit.getPlayer(UUID.fromString(device.playerUuid()));
            if (p != null) {
                QrMap.destroyFor(p); // the code has been used; the map must not stay readable
                p.sendMessage(prefix + text.text(p.getLocale(), "command.linked", "device", device.label()));
                p.sendMessage(text.text(p.getLocale(), "command.linked.hint", "label", "mcd", "id", device.id()));
            }
        });
    }
}
