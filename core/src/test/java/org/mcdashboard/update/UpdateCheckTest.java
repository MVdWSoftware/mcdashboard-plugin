/*
 * Copyright (c) 2026 MVdW-Software
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package org.mcdashboard.update;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mcdashboard.platform.Log;

/** The GitHub update check: what it compares, what it says, and that it stays quiet when it should. */
class UpdateCheckTest {
    /** Collects log lines. */
    private static final class CapturingLog implements Log {
        final List<String> infos = new ArrayList<>();
        final List<String> warnings = new ArrayList<>();

        @Override
        public void info(String message) {
            infos.add(message);
        }

        @Override
        public void warning(String message) {
            warnings.add(message);
        }

        @Override
        public void severe(String message) {
            warnings.add(message);
        }
    }

    private HttpServer server;

    @AfterEach
    void stop() {
        if (server != null) server.stop(0);
    }

    /** Starts a local GitHub stand-in that answers with the given body and status. */
    private URI releases(AtomicReference<String> reply, AtomicReference<Integer> status) throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/releases/latest", exchange -> {
            byte[] bytes = reply.get().getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(status.get(), bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();
        return URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/releases/latest");
    }

    @Test
    void comparesThreeNumberVersions() {
        assertEquals(1, UpdateCheck.parse("1.0.1")[2]);
        assertEquals(2, UpdateCheck.parse("v2.3.4")[0]);
        assertNotNull(UpdateCheck.parse("1.2.3-rc1"));
        assertNull(UpdateCheck.parse("dev"));
        assertNull(UpdateCheck.parse("1.2"));
        assertNull(UpdateCheck.parse("1.2.3.4"));
        assertNull(UpdateCheck.parse(null));

        assertTrue(UpdateCheck.newer(new int[] {1, 0, 1}, new int[] {1, 0, 0}));
        assertTrue(UpdateCheck.newer(new int[] {1, 1, 0}, new int[] {1, 0, 9}));
        assertTrue(UpdateCheck.newer(new int[] {2, 0, 0}, new int[] {1, 99, 99}));
        assertFalse(UpdateCheck.newer(new int[] {1, 0, 0}, new int[] {1, 0, 0}));
        assertFalse(UpdateCheck.newer(new int[] {0, 9, 9}, new int[] {1, 0, 0}));
    }

    @Test
    void namesANewerReleaseInTheLog() throws IOException {
        AtomicReference<String> reply = new AtomicReference<>("{\"tag_name\":\"v1.1.0\",\"draft\":false,\"prerelease\":false,"
                + "\"html_url\":\"https://github.com/MVdWSoftware/mcdashboard-plugin/releases/tag/v1.1.0\"}");
        AtomicReference<Integer> status = new AtomicReference<>(200);
        CapturingLog log = new CapturingLog();
        UpdateCheck check = new UpdateCheck("1.0.0", releases(reply, status), log);

        check.check();
        assertEquals(1, log.warnings.size(), log.warnings.toString());
        assertTrue(log.warnings.get(0).contains("1.1.0"), log.warnings.get(0));
        assertTrue(log.warnings.get(0).contains("1.0.0"), log.warnings.get(0));
        assertTrue(log.warnings.get(0).contains("https://github.com/MVdWSoftware/mcdashboard-plugin/releases/tag/v1.1.0"),
                log.warnings.get(0));
        assertNotNull(check.available());
        assertEquals("1.1.0", check.available().version());
        assertTrue(log.infos.isEmpty());

        check.close();
    }

    @Test
    void staysQuietWhenThisIsTheNewestVersion() throws IOException {
        AtomicReference<String> reply = new AtomicReference<>("{\"tag_name\":\"v1.0.0\",\"html_url\":\"https://github.com/x\"}");
        AtomicReference<Integer> status = new AtomicReference<>(200);
        CapturingLog log = new CapturingLog();
        UpdateCheck check = new UpdateCheck("1.0.0", releases(reply, status), log);

        check.check();
        assertTrue(log.warnings.isEmpty(), log.warnings.toString());
        assertTrue(log.infos.isEmpty(), log.infos.toString());
        assertNull(check.available());
    }

    @Test
    void ignoresDraftsPrereleasesAndUnknownVersions() throws IOException {
        AtomicReference<String> reply = new AtomicReference<>("{\"tag_name\":\"v9.9.9\",\"draft\":true}");
        AtomicReference<Integer> status = new AtomicReference<>(200);
        CapturingLog log = new CapturingLog();
        UpdateCheck check = new UpdateCheck("1.0.0", releases(reply, status), log);
        check.check();
        assertNull(check.available());

        reply.set("{\"tag_name\":\"v9.9.9\",\"prerelease\":true}");
        check.check();
        assertNull(check.available());

        reply.set("{\"tag_name\":\"nightly\"}");
        check.check();
        assertNull(check.available());
        assertTrue(log.warnings.isEmpty(), log.warnings.toString());
        assertEquals(1, log.infos.size(), "an unreadable tag is reported once: " + log.infos);
    }

    @Test
    void reportsProblemsOnceAndRecovers() throws IOException {
        AtomicReference<String> reply = new AtomicReference<>("{}");
        AtomicReference<Integer> status = new AtomicReference<>(500);
        CapturingLog log = new CapturingLog();
        UpdateCheck check = new UpdateCheck("1.0.0", releases(reply, status), log);

        check.check();
        check.check();
        assertEquals(1, log.infos.size(), "the same problem is reported once: " + log.infos);
        assertTrue(log.infos.get(0).contains("HTTP 500"));

        reply.set("{\"tag_name\":\"v1.0.0\"}");
        status.set(200);
        check.check();
        assertTrue(log.infos.stream().anyMatch(line -> line.contains("reached GitHub again")), log.infos.toString());
        assertEquals(2, log.infos.size(), log.infos.toString());
    }

    @Test
    void aRepositoryWithoutAReleaseIsNotAProblem() throws IOException {
        AtomicReference<String> reply = new AtomicReference<>("{\"message\":\"Not Found\"}");
        AtomicReference<Integer> status = new AtomicReference<>(404);
        CapturingLog log = new CapturingLog();
        UpdateCheck check = new UpdateCheck("1.0.0", releases(reply, status), log);

        check.check();
        assertTrue(log.infos.isEmpty(), log.infos.toString());
        assertTrue(log.warnings.isEmpty(), log.warnings.toString());
        assertNull(check.available());
    }

    @Test
    void unreadableBodiesAreReportedOnceAndTheReleaseLinkFallsBackToGitHub() throws IOException {
        AtomicReference<String> reply = new AtomicReference<>("not json");
        AtomicReference<Integer> status = new AtomicReference<>(200);
        CapturingLog log = new CapturingLog();
        UpdateCheck check = new UpdateCheck("1.0.0", releases(reply, status), log);

        check.check();
        assertEquals(1, log.infos.size(), log.infos.toString());
        assertTrue(log.infos.get(0).contains("unexpected body"), log.infos.get(0));

        reply.set("[1,2,3]"); // valid JSON, but not a release object: the same problem is not repeated
        check.check();
        assertEquals(1, log.infos.size(), log.infos.toString());

        reply.set("{}"); // a release without a tag
        check.check();
        assertEquals(2, log.infos.size(), log.infos.toString());
        assertTrue(log.infos.get(1).contains("cannot read"), log.infos.get(1));

        reply.set("{\"tag_name\":\"v1.2.0\"}"); // no html_url: the releases page is offered instead
        check.check();
        assertNotNull(check.available());
        assertEquals("1.2.0", check.available().version());
        assertTrue(check.available().url().startsWith("https://github.com/MVdWSoftware/mcdashboard-plugin"),
                check.available().url());
        assertTrue(log.infos.stream().anyMatch(line -> line.contains("reached GitHub again")), log.infos.toString());
    }

    @Test
    void anUnreachableGitHubIsReportedAndDoesNotThrow() {
        CapturingLog log = new CapturingLog();
        UpdateCheck check = new UpdateCheck("1.0.0", URI.create("http://127.0.0.1:1/releases/latest"), log);
        check.check();
        assertEquals(1, log.infos.size(), log.infos.toString());
        assertTrue(log.infos.get(0).contains("could not reach GitHub"), log.infos.get(0));
        assertNull(check.available());
    }

    @Test
    void doesNothingForAnUnversionedDevelopmentBuild() throws IOException {
        AtomicReference<String> reply = new AtomicReference<>("{\"tag_name\":\"v9.9.9\"}");
        AtomicReference<Integer> status = new AtomicReference<>(200);
        CapturingLog log = new CapturingLog();
        UpdateCheck check = new UpdateCheck("dev", releases(reply, status), log);

        check.start();
        check.check();
        assertNull(check.available());
        assertTrue(log.warnings.isEmpty() && log.infos.isEmpty());
        check.close();
    }
}
