/*
 * Copyright (c) 2026 MVdW-Software
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package org.mcdashboard.nukkit;

import org.mcdashboard.auth.DeviceStore;
import org.mcdashboard.dashboard.DashboardStore;
import org.mcdashboard.placeholder.ExpansionLookup;
import org.mcdashboard.placeholder.ValueSource;
import org.mcdashboard.platform.Log;
import org.mcdashboard.platform.Permissions;
import org.mcdashboard.platform.Platform;
import org.mcdashboard.platform.ScheduledTask;
import org.mcdashboard.web.ServerStatus;
import org.powernukkitx.placeholderapi.PlaceholderAPI;
import org.powernukkitx.plugin.PluginBase;

import java.util.UUID;

/** PowerNukkitX: the hub's PlaceholderAPI answers the placeholders and the server scheduler is the main thread. */
final class NukkitPlatform implements Platform {
    private final PluginBase plugin;
    private final Log log;

    NukkitPlatform(PluginBase plugin) {
        this.plugin = plugin;
        var logger = plugin.getLogger();
        this.log = new Log() {
            @Override
            public void info(String message) {
                logger.info(message);
            }

            @Override
            public void warning(String message) {
                logger.warning(message);
            }

            @Override
            public void severe(String message) {
                logger.error(message);
            }
        };
    }

    @Override
    public Log log() {
        return log;
    }

    /** Placeholders here have PowerNukkitX names ({@code %player%}, {@code %server_tps%}), so the defaults differ. */
    @Override
    public String defaultsFolder() {
        return "nukkit/";
    }

    /** The PlaceholderAPI for PowerNukkitX has no way to list what is registered. */
    @Override
    public boolean supportsCatalog() {
        return false;
    }

    @Override
    public String pluginVersion() {
        return plugin.getDescription().getVersion();
    }

    @Override
    public String serverName() {
        return plugin.getServer().getName();
    }

    @Override
    public boolean placeholdersAvailable() {
        return plugin.getServer().getPluginManager().getPlugin("PlaceholderAPI") != null && PlaceholderAPI.get() != null;
    }

    @Override
    public ValueSource values() {
        return new NukkitValueSource(plugin);
    }

    @Override
    public ExpansionLookup expansions() {
        return id -> null;
    }

    @Override
    public Permissions permissions(DashboardStore dashboards) {
        return new NukkitPermissions(plugin, dashboards);
    }

    /** A name typed by a client: an online player first, then someone with saved player data on this server. */
    @Override
    public String playerUuid(String name) {
        var server = plugin.getServer();
        var online = server.getPlayerExact(name);
        if (online != null) return online.getUniqueId().toString();
        return server.hasOfflinePlayerData(name) ? server.getOfflinePlayer(name).getUniqueId().toString() : null;
    }

    @Override
    public ServerStatus status() {
        var server = plugin.getServer();
        return new ServerStatus(server.getMotd(), null, server.getOnlinePlayers().size(), server.getMaxPlayers(),
                server.getVersion(), server.getPort());
    }

    @Override
    public void runSync(Runnable task) {
        plugin.getServer().getScheduler().scheduleTask(plugin, task);
    }

    @Override
    public void runSyncLater(Runnable task, long ticks) {
        plugin.getServer().getScheduler().scheduleDelayedTask(plugin, task, (int) ticks);
    }

    @Override
    public ScheduledTask runSyncRepeating(Runnable task, long ticks) {
        var handler = plugin.getServer().getScheduler().scheduleDelayedRepeatingTask(plugin, task, 1, (int) ticks);
        return handler::cancel;
    }

    /** Runs the command as the console (its feedback collected when wanted) or as an online player (whose feedback goes to the player). */
    @Override
    public java.util.concurrent.CompletableFuture<org.mcdashboard.platform.CommandResult> runCommand(String command, String playerUuid, boolean capture) {
        var future = new java.util.concurrent.CompletableFuture<org.mcdashboard.platform.CommandResult>();
        runSync(() -> {
            try {
                var server = plugin.getServer();
                org.powernukkitx.command.CommandSender sender = server.getConsoleSender();
                // The console's feedback is collected; what a command says to a player goes to that player.
                java.util.List<String> lines = capture && playerUuid == null ? new java.util.ArrayList<>() : null;
                if (lines != null) sender = new CapturingConsole(lines);
                if (playerUuid != null) {
                    var player = server.getPlayer(UUID.fromString(playerUuid));
                    if (player.isEmpty()) {
                        future.complete(org.mcdashboard.platform.CommandResult.failed("you must be online in the game to run this action"));
                        return;
                    }
                    sender = player.get();
                }
                if (server.executeCommand(sender, command) <= 0) {
                    future.complete(org.mcdashboard.platform.CommandResult.failed("the server does not know that command"));
                } else if (lines == null) {
                    future.complete(org.mcdashboard.platform.CommandResult.sent());
                } else {
                    // Most commands answer while they run; a few answer a tick or two later.
                    runSyncLater(() -> future.complete(org.mcdashboard.platform.CommandResult.captured(lines)), 2);
                }
            } catch (Exception e) {
                future.completeExceptionally(e);
            }
        });
        return future;
    }

    @Override
    public void notifyLinked(DeviceStore.Device device, String prefix, Text text) {
        runSync(() -> plugin.getServer().getPlayer(UUID.fromString(device.playerUuid())).ifPresent(p -> {
            p.sendMessage(prefix + text.text(null, "command.linked", "device", device.label()));
            p.sendMessage(text.text(null, "command.linked.hint", "label", "mcd", "id", device.id()));
        }));
    }
}
