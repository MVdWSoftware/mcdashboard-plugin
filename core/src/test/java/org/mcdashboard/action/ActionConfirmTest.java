/*
 * Copyright (c) 2026 MVdW-Software
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package org.mcdashboard.action;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mcdashboard.FakePlatform;
import org.mcdashboard.TestContexts;
import org.mcdashboard.platform.CommandResult;

/** An action that asks the player first needs the single-use token the server prepared for exactly that run. */
class ActionConfirmTest {
    private static final String STEVE = "steve-uuid";

    private final AtomicLong now = new AtomicLong(1_000_000);
    private final Clock clock = new Clock() {
        @Override
        public java.time.ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return Instant.ofEpochMilli(now.get());
        }
    };
    private final List<String> commands = new ArrayList<>();
    @TempDir
    Path dir;
    private ActionService service;

    private static Map<String, Object> map(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) m.put((String) kv[i], kv[i + 1]);
        return m;
    }

    @BeforeEach
    void start() {
        FakePlatform platform = new FakePlatform() {
            @Override
            public CompletableFuture<CommandResult> runCommand(String command, String playerUuid, boolean capture) {
                commands.add(command);
                return CompletableFuture.completedFuture(CommandResult.sent());
            }
        };
        Map<String, Object> section = new LinkedHashMap<>();
        section.put("warn", map("command", "say restart in {minutes}", "confirm", true, "cooldown", "1m",
                "args", map("minutes", map("type", "int", "min", 1, "max", 30, "default", 5))));
        section.put("wipe", map("command", "wipe", "confirm", "hold"));
        section.put("maintenance", map("on", "maintenance on", "off", "maintenance off", "confirm", true));
        section.put("save", map("command", "save-all"));
        service = new ActionService(ActionDefinition.parseAll(section, m -> { }), TestContexts.allowAll(), platform,
                new AuditLog(dir.resolve("audit.log"), clock, m -> { }), clock, 1000, 200);
    }

    private ActionService.Request req(String device, String action, Map<String, Object> args, String state, String token) {
        return new ActionService.Request(device, STEVE, action, args, state, null, token);
    }

    private String prepared(String device, String action, Map<String, Object> args, String state) {
        ActionService.Outcome out = service.prepare(req(device, action, args, state, null));
        assertEquals(200, out.status(), String.valueOf(out.body()));
        assertEquals(true, out.body().get("required"));
        assertEquals(ActionService.CONFIRM_MS, out.body().get("expiresInMs"));
        return (String) out.body().get("token");
    }

    @Test
    void aRunWithoutAConfirmationIsRefusedAndRunsNothing() {
        ActionService.Outcome out = service.run(req("d", "warn", Map.of(), null, null));
        assertEquals(428, out.status());
        assertEquals("confirm-required", out.body().get("code"));
        assertTrue(commands.isEmpty());
        assertEquals(428, service.run(req("d", "wipe", null, null, null)).status());
    }

    @Test
    void aPreparedRunGoesThroughOnceAndTheTokenIsUsedUp() {
        String token = prepared("d", "warn", Map.of("minutes", 10), null);
        assertEquals(200, service.run(req("d", "warn", Map.of("minutes", 10), null, token)).status());
        assertEquals(List.of("say restart in 10"), commands);
        now.addAndGet(61_000); // the cooldown is over, so only the token can refuse
        ActionService.Outcome again = service.run(req("d", "warn", Map.of("minutes", 10), null, token));
        assertEquals(403, again.status());
        assertEquals("confirm-invalid", again.body().get("code"));
        assertEquals(1, commands.size());
    }

    @Test
    void theTokenIsBoundToTheValuesTheDeviceAndTheAction() {
        String token = prepared("d", "warn", Map.of("minutes", 10), null);
        assertEquals(403, service.run(req("d", "warn", Map.of("minutes", 30), null, token)).status(), "other values");
        assertEquals(403, service.run(req("d", "warn", Map.of("minutes", 10), null, token)).status(), "a mismatch uses the token up too");

        String forWarn = prepared("d", "warn", Map.of("minutes", 10), null);
        assertEquals(403, service.run(req("other-device", "warn", Map.of("minutes", 10), null, forWarn)).status(), "another device");
        String forAnother = prepared("d", "warn", Map.of("minutes", 10), null);
        assertEquals(403, service.run(req("d", "wipe", null, null, forAnother)).status(), "another action");
        assertEquals(403, service.run(req("d", "warn", Map.of("minutes", 10), null, "not-a-token-at-all-1234")).status());
        assertTrue(commands.isEmpty());
        // the default value counts as the value: preparing without it and running with it explicitly is the same run
        String implicit = prepared("d", "warn", null, null);
        assertEquals(200, service.run(req("d", "warn", Map.of("minutes", 5), null, implicit)).status());
    }

    @Test
    void aSwitchConfirmationIsBoundToTheDirection() {
        String on = prepared("d", "maintenance", null, "on");
        assertEquals(403, service.run(req("d", "maintenance", null, "off", on)).status());
        String off = prepared("d", "maintenance", null, "off");
        assertEquals(200, service.run(req("d", "maintenance", null, "off", off)).status());
        assertEquals(List.of("maintenance off"), commands);
    }

    @Test
    void aConfirmationExpires() {
        String token = prepared("d", "wipe", null, null);
        now.addAndGet(ActionService.CONFIRM_MS + 1);
        assertEquals(403, service.run(req("d", "wipe", null, null, token)).status());
        assertTrue(commands.isEmpty());
    }

    @Test
    void anActionThatDoesNotAskNeedsNoToken() {
        ActionService.Outcome out = service.prepare(req("d", "save", null, null, null));
        assertEquals(200, out.status());
        assertEquals(false, out.body().get("required"));
        assertFalse(out.body().containsKey("token"));
        assertEquals(200, service.run(req("d", "save", null, null, null)).status());
        assertEquals(200, service.run(req("d", "save", null, null, "left-over-token-12345")).status(), "a token it does not need is ignored");
    }

    @Test
    void preparingRefusesWhatARunWouldRefuse() {
        assertEquals(404, service.prepare(req("d", "missing", null, null, null)).status());
        assertEquals(422, service.prepare(req("d", "warn", Map.of("minutes", 99), null, null)).status());
        assertEquals(422, service.prepare(req("d", "maintenance", null, null, null)).status());
        String token = prepared("d", "warn", null, null);
        assertEquals(200, service.run(req("d", "warn", null, null, token)).status());
        ActionService.Outcome cooling = service.prepare(req("d", "warn", null, null, null));
        assertEquals(429, cooling.status());
        assertEquals(60_000L, cooling.body().get("cooldownMs"));
    }

    @Test
    void aDeviceCannotHoardConfirmations() {
        Map<String, String> tokens = new LinkedHashMap<>();
        for (int i = 0; i < ActionService.MAX_CONFIRMATIONS; i++) tokens.put("t" + i, prepared("d", "wipe", null, null));
        assertEquals(429, service.prepare(req("d", "wipe", null, null, null)).status());
        assertEquals(200, service.prepare(req("e", "wipe", null, null, null)).status(), "another device is not affected");
        now.addAndGet(ActionService.CONFIRM_MS + 1);
        String fresh = prepared("d", "wipe", null, null); // the old ones expired and were swept
        assertNotEquals(tokens.get("t0"), fresh);
    }
}
