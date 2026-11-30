/*
 * Copyright (c) 2026 MVdW-Software
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package org.mcdashboard.update;

import org.mcdashboard.json.Json;
import org.mcdashboard.platform.Log;
import org.mcdashboard.util.Threads;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Tells the administrator when a newer MCDashboard release exists on GitHub.
 *
 * <p>The check is on by default and can be switched off with {@code update-check.enabled: false}, in which case no
 * request is made at all. It sends nothing but a plain HTTPS request to GitHub's public API, which sees this server's
 * address and the plugin version; no server name, address, licence id or player data is sent. The answer is only
 * logged and shown to admins in {@code /mcdashboard about}: this is not an auto-update and it never changes how the
 * plugin runs.</p>
 *
 * <p>The first check runs two minutes after startup and then once a day, so a server that restarts rarely still learns
 * about a release. An unversioned development build (for example {@code dev}) cannot be compared with a release and does
 * not ask at all.</p>
 */
public final class UpdateCheck implements AutoCloseable {
    /** The GitHub API that names the newest published release of this plugin. */
    public static final URI GITHUB_RELEASES =
            URI.create("https://api.github.com/repos/MVdWSoftware/mcdashboard-plugin/releases/latest");

    private static final Duration TIMEOUT = Duration.ofSeconds(10);
    private static final long FIRST_CHECK_SECONDS = 120;
    private static final long CHECK_INTERVAL_SECONDS = TimeUnit.HOURS.toSeconds(24);
    /** {@code x.y.z}, optionally prefixed with {@code v} and followed by a suffix such as {@code -rc1}; the prefix and suffix do not take part in the comparison. */
    private static final Pattern VERSION = Pattern.compile("^[vV]?(\\d{1,9})\\.(\\d{1,9})\\.(\\d{1,9})(?:[-+].*)?$");
    private static final String FALLBACK_URL = "https://github.com/MVdWSoftware/mcdashboard-plugin/releases";

    /**
     * A release newer than the one this server runs.
     *
     * @param version The release version without its {@code v} prefix, for example {@code 1.1.0}.
     * @param url The page that offers it.
     */
    public record Release(String version, String url) {
    }

    private final String currentVersion;
    private final int[] current;
    private final URI endpoint;
    private final Log log;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(TIMEOUT)
            .followRedirects(HttpClient.Redirect.NEVER).build();
    private volatile Release available;
    /** The last problem reported, so a repeated failure does not fill the log. */
    private volatile String lastProblem;
    private ScheduledExecutorService executor;

    /**
     * Creates a check for the given version.
     *
     * @param currentVersion The version this server runs, as the platform reports it.
     * @param endpoint The GitHub release API to ask.
     * @param log Where the result and problems go.
     */
    public UpdateCheck(String currentVersion, URI endpoint, Log log) {
        this.currentVersion = currentVersion == null ? "" : currentVersion.trim();
        this.current = parse(this.currentVersion);
        this.endpoint = endpoint;
        this.log = log;
    }

    /** Starts the schedule; does nothing for a version this plugin cannot read (for example {@code dev}). */
    public void start() {
        if (current == null) return;
        executor = Executors.newSingleThreadScheduledExecutor(Threads.daemon("MCDashboard-update"));
        // Wait a little so startup and the first joins are not competing with a request to GitHub, then keep checking.
        executor.scheduleWithFixedDelay(this::check, FIRST_CHECK_SECONDS, CHECK_INTERVAL_SECONDS, TimeUnit.SECONDS);
    }

    /** Asks GitHub now and records the answer; never throws. Also used by the test. */
    void check() {
        if (current == null) return;
        try {
            HttpRequest request = HttpRequest.newBuilder(endpoint)
                    .timeout(TIMEOUT)
                    .header("Accept", "application/vnd.github+json")
                    .header("X-GitHub-Api-Version", "2022-11-28")
                    .header("User-Agent", "MCDashboard/" + currentVersion)
                    .GET()
                    .build();
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() == 404) return; // no release has been published yet
            if (response.statusCode() != 200) {
                problem("GitHub answered HTTP " + response.statusCode());
                return;
            }
            Object parsed;
            try {
                parsed = Json.parse(response.body());
            } catch (IllegalArgumentException e) {
                problem("GitHub answered an unexpected body");
                return;
            }
            if (!(parsed instanceof Map<?, ?> release)) {
                problem("GitHub answered an unexpected body");
                return;
            }
            if (Boolean.TRUE.equals(release.get("draft")) || Boolean.TRUE.equals(release.get("prerelease"))) return;
            String tag = release.get("tag_name") instanceof String s ? s : null;
            int[] latest = parse(tag);
            if (latest == null) {
                problem("GitHub named a release this plugin cannot read" + (tag == null ? "" : " (" + tag + ")"));
                return;
            }
            recovered();
            if (!newer(latest, current)) {
                available = null;
                return;
            }
            String url = release.get("html_url") instanceof String s && s.startsWith("https://") ? s : FALLBACK_URL;
            Release found = new Release(tag.replaceFirst("^[vV]", ""), url);
            available = found;
            log.warning("A newer MCDashboard release is available: " + found.version() + " (this server runs "
                    + currentVersion + "). Download: " + found.url());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            problem("could not reach GitHub: " + e.getMessage());
        }
    }

    /**
     * The newest release when it is newer than this server's version, or null. Reads memory only.
     *
     * @return The newer release, or null when there is none or the check has not run yet.
     */
    public Release available() {
        return available;
    }

    /** Logs a problem once, until it changes or a check succeeds again. */
    private void problem(String message) {
        if (message.equals(lastProblem)) return;
        lastProblem = message;
        log.info("Update check: " + message + ".");
    }

    /** Clears a previous problem, quietly unless there was one. */
    private void recovered() {
        if (lastProblem == null) return;
        lastProblem = null;
        log.info("The update check reached GitHub again.");
    }

    /** Stops the schedule. */
    @Override
    public void close() {
        if (executor != null) executor.shutdownNow();
    }

    /** The numeric {@code x.y.z} part of a version, or null when it is not a version this plugin can compare. */
    static int[] parse(String version) {
        if (version == null) return null;
        Matcher matcher = VERSION.matcher(version.trim());
        if (!matcher.matches()) return null;
        return new int[] {Integer.parseInt(matcher.group(1)), Integer.parseInt(matcher.group(2)),
                Integer.parseInt(matcher.group(3))};
    }

    /** Whether {@code candidate} is a later version than {@code current}; both must come from {@link #parse}. */
    static boolean newer(int[] candidate, int[] current) {
        for (int i = 0; i < 3; i++) {
            if (candidate[i] != current[i]) return candidate[i] > current[i];
        }
        return false;
    }
}
