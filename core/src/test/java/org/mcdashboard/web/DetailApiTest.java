/*
 * Copyright (c) 2026 MVdW-Software
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package org.mcdashboard.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mcdashboard.FakePlatform;
import org.mcdashboard.TestContexts;
import org.mcdashboard.action.ActionDefinition;
import org.mcdashboard.action.ActionService;
import org.mcdashboard.action.AuditLog;
import org.mcdashboard.auth.DeviceStore;
import org.mcdashboard.auth.OtpService;
import org.mcdashboard.auth.PermissionCache;
import org.mcdashboard.auth.RateLimiter;
import org.mcdashboard.auth.TokenService;
import org.mcdashboard.dashboard.Dashboard;
import org.mcdashboard.json.Json;
import org.mcdashboard.placeholder.HistoryService;
import org.mcdashboard.placeholder.PlaceholderDefinition;
import org.mcdashboard.placeholder.PlaceholderService;
import org.mcdashboard.platform.CommandResult;

/** What a player gets of a tile's {@code detail}: only the tiles they may read, and nothing when none is left. */
class DetailApiTest {
    private static final String APP = "MCDashboard/1.2.3 (android)";
    private final HttpClient http = HttpClient.newHttpClient();
    @TempDir
    java.nio.file.Path dir;
    private HttpApi api;
    private String base;
    private String token;

    private static Map<String, Object> map(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) m.put((String) kv[i], kv[i + 1]);
        return m;
    }

    @BeforeEach
    void start() throws Exception {
        Clock clock = Clock.systemUTC();
        OtpService otps = new OtpService(clock, 60);
        PermissionCache permissions = new PermissionCache() {
            @Override
            public boolean has(String playerUuid, String node) {
                return !"no.one".equals(node);
            }
        };
        FakePlatform platform = new FakePlatform() {
            @Override
            public CompletableFuture<CommandResult> runCommand(String command, String playerUuid, boolean capture) {
                return CompletableFuture.completedFuture(CommandResult.sent());
            }
        };
        ActionService actions = new ActionService(ActionDefinition.parseAll(Map.of("gc", map("command", "gc")), m -> { }), permissions, platform,
                new AuditLog(dir.resolve("audit.log"), clock, m -> { }), clock, 100);
        Dashboard dashboard = Dashboard.fromMap("player", map("items", List.of(
                map("placeholder", "tps", "widget", "gauge", "detail", map("title", "Performance", "items", List.of(
                        map("placeholder", "tps", "widget", "area", "width", 4, "height", 3),
                        map("placeholder", "secret", "widget", "text", "row", 3),
                        map("action", "gc", "row", 4, "width", 2)))),
                map("placeholder", "tps", "widget", "number", "row", 1, "detail", map("items", List.of(map("placeholder", "secret", "widget", "text")))),
                map("placeholder", "tps", "widget", "stat", "row", 2, "detail", "auto"),
                map("placeholder", "tps", "widget", "text", "row", 3, "detail", "extra"),
                map("placeholder", "tps", "widget", "text", "row", 4, "detail", "missing"))));
        Dashboard extra = Dashboard.fromMap("extra", map("items", List.of(
                map("placeholder", "tps", "widget", "line", "width", 4, "height", 3, "detail", "auto"),
                map("placeholder", "secret", "widget", "text", "row", 3))));
        PlaceholderService placeholders = new PlaceholderService((t, u) -> "5", clock, 0, List.of(
                PlaceholderDefinition.parseAll(List.of(Map.of("id", "tps", "value", "%server_tps%"),
                        Map.of("id", "secret", "value", "%server_secret%", "permission", "no.one")), m -> { }).toArray(new PlaceholderDefinition[0])));
        ApiContext ctx = TestContexts.context("T", "1", () -> ServerStatus.EMPTY, true, 5, 900, 3600, 0, placeholders,
                new TokenService(new byte[48], clock), new DeviceStore(Files.createTempFile("devices", ".json")), otps,
                new RateLimiter(clock, 100, 60000), List.of(dashboard, extra), Set.of(), new HistoryService(clock, List.of()), null,
                d -> { }, permissions, "en");
        api = new HttpApi(ctx).actions(actions);
        api.start("127.0.0.1", 0, null);
        base = "http://127.0.0.1:" + api.port();
        String otp = otps.create(UUID.randomUUID().toString(), "S");
        token = (String) Json.parseObject(send("POST", "/v1/auth", "{\"otp\":\"" + otp + "\"}", null, null).body()).get("accessToken");
    }

    @AfterEach
    void stop() {
        api.stop();
    }

    private HttpResponse<String> send(String method, String path, String body, String bearer, String accept) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(base + path)).setHeader("User-Agent", APP)
                .method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
        if (bearer != null) b.setHeader("Authorization", "Bearer " + bearer);
        if (accept != null) b.setHeader(HttpApi.ACCEPT_HEADER, accept);
        return http.send(b.build(), HttpResponse.BodyHandlers.ofString());
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> items(String accept) throws Exception {
        return (List<Map<String, Object>>) Json.parseObject(send("GET", "/v1/dashboards/player", null, token, accept).body()).get("items");
    }

    @Test
    @SuppressWarnings("unchecked")
    void aDetailKeepsOnlyTheTilesThePlayerMayReadAndRun() throws Exception {
        List<Map<String, Object>> tiles = items(null);
        Map<String, Object> detail = (Map<String, Object>) tiles.get(0).get("detail");
        assertEquals("Performance", detail.get("title"));
        List<Map<String, Object>> inner = (List<Map<String, Object>>) detail.get("items");
        assertEquals(1, inner.size(), "the secret tile and, for an app that did not ask for them, the action tile are gone");
        assertEquals("area", inner.get(0).get("widget"));
        assertTrue(items("actions").get(0).toString().contains("action=gc"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void aDetailThatNamesAnotherDashboardGetsItsTilesWithoutNeedingItsPermission() throws Exception {
        List<Map<String, Object>> tiles = items(null);
        List<Map<String, Object>> inner = (List<Map<String, Object>>) ((Map<String, Object>) tiles.get(3).get("detail")).get("items");
        assertEquals(1, inner.size(), "the secret tile is left out");
        assertEquals("line", inner.get(0).get("widget"));
        assertFalse(inner.get(0).containsKey("detail"), "a tile in a detail has no detail of its own");
        assertFalse(tiles.get(4).containsKey("detail"), "a reference to a dashboard that is not there");
    }

    @Test
    @SuppressWarnings("unchecked")
    void aDetailWithNothingLeftIsNotTappableAndAutoNeedsNoTiles() throws Exception {
        List<Map<String, Object>> tiles = items(null);
        assertFalse(tiles.get(1).containsKey("detail"));
        assertEquals(Map.of("auto", true), tiles.get(2).get("detail"));
    }
}
