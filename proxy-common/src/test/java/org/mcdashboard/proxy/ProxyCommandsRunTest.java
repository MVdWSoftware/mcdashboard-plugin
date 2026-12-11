/*
 * Copyright (c) 2026 MVdW-Software
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package org.mcdashboard.proxy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mcdashboard.platform.CommandResult;
import org.mcdashboard.platform.Log;

/** {@code Platform.runCommand} on a proxy: the console or an online player, and only "sent" because proxies cannot read feedback. */
class ProxyCommandsRunTest {
    @TempDir
    Path dir;

    private ProxyPlatform platform(FakeAdapter adapter) {
        Log quiet = Log.of(java.util.logging.Logger.getAnonymousLogger());
        return new ProxyPlatform(adapter, quiet, "1", dir, new ProxyYaml(), b -> java.util.Map.of(), (h, p) -> true, Clock.systemUTC(), 0);
    }

    @Test
    void theConsoleRunsACommandTheProxyKnows() throws Exception {
        FakeAdapter adapter = new FakeAdapter();
        adapter.dispatchAnswer = true;
        CommandResult r = platform(adapter).runCommand("alert hello", null, true).get();
        assertTrue(r.ran());
        assertFalse(r.captured(), "a proxy cannot read the feedback");
        assertEquals(List.of("console|alert hello"), adapter.dispatched);
    }

    @Test
    void aCommandTheProxyDoesNotKnowIsRefused() throws Exception {
        FakeAdapter adapter = new FakeAdapter();
        adapter.dispatchAnswer = false;
        CommandResult r = platform(adapter).runCommand("nope", null, false).get();
        assertFalse(r.ran());
        assertEquals("the proxy does not know that command", r.error());
    }

    @Test
    void aPlayerActionNeedsThePlayerOnline() throws Exception {
        FakeAdapter adapter = new FakeAdapter();
        adapter.dispatchAnswer = true;
        ProxyPlatform platform = platform(adapter);
        assertTrue(platform.runCommand("server lobby", FakeAdapter.ALEX.toString(), false).get().ran());
        assertEquals(List.of(FakeAdapter.ALEX + "|server lobby"), adapter.dispatched);
        CommandResult gone = platform.runCommand("server lobby", "00000000-0000-0000-0000-0000000000ff", false).get();
        assertFalse(gone.ran());
        assertTrue(gone.error().contains("online"));
        assertEquals(1, adapter.dispatched.size());
    }

    @Test
    void theConsolesFeedbackIsReturnedWhenTheAdapterCanCollectIt() throws Exception {
        FakeAdapter adapter = new FakeAdapter();
        adapter.capturedAnswer = new ProxyAdapter.Captured(true, List.of("§aThere are 3 players online", "", "lobby: 3"));
        CommandResult r = platform(adapter).runCommand("glist", null, true).get();
        assertTrue(r.ran());
        assertTrue(r.captured());
        assertEquals(List.of("There are 3 players online", "lobby: 3"), r.output());
        assertEquals(List.of("capture|glist"), adapter.dispatched);
    }

    @Test
    void feedbackIsOnlyCollectedWhenWantedAndOnlyForTheConsole() throws Exception {
        FakeAdapter adapter = new FakeAdapter();
        adapter.capturedAnswer = new ProxyAdapter.Captured(true, List.of("x"));
        adapter.dispatchAnswer = true;
        assertFalse(platform(adapter).runCommand("glist", null, false).get().captured(), "not asked for");
        assertFalse(platform(adapter).runCommand("server lobby", FakeAdapter.ALEX.toString(), true).get().captured(), "it goes to the player");
        assertEquals(List.of("console|glist", FakeAdapter.ALEX + "|server lobby"), adapter.dispatched);
    }

    @Test
    void aCommandTheProxyDoesNotKnowIsRefusedAlsoWhenCollecting() throws Exception {
        FakeAdapter adapter = new FakeAdapter();
        adapter.capturedAnswer = new ProxyAdapter.Captured(false, List.of());
        CommandResult r = platform(adapter).runCommand("nope", null, true).get();
        assertFalse(r.ran());
        assertEquals("the proxy does not know that command", r.error());
    }

    @Test
    void anAdapterThatCannotCollectStillRunsTheCommandAndSaysItWasOnlySent() throws Exception {
        FakeAdapter adapter = new FakeAdapter();
        adapter.dispatchAnswer = true;
        CommandResult r = platform(adapter).runCommand("glist", null, true).get();
        assertTrue(r.ran());
        assertFalse(r.captured());
        assertEquals(List.of("console|glist"), adapter.dispatched);
    }

    @Test
    void anAdapterThatCannotDispatchRefusesEverything() throws Exception {
        CommandResult r = platform(new FakeAdapter()).runCommand("alert hi", null, false).get();
        assertFalse(r.ran());
    }
}
