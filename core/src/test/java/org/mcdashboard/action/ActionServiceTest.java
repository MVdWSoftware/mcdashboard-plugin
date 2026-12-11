/*
 * Copyright (c) 2026 MVdW-Software
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package org.mcdashboard.action;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mcdashboard.FakePlatform;
import org.mcdashboard.auth.PermissionCache;
import org.mcdashboard.platform.CommandResult;

class ActionServiceTest {
    private static final String STEVE = UUID.randomUUID().toString();
    private static final String ALEX = UUID.randomUUID().toString();

    /** A clock the test moves by hand. */
    private static final class TestClock extends Clock {
        final AtomicLong now = new AtomicLong(1_000_000);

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
    }

    /** A platform that records the commands and answers as the test says. */
    private static final class Recording extends FakePlatform {
        final List<String> commands = new ArrayList<>();
        final List<String> players = new ArrayList<>();
        CompletableFuture<CommandResult> answer = CompletableFuture.completedFuture(CommandResult.sent());

        @Override
        public CompletableFuture<CommandResult> runCommand(String command, String playerUuid, boolean capture) {
            commands.add(command + (capture ? " [capture]" : ""));
            players.add(playerUuid);
            return answer;
        }
    }

    @TempDir
    Path dir;
    private final TestClock clock = new TestClock();
    private final Recording platform = new Recording();
    private final PermissionCache permissions = new PermissionCache();
    private ActionService service;

    private static Map<String, Object> map(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) m.put((String) kv[i], kv[i + 1]);
        return m;
    }

    @BeforeEach
    void start() {
        Map<String, Object> section = new LinkedHashMap<>();
        section.put("warn", map("command", "say restart in {minutes}", "danger", true, "cooldown", "1m", "output", "capture",
                "args", map("minutes", map("type", "int", "min", 1, "max", 30, "default", 5))));
        section.put("home", map("command", "spawn", "as", "player"));
        section.put("maintenance", map("on", "maintenance on", "off", "maintenance off", "permission", "ops.only"));
        service = new ActionService(ActionDefinition.parseAll(section, m -> { }), permissions, platform,
                new AuditLog(dir.resolve("audit.log"), clock, m -> { }), clock, 100, 200);
        permissions.update(UUID.fromString(STEVE), Set.of("mcdashboard.action.warn", "mcdashboard.action.home", "ops.only"));
        permissions.update(UUID.fromString(ALEX), Set.of("mcdashboard.action.home"));
    }

    private ActionService.Outcome run(String player, String action, Map<String, Object> args, String state, String requestId) {
        return service.run(new ActionService.Request("device-" + player.substring(0, 4), player, action, args, state, requestId));
    }

    @Test
    void whatAPlayerMaySeeFollowsTheirPermissions() {
        assertEquals(List.of("warn", "home", "maintenance"), service.visible(STEVE).stream().map(ActionDefinition::id).toList());
        assertEquals(List.of("home"), service.visible(ALEX).stream().map(ActionDefinition::id).toList());
        assertTrue(service.visible(null).isEmpty());
        assertTrue(service.available());
        assertEquals(List.of("mcdashboard.action.warn", "mcdashboard.action.home", "ops.only"), service.permissionNodes());
        assertTrue(service.find("warn", ALEX).isEmpty());
        assertTrue(service.find("warn", null).isEmpty());
        assertTrue(service.find("nope", STEVE).isEmpty());
    }

    @Test
    void anActionRunsWithItsValidatedArgumentsAndIsAudited() throws Exception {
        ActionService.Outcome out = run(STEVE, "warn", Map.of("minutes", 10), null, null);
        assertEquals(200, out.status());
        assertEquals(List.of("say restart in 10 [capture]"), platform.commands);
        assertEquals(true, out.body().get("ok"));
        assertEquals(false, out.body().get("captured"));
        assertEquals(60_000L, out.body().get("cooldownMs"));
        String audit = Files.readString(dir.resolve("audit.log"));
        assertTrue(audit.contains("\"action\":\"warn\""));
        assertTrue(audit.contains("\"danger\":true"));
        assertTrue(audit.contains("\"minutes\":\"10\""));
        assertTrue(audit.contains(STEVE));
    }

    @Test
    void theDefaultIsUsedAndABadValueRunsNothing() {
        assertEquals(200, run(STEVE, "warn", null, null, null).status());
        assertEquals("say restart in 5 [capture]", platform.commands.get(0));
        clock.now.addAndGet(61_000);
        ActionService.Outcome bad = run(STEVE, "warn", Map.of("minutes", "5; stop"), null, null);
        assertEquals(422, bad.status());
        assertEquals(1, platform.commands.size());
    }

    @Test
    void anActionThePlayerMayNotRunDoesNotExistForThem() {
        assertEquals(404, run(ALEX, "warn", null, null, null).status());
        assertEquals(404, run(STEVE, "missing", null, null, null).status());
        assertTrue(platform.commands.isEmpty());
    }

    @Test
    void theCooldownIsServerWideAndEndsOnTime() {
        assertEquals(200, run(STEVE, "warn", null, null, null).status());
        ActionService.Outcome second = run(STEVE, "warn", null, null, null);
        assertEquals(429, second.status());
        assertEquals(60_000L, second.body().get("cooldownMs"));
        assertEquals(60_000L, service.cooldownLeft("warn"));
        clock.now.addAndGet(60_001);
        assertEquals(0, service.cooldownLeft("warn"));
        assertEquals(0, service.cooldownLeft("home"));
        assertEquals(200, run(STEVE, "warn", null, null, null).status());
    }

    @Test
    void aRetriedRequestRunsOnlyOnce() {
        assertEquals(200, run(STEVE, "home", null, null, "retry-0001").status());
        assertEquals(200, run(STEVE, "home", null, null, "retry-0001").status());
        assertEquals(1, platform.commands.size());
        clock.now.addAndGet(ActionService.REPLAY_MS + 1);
        assertEquals(200, run(STEVE, "home", null, null, "retry-0001").status());
        assertEquals(2, platform.commands.size());
    }

    @Test
    void aPlayerActionRunsAsThePairedPlayer() {
        run(STEVE, "home", null, null, null);
        run(STEVE, "warn", null, null, null);
        assertEquals(STEVE, platform.players.get(0));
        assertEquals(null, platform.players.get(1));
    }

    @Test
    void aSwitchNeedsOnOrOff() {
        assertEquals(422, run(STEVE, "maintenance", null, null, null).status());
        assertEquals(422, run(STEVE, "maintenance", null, "toggle", null).status());
        ActionService.Outcome on = run(STEVE, "maintenance", null, "on", null);
        assertEquals("on", on.body().get("state"));
        run(STEVE, "maintenance", null, "off", null);
        assertEquals(List.of("maintenance on", "maintenance off"), platform.commands);
    }

    @Test
    void aCommandTheServerRefusesIsAConflictAndStartsNoCooldown() {
        platform.answer = CompletableFuture.completedFuture(CommandResult.failed("you must be online"));
        ActionService.Outcome out = run(STEVE, "warn", null, null, null);
        assertEquals(409, out.status());
        assertEquals("you must be online", out.body().get("error"));
        assertEquals(0, service.cooldownLeft("warn"));
        platform.answer = CompletableFuture.completedFuture(CommandResult.captured(List.of("§aDone", "")));
        ActionService.Outcome ok = run(STEVE, "warn", null, null, null);
        assertEquals(true, ok.body().get("captured"));
        assertEquals(List.of("Done"), ok.body().get("output"));
    }

    @Test
    void aServerThatDoesNotAnswerIsATimeoutAndIsNotRemembered() {
        platform.answer = new CompletableFuture<>();
        assertEquals(504, run(STEVE, "home", null, null, "never-0001").status());
        platform.answer = CompletableFuture.completedFuture(CommandResult.sent());
        assertEquals(200, run(STEVE, "home", null, null, "never-0001").status());
    }

    @Test
    void aCrashingCommandIsAnErrorAndStartsNoCooldown() {
        platform.answer = CompletableFuture.failedFuture(new IllegalStateException("boom"));
        assertEquals(500, run(STEVE, "warn", null, null, null).status());
        assertEquals(0, service.cooldownLeft("warn"));
    }

    @Test
    void aDeviceCannotFloodTheServer() {
        ActionService limited = new ActionService(ActionDefinition.parseAll(Map.of("home", map("command", "spawn")), m -> { }),
                TestAll.ALL, platform, new AuditLog(dir.resolve("a2.log"), clock, m -> { }), clock, 3, 200);
        for (int i = 0; i < 3; i++) {
            assertEquals(200, limited.run(new ActionService.Request("d", STEVE, "home", null, null, null)).status());
        }
        assertEquals(429, limited.run(new ActionService.Request("d", STEVE, "home", null, null, null)).status());
        assertEquals(200, limited.run(new ActionService.Request("other", STEVE, "home", null, null, null)).status());
    }

    @Test
    void anUnwritableAuditLogWarnsOnceAndDoesNotStopTheAction() {
        List<String> warnings = new ArrayList<>();
        ActionService s = new ActionService(ActionDefinition.parseAll(Map.of("home", map("command", "spawn")), m -> { }),
                TestAll.ALL, platform, new AuditLog(dir.resolve("missing/dir/audit.log"), clock, warnings::add), clock, 100, 200);
        assertEquals(200, s.run(new ActionService.Request("d", STEVE, "home", null, null, null)).status());
        assertEquals(200, s.run(new ActionService.Request("d", STEVE, "home", null, null, null)).status());
        assertEquals(1, warnings.size());
        assertFalse(warnings.get(0).isEmpty());
    }

    @Test
    void theAuditLogRollsOver() throws Exception {
        Path log = dir.resolve("big.log");
        Files.write(log, new byte[(int) AuditLog.MAX_BYTES + 1]);
        new AuditLog(log, clock, m -> { }).record(Map.of("action", "x"));
        assertTrue(Files.exists(dir.resolve("big.log.1")));
        assertTrue(Files.size(log) < 200);
    }

    /** Everybody may do everything. */
    private static final class TestAll {
        static final PermissionCache ALL = org.mcdashboard.TestContexts.allowAll();
    }
}
