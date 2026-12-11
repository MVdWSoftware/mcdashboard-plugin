/*
 * Copyright (c) 2026 MVdW-Software
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package org.mcdashboard.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.ArrayList;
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
import org.mcdashboard.dashboard.LocalizedText;
import org.mcdashboard.json.Json;
import org.mcdashboard.placeholder.HistoryService;
import org.mcdashboard.placeholder.PlaceholderDefinition;
import org.mcdashboard.placeholder.PlaceholderService;
import org.mcdashboard.platform.CommandResult;

/** {@code /v1/actions}, the {@code actions} feature and the action tiles of the dashboards. */
class ActionsApiTest {
    private static final String APP = "MCDashboard/1.2.3 (android)";
    private final HttpClient http = HttpClient.newHttpClient();
    private final List<String> commands = new ArrayList<>();
    @TempDir
    Path dir;
    private HttpApi api;
    private ActionService service;
    private OtpService otps;
    private ApiContext ctx;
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
        otps = new OtpService(clock, 60);
        // Everybody holds everything, except the one node nobody has.
        PermissionCache permissions = new PermissionCache() {
            @Override
            public boolean has(String playerUuid, String node) {
                return !"nobody.has.this".equals(node);
            }
        };
        FakePlatform platform = new FakePlatform() {
            @Override
            public CompletableFuture<CommandResult> runCommand(String command, String playerUuid, boolean capture) {
                commands.add(command);
                return CompletableFuture.completedFuture(CommandResult.sent());
            }
        };
        Map<String, Object> section = new LinkedHashMap<>();
        section.put("warn", map("command", "say in {minutes}", "title", "Warn", "cooldown", "1m",
                "args", map("minutes", map("type", "int", "min", 1, "max", 30, "default", 5))));
        section.put("reboot", map("command", "say rebooting", "confirm", true));
        section.put("secret", map("command", "op {player}", "permission", "nobody.has.this", "args", map("player", map("type", "player"))));
        service = new ActionService(ActionDefinition.parseAll(section, m -> { }), permissions, platform,
                new AuditLog(dir.resolve("audit.log"), clock, m -> { }), clock, 100);
        Dashboard dashboard = new Dashboard("player", LocalizedText.of("Player"), null, 1, null, null, List.of(
                new Dashboard.Item(List.of("online"), "number", LocalizedText.of("Online"), 0, 0, 2, 1),
                new Dashboard.Item(List.of(), "button", LocalizedText.of("Warn"), 2, 0, 2, 1, null, null, "warn"),
                new Dashboard.Item(List.of(), "button", LocalizedText.of("Secret"), 0, 1, 2, 1, null, null, "secret"),
                new Dashboard.Item(List.of(), "button", LocalizedText.of("Gone"), 2, 1, 2, 1, null, null, "missing")));
        PlaceholderService placeholders = new PlaceholderService((t, u) -> "5", clock, 0,
                List.of(PlaceholderDefinition.parseAll(List.of(Map.of("id", "online", "value", "%server_online%")), m -> { }).get(0)));
        ctx = TestContexts.context("T", "1", () -> ServerStatus.EMPTY, true, 5, 900, 3600, 0, placeholders,
                new TokenService(new byte[48], clock), new DeviceStore(Files.createTempFile("devices", ".json")), otps,
                new RateLimiter(clock, 100, 60000), List.of(dashboard), Set.of(), new HistoryService(clock, List.of()), null,
                d -> { }, permissions, "en");
        api = new HttpApi(ctx).actions(service);
        api.start("127.0.0.1", 0, null);
        base = "http://127.0.0.1:" + api.port();
        String otp = otps.create(UUID.randomUUID().toString(), "S");
        token = (String) Json.parseObject(send("POST", "/v1/auth", "{\"otp\":\"" + otp + "\"}", null, null).body()).get("accessToken");
    }

    @AfterEach
    void stop() {
        api.stop();
    }

    private HttpResponse<String> send(String method, String path, String body, String bearer, Map<String, String> headers) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(base + path)).setHeader("User-Agent", APP)
                .method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
        if (bearer != null) b.setHeader("Authorization", "Bearer " + bearer);
        if (headers != null) headers.forEach(b::setHeader);
        return http.send(b.build(), HttpResponse.BodyHandlers.ofString());
    }

    @SuppressWarnings("unchecked")
    private List<String> features(Map<String, String> headers) throws Exception {
        return (List<String>) Json.parseObject(send("GET", "/v1/info", null, null, headers).body()).get("features");
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> items(Map<String, String> headers) throws Exception {
        HttpResponse<String> r = send("GET", "/v1/dashboards/player", null, token, headers);
        assertEquals(200, r.statusCode());
        return (List<Map<String, Object>>) Json.parseObject(r.body()).get("items");
    }

    @Test
    void theFeatureIsAdvertisedOnlyWhenThereAreActions() throws Exception {
        assertTrue(features(null).contains("actions"));
        api.actions(null);
        assertFalse(features(null).contains("actions"));
        assertEquals(404, send("GET", "/v1/actions", null, token, null).statusCode());
        ActionService empty = new ActionService(List.of(), new PermissionCache(), new FakePlatform(),
                new AuditLog(dir.resolve("e.log"), Clock.systemUTC(), m -> { }), Clock.systemUTC(), 10);
        api.actions(empty);
        assertFalse(features(null).contains("actions"));
        assertEquals(404, send("GET", "/v1/actions", null, token, null).statusCode());
        assertEquals(404, send("POST", "/v1/actions/warn", "{}", token, null).statusCode());
    }

    @Test
    void aProxyThatDoesNotCarryActionsHidesThemEverywhere() throws Exception {
        Map<String, String> viaProxy = Map.of(ProxyLink.HEADER, "proxy", ProxyLink.FEATURES_HEADER, "presets,push");
        assertFalse(features(viaProxy).contains("actions"));
        assertEquals(404, send("POST", "/v1/actions/warn", "{}", token, viaProxy).statusCode());
        assertEquals(404, send("GET", "/v1/actions", null, token, viaProxy).statusCode());
        Map<String, String> carrying = Map.of(ProxyLink.HEADER, "proxy", ProxyLink.FEATURES_HEADER, "presets,actions");
        assertTrue(features(carrying).contains("actions"));
        assertEquals(200, send("GET", "/v1/actions", null, token, carrying).statusCode());
        Map<String, String> tunnel = Map.of(ProxyLink.HEADER, "tunnel");
        assertFalse(features(tunnel).contains("actions"));
        assertEquals(404, send("GET", "/v1/actions", null, token, tunnel).statusCode());
    }

    @Test
    @SuppressWarnings("unchecked")
    void thePairedPlayerListsOnlyWhatTheyMayRunWithoutTheCommand() throws Exception {
        assertEquals(401, send("GET", "/v1/actions", null, null, null).statusCode());
        HttpResponse<String> r = send("GET", "/v1/actions", null, token, null);
        assertEquals(200, r.statusCode());
        assertEquals("no-store", r.headers().firstValue("Cache-Control").orElse(""));
        List<Map<String, Object>> list = (List<Map<String, Object>>) Json.parseObject(r.body()).get("actions");
        assertEquals(2, list.size());
        assertEquals("warn", list.get(0).get("id"));
        assertEquals("reboot", list.get(1).get("id"));
        assertEquals("Warn", list.get(0).get("title"));
        assertFalse(r.body().contains("say in"));
        assertFalse(r.body().contains("secret"));
        assertEquals(405, send("DELETE", "/v1/actions", null, token, null).statusCode());
    }

    @Test
    void anActionRunsAndAsksNobodyForTheCommand() throws Exception {
        HttpResponse<String> r = send("POST", "/v1/actions/warn", "{\"args\":{\"minutes\":12},\"requestId\":\"request-0001\"}", token, null);
        assertEquals(200, r.statusCode());
        assertEquals(List.of("say in 12"), commands);
        assertEquals(true, Json.parseObject(r.body()).get("ok"));
        // The same request again changes nothing, even though the action is cooling down.
        assertEquals(200, send("POST", "/v1/actions/warn", "{\"args\":{\"minutes\":12},\"requestId\":\"request-0001\"}", token, null).statusCode());
        assertEquals(1, commands.size());
        HttpResponse<String> cooling = send("POST", "/v1/actions/warn", "{}", token, null);
        assertEquals(429, cooling.statusCode());
        assertEquals("60", cooling.headers().firstValue("Retry-After").orElse(""));
        assertEquals(1, commands.size());
    }

    @Test
    void anActionThatAsksFirstNeedsItsPreparedToken() throws Exception {
        HttpResponse<String> refused = send("POST", "/v1/actions/reboot", "{}", token, null);
        assertEquals(428, refused.statusCode());
        assertEquals("confirm-required", Json.parseObject(refused.body()).get("code"));
        assertTrue(commands.isEmpty());

        HttpResponse<String> prepared = send("POST", "/v1/actions/reboot/prepare", "{}", token, null);
        assertEquals(200, prepared.statusCode());
        assertEquals("no-store", prepared.headers().firstValue("Cache-Control").orElse(""));
        String confirm = (String) Json.parseObject(prepared.body()).get("token");
        assertEquals(200, send("POST", "/v1/actions/reboot", "{\"token\":\"" + confirm + "\"}", token, null).statusCode());
        assertEquals(List.of("say rebooting"), commands);
        assertEquals(403, send("POST", "/v1/actions/reboot", "{\"token\":\"" + confirm + "\"}", token, null).statusCode());

        assertEquals(false, Json.parseObject(send("POST", "/v1/actions/warn/prepare", "{}", token, null).body()).get("required"));
        assertEquals(401, send("POST", "/v1/actions/reboot/prepare", "{}", null, null).statusCode());
        assertEquals(404, send("POST", "/v1/actions/secret/prepare", "{}", token, null).statusCode());
        assertEquals(405, send("GET", "/v1/actions/reboot/prepare", null, token, null).statusCode());
        assertEquals(400, send("POST", "/v1/actions/reboot", "{\"token\":\"x y\"}", token, null).statusCode());
    }

    @Test
    void badRequestsAreRefusedBeforeAnythingRuns() throws Exception {
        assertEquals(401, send("POST", "/v1/actions/warn", "{}", null, null).statusCode());
        assertEquals(404, send("POST", "/v1/actions/secret", "{\"args\":{\"player\":\"Steve\"}}", token, null).statusCode());
        assertEquals(404, send("POST", "/v1/actions/missing", "{}", token, null).statusCode());
        assertEquals(405, send("GET", "/v1/actions/warn", null, token, null).statusCode());
        assertEquals(400, send("POST", "/v1/actions/warn", "{\"args\":5}", token, null).statusCode());
        assertEquals(400, send("POST", "/v1/actions/warn", "{\"requestId\":\"x y\"}", token, null).statusCode());
        assertEquals(400, send("POST", "/v1/actions/warn", "not json", token, null).statusCode());
        assertEquals(422, send("POST", "/v1/actions/warn", "{\"args\":{\"minutes\":\"5\\nstop\"}}", token, null).statusCode());
        assertTrue(commands.isEmpty());
    }

    @Test
    void aTypedPlayerNameNeverRunsAnything() throws Exception {
        api.stop();
        ApiContext typed = TestContexts.withPlayerNames(ctx, name -> UUID.randomUUID().toString());
        api = new HttpApi(typed).actions(service);
        api.start("127.0.0.1", 0, null);
        base = "http://127.0.0.1:" + api.port();
        Map<String, String> asSteve = Map.of(HttpApi.PLAYER_HEADER, "Steve");
        assertEquals(401, send("POST", "/v1/actions/warn", "{}", null, asSteve).statusCode());
        assertEquals(401, send("GET", "/v1/actions", null, null, asSteve).statusCode());
        assertTrue(commands.isEmpty());
    }

    @Test
    void actionTilesGoOnlyToAnAppThatAsksForThemAndOnlyForActionsThePlayerMayRun() throws Exception {
        List<Map<String, Object>> plain = items(null);
        assertEquals(1, plain.size());
        assertEquals("online", plain.get(0).get("placeholder"));
        List<Map<String, Object>> withActions = items(Map.of(HttpApi.ACCEPT_HEADER, "tiles, Actions"));
        assertEquals(2, withActions.size());
        Map<String, Object> button = withActions.get(1);
        assertEquals("warn", button.get("action"));
        assertEquals("button", button.get("widget"));
        assertFalse(button.containsKey("placeholder"));
        assertNotNull(send("GET", "/v1/dashboards", null, token, Map.of(HttpApi.ACCEPT_HEADER, "actions")).headers().allValues("Vary"));
        assertEquals(2, items(Map.of(HttpApi.ACCEPT_HEADER, "actions", ProxyLink.HEADER, "proxy", ProxyLink.FEATURES_HEADER, "actions")).size());
        assertEquals(1, items(Map.of(HttpApi.ACCEPT_HEADER, "actions", ProxyLink.HEADER, "proxy", ProxyLink.FEATURES_HEADER, "push")).size());
    }

    @Test
    void theFirstDashboardRouteHidesThemToo() throws Exception {
        HttpResponse<String> r = send("GET", "/v1/dashboard", null, token, null);
        assertEquals(200, r.statusCode());
        assertFalse(r.body().contains("\"action\""));
        assertTrue(send("GET", "/v1/dashboard", null, token, Map.of(HttpApi.ACCEPT_HEADER, "actions")).body().contains("\"action\":\"warn\""));
    }
}
