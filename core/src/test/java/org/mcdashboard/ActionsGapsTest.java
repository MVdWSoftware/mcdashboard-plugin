/*
 * Copyright (c) 2026 MVdW-Software
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package org.mcdashboard;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.ServerSocket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mcdashboard.config.ConfigView;
import org.mcdashboard.dashboard.Dashboard;
import org.mcdashboard.dashboard.DashboardStore;
import org.mcdashboard.platform.CommandResult;
import org.mcdashboard.platform.Platform;
import org.mcdashboard.stats.PluginStats;
import org.mcdashboard.web.ProxyLink;

/** The smaller pieces of the actions feature: settings, startup, dashboard tiles, command results and proxy reachability. */
class ActionsGapsTest {
    @TempDir
    Path data;
    private Services services;

    @AfterEach
    void stop() {
        if (services != null) services.stop();
    }

    private static Map<String, Object> map(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) m.put((String) kv[i], kv[i + 1]);
        return m;
    }

    private static Map<String, Object> config(Object... kv) {
        Map<String, Object> root = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) {
            String[] path = ((String) kv[i]).split("\\.");
            Map<String, Object> m = root;
            for (int j = 0; j < path.length - 1; j++) {
                @SuppressWarnings("unchecked")
                Map<String, Object> next = (Map<String, Object>) m.computeIfAbsent(path[j], k -> new LinkedHashMap<String, Object>());
                m = next;
            }
            m.put(path[path.length - 1], kv[i + 1]);
        }
        return root;
    }

    private static int freePort() throws Exception {
        try (ServerSocket s = new ServerSocket(0)) {
            return s.getLocalPort();
        }
    }

    @Test
    void actionsAreOffByDefaultAndTheRateIsClamped() {
        Settings s = Settings.load(ConfigView.of(config()), m -> { });
        assertFalse(s.actionsEnabled());
        assertEquals(30, s.actionsPerMinute());
        Settings on = Settings.load(ConfigView.of(config("actions.enabled", true, "actions.requests-per-minute", 100_000)), m -> { });
        assertTrue(on.actionsEnabled());
        assertEquals(600, on.actionsPerMinute());
        assertEquals(1, Settings.load(ConfigView.of(config("actions.requests-per-minute", 0)), m -> { }).actionsPerMinute());
    }

    @Test
    void startingWithActionsReportsMistakesAndWatchesTheirPermissions() throws Exception {
        Files.writeString(data.resolve("actions.yml"), """
                actions:
                  save-all:
                    command: save-all
                  maintenance:
                    on: maintenance on
                    off: maintenance off
                    state: not-a-placeholder
                  broken:
                    command: say {nope}
                """);
        FakePlatform platform = new FakePlatform();
        Settings settings = Settings.load(ConfigView.of(config("server.enabled", true, "server.host", "127.0.0.1", "server.port", freePort(),
                "server.tls.mode", "off", "server.websocket.enabled", false, "actions.enabled", true)), m -> { });
        SnakeYamlCodec yaml = new SnakeYamlCodec();
        DataFolder files = new DataFolder(data, yaml, "defaults", List.of("player.yml"), platform.log());
        services = new Services(platform, settings, files, new DashboardStore(files.resolve("dashboards"), yaml, platform.log()::warning),
                () -> false, new PluginStats(Clock.systemUTC()), null, (language, key, args) -> key);
        assertTrue(services.start(), platform.logged.toString());
        assertTrue(platform.logged.stream().anyMatch(l -> l.contains("2 action(s) offered")), platform.logged.toString());
        assertTrue(platform.logged.stream().anyMatch(l -> l.contains("'broken'") && l.contains("ignored")), platform.logged.toString());
        assertTrue(platform.logged.stream().anyMatch(l -> l.contains("not-a-placeholder")), platform.logged.toString());
        assertTrue(platform.permissionCalls.contains("watch 2"), platform.permissionCalls.toString());
    }

    @Test
    void withoutTheSwitchNothingIsStartedOrWatched() throws Exception {
        FakePlatform platform = new FakePlatform();
        Settings settings = Settings.load(ConfigView.of(config("server.enabled", true, "server.host", "127.0.0.1", "server.port", freePort(),
                "server.tls.mode", "off", "server.websocket.enabled", false)), m -> { });
        SnakeYamlCodec yaml = new SnakeYamlCodec();
        DataFolder files = new DataFolder(data, yaml, "defaults", List.of("player.yml"), platform.log());
        services = new Services(platform, settings, files, new DashboardStore(files.resolve("dashboards"), yaml, platform.log()::warning),
                () -> false, new PluginStats(Clock.systemUTC()), null, (language, key, args) -> key);
        assertTrue(services.start(), platform.logged.toString());
        assertFalse(platform.logged.stream().anyMatch(l -> l.contains("action(s)")), platform.logged.toString());
    }

    @Test
    @SuppressWarnings("unchecked")
    void anActionTileNeedsNoPlaceholderAndSurvivesASaveAndReload() throws Exception {
        Dashboard d = Dashboard.fromMap("tools", map("items", List.of(
                map("action", " warn ", "column", 0, "row", 0, "width", 2),
                map("action", "maintenance", "widget", "switch", "placeholder", "maintenance-on", "title", "Maintenance", "column", 2, "row", 0, "width", 2),
                map("widget", "number"),
                map("action", "  "))));
        assertEquals(2, d.items().size());
        Dashboard.Item button = d.items().get(0);
        assertEquals("warn", button.action());
        assertEquals("button", button.widget());
        assertNull(button.placeholder());
        assertEquals("switch", d.items().get(1).widget());
        assertEquals("maintenance-on", d.items().get(1).placeholder());
        Map<String, Object> json = d.toJson(List.of(), "en");
        List<Map<String, Object>> items = (List<Map<String, Object>>) json.get("items");
        assertFalse(items.get(0).containsKey("placeholder"));
        assertEquals("warn", items.get(0).get("action"));
        assertEquals("maintenance", items.get(1).get("action"));
        assertEquals(button, button.withPlaceholders(List.of()));

        SnakeYamlCodec yaml = new SnakeYamlCodec();
        DashboardStore store = new DashboardStore(data.resolve("dashboards"), yaml, m -> { });
        store.save(d, "steve");
        Dashboard back = store.all().stream().filter(x -> x.id().equals("tools")).findFirst().orElseThrow();
        assertEquals("warn", back.items().get(0).action());
        assertNull(back.items().get(0).placeholder());
        assertEquals("maintenance-on", back.items().get(1).placeholder());
    }

    @Test
    void commandFeedbackIsCleanedAndCapped() {
        assertTrue(new CommandResult(true, false, null, null).output().isEmpty());
        List<String> lines = new ArrayList<>();
        lines.add("§aGreen§r text");
        lines.add("   ");
        lines.add("x".repeat(CommandResult.MAX_LINE + 50));
        for (int i = 0; i < 100; i++) lines.add("line " + i);
        CommandResult r = CommandResult.captured(lines);
        assertTrue(r.ran());
        assertTrue(r.captured());
        assertEquals("Green text", r.output().get(0));
        assertEquals(CommandResult.MAX_LINE, r.output().get(1).length());
        assertEquals(CommandResult.MAX_LINES, r.output().size());
        assertTrue(CommandResult.failed("why").error().equals("why") && !CommandResult.failed("why").ran());
        assertTrue(CommandResult.sent().ran() && !CommandResult.sent().captured());
    }

    @Test
    void thePlatformDefaultCannotRunCommands() throws Exception {
        CommandResult r = new FakePlatform().runCommand("say hi", null, false).get();
        assertFalse(r.ran());
        Platform bare = new FakePlatform();
        assertEquals("this platform cannot run commands", bare.runCommand("x", "u", true).get().error());
    }

    @Test
    void featuresThroughAProxyNeedTheProxyToCarryThem() {
        assertTrue(ProxyLink.reachable("actions", null, null, null));
        assertFalse(ProxyLink.reachable("actions", "tunnel", null, null));
        assertFalse(ProxyLink.reachable("actions", "tunnel", null, () -> null));
        assertFalse(ProxyLink.reachable("actions", "tunnel", null, () -> Set.of("push")));
        assertTrue(ProxyLink.reachable("actions", "TUNNEL", null, () -> Set.of("actions")));
        assertFalse(ProxyLink.reachable("actions", "proxy", null, null));
        assertTrue(ProxyLink.reachable("actions", "proxy", "push, actions", null));
        assertTrue(ProxyLink.CARRIED.contains("actions"));
    }
}
