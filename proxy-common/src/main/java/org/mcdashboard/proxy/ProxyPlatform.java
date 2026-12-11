/*
 * Copyright (c) 2026 MVdW-Software
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package org.mcdashboard.proxy;

import org.mcdashboard.auth.DeviceStore;
import org.mcdashboard.dashboard.DashboardStore;
import org.mcdashboard.placeholder.ExpansionLookup;
import org.mcdashboard.placeholder.ValueSource;
import org.mcdashboard.platform.CommandResult;
import org.mcdashboard.platform.Log;
import org.mcdashboard.platform.Permissions;
import org.mcdashboard.platform.Platform;
import org.mcdashboard.platform.ScheduledTask;
import org.mcdashboard.web.ServerStatus;

import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.UUID;
import org.mcdashboard.config.YamlCodec;

/**
 * The core's {@link Platform} on a proxy. There is no placeholder engine, so {@link ProxyValueSource} answers; there is
 * no main thread or tick, so "main thread" work runs on the proxy's scheduler and a tick is 50 ms. Call {@link #close()}
 * when the plugin is disabled.
 */
public final class ProxyPlatform implements Platform, AutoCloseable {
    private final ProxyAdapter adapter;
    private final Log log;
    private final String version;
    private final ProxyConfig config;
    private final long startedMs;
    private final ServerPinger pinger;
    private final Federation federation;
    private final ProxyValueSource values;
    private ProxyPermissions permissions;

    /**
     * Creates a new proxy platform with the given components.
     *
     * @param adapter The proxy adapter for server and player queries.
     * @param log The logger to write messages through.
     * @param pluginVersion The version string of this plugin.
     * @param dataDir The plugin's data directory path.
     * @param yaml The YAML codec for configuration parsing.
     * @param fetcher How to fetch placeholder values from backend servers.
     * @param probe Custom probe for server reachability checks; null for default TCP.
     * @param clock The clock used for time-based operations.
     * @param proxyStartedMs When the proxy process started, in milliseconds since epoch.
     */
    public ProxyPlatform(ProxyAdapter adapter, Log log, String pluginVersion, Path dataDir, YamlCodec yaml, BackendFetcher fetcher,
                         ServerPinger.Probe probe, Clock clock, long proxyStartedMs) {
        this.adapter = adapter;
        this.log = log;
        this.version = pluginVersion;
        this.config = ProxyConfig.load(dataDir, yaml, log::warning);
        this.startedMs = proxyStartedMs;
        this.pinger = probe == null ? new ServerPinger(adapter) : new ServerPinger(adapter, probe);
        this.federation = config.backends().isEmpty() ? null : new Federation(config.backends(), fetcher, clock, log::warning);
        this.values = new ProxyValueSource(adapter, pinger, federation, clock, proxyStartedMs);
    }

    /**
     * The production wiring: real TCP checks, the HTTP fetcher and the JVM start as proxy start.
     *
     * @param adapter The proxy-specific adapter implementation.
     * @param log The logger to use for output.
     * @param pluginVersion The version string of this plugin.
     * @param dataDir The plugin's data directory path.
     * @param yaml The YAML codec for configuration parsing.
     * @return A fully wired ProxyPlatform ready to use.
     */
    public static ProxyPlatform create(ProxyAdapter adapter, Log log, String pluginVersion, Path dataDir, YamlCodec yaml) {
        return new ProxyPlatform(adapter, log, pluginVersion, dataDir, yaml, new HttpBackendFetcher(pluginVersion), null,
                Clock.systemUTC(), java.lang.management.ManagementFactory.getRuntimeMXBean().getStartTime());
    }

    /**
     * The loaded network configuration.
     *
     * @return The network configuration.
     */
    public ProxyConfig config() {
        return config;
    }

    /**
     * The server reachability checker for backend servers.
     *
     * @return The server pinger.
     */
    public ServerPinger pinger() {
        return pinger;
    }

    /**
     * The federation manager for cross-backend placeholder sharing; null when no backends are configured.
     *
     * @return The federation manager, or null when federation is off.
     */
    public Federation federation() {
        return federation;
    }

    /**
     * The permission snapshots; null until the core has started. Platform listeners call {@code playerChanged}.
     *
     * @return The proxy permissions manager, or null before the core starts.
     */
    public ProxyPermissions permissions() {
        return permissions;
    }

    @Override
    public Log log() {
        return log;
    }

    @Override
    public String defaultsFolder() {
        return "proxy/";
    }

    @Override
    public List<String> defaultDashboards() {
        return List.of("player", "network");
    }

    @Override
    public String pluginVersion() {
        return version;
    }

    @Override
    public String serverName() {
        return adapter.platformName() + " network";
    }

    /** The built-in placeholders need nothing installed. */
    @Override
    public boolean placeholdersAvailable() {
        return true;
    }

    @Override
    public ValueSource values() {
        pinger.start(config.pingIntervalSeconds());
        if (federation != null) {
            federation.start(config.federationIntervalSeconds());
            log.info("Federation on: " + config.backends().size() + " backend server(s) are read every " + config.federationIntervalSeconds() + " s.");
        }
        return values;
    }

    @Override
    public ExpansionLookup expansions() {
        return values.lookup();
    }

    @Override
    public synchronized Permissions permissions(DashboardStore dashboards) {
        if (permissions != null) permissions.stop();
        permissions = new ProxyPermissions(adapter, dashboards);
        return permissions;
    }

    /** A name typed by a client: a player connected to this proxy. */
    @Override
    public String playerUuid(String name) {
        return adapter.playerByName(name).map(p -> p.uuid().toString()).orElse(null);
    }

    @Override
    public ServerStatus status() {
        return new ServerStatus(adapter.motd(), null, adapter.onlinePlayers(), Math.max(0, adapter.maxPlayers()),
                adapter.proxyVersion(), adapter.port());
    }

    @Override
    public void runSync(Runnable task) {
        adapter.schedule(task, 0, 0);
    }

    @Override
    public void runSyncLater(Runnable task, long ticks) {
        adapter.schedule(task, Ticks.toMillis(ticks), 0);
    }

    @Override
    public ScheduledTask runSyncRepeating(Runnable task, long ticks) {
        var scheduled = adapter.schedule(task, 0, Math.max(1, ticks) * Ticks.MILLIS_PER_TICK);
        return scheduled::cancel;
    }

    /** Runs a proxy command (for example {@code alert} or {@code send}); the proxy's feedback is not readable, so it is only "sent". */
    @Override
    public java.util.concurrent.CompletableFuture<CommandResult> runCommand(String command, String playerUuid, boolean capture) {
        UUID player = playerUuid == null ? null : UUID.fromString(playerUuid);
        if (player != null && adapter.player(player).isEmpty()) {
            return java.util.concurrent.CompletableFuture.completedFuture(CommandResult.failed("you must be online on the network to run this action"));
        }
        // The console's feedback can be collected; what a command says to a player goes to that player.
        if (capture && player == null) {
            return adapter.dispatchCapturing(command).thenApply(c -> !c.ran() ? CommandResult.failed("the proxy does not know that command")
                    : c.lines() == null ? CommandResult.sent() : CommandResult.captured(c.lines()));
        }
        return adapter.dispatch(command, player).thenApply(ok -> ok ? CommandResult.sent()
                : CommandResult.failed("the proxy does not know that command"));
    }

    @Override
    public void notifyLinked(DeviceStore.Device device, String prefix, Text text) {
        UUID uuid = UUID.fromString(device.playerUuid());
        String language = adapter.locale(uuid);
        adapter.message(uuid, prefix + text.text(language, "command.linked", "device", device.label())
                + "\n" + text.text(language, "command.linked.hint", "label", "mcd", "id", device.id()));
    }

    @Override
    public synchronized void close() {
        pinger.close();
        if (federation != null) federation.close();
        if (permissions != null) permissions.stop();
    }
}
