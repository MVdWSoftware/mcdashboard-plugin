/*
 * Copyright (c) 2026 MVdW-Software
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package org.mcdashboard.action;

import org.mcdashboard.json.Json;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;

/**
 * The record of every action a device ran, one JSON object per line in {@code audit.log}: who, what, with which
 * arguments and how it ended. It is never sent to clients. The file is rolled to {@code audit.log.1} above
 * {@link #MAX_BYTES}, so it cannot fill the disk.
 */
public final class AuditLog {
    /** The size at which the log is rolled over. */
    public static final long MAX_BYTES = 5L * 1024 * 1024;

    private final Path file;
    private final Clock clock;
    private final Consumer<String> warn;
    private boolean warned;

    /**
     * An audit log in {@code file}.
     *
     * @param file  The log file; its folder must exist.
     * @param clock The clock for the timestamps.
     * @param warn  Receives a sentence when the log cannot be written (once, so a full disk does not flood the console).
     */
    public AuditLog(Path file, Clock clock, Consumer<String> warn) {
        this.file = file;
        this.clock = clock;
        this.warn = warn;
    }

    /**
     * Appends one entry.
     *
     * @param entry The fields to record; the time is added.
     */
    public synchronized void record(Map<String, Object> entry) {
        Map<String, Object> line = new LinkedHashMap<>();
        line.put("time", Instant.now(clock).toString());
        line.putAll(entry);
        try {
            if (Files.exists(file) && Files.size(file) > MAX_BYTES) {
                Files.move(file, file.resolveSibling(file.getFileName() + ".1"), StandardCopyOption.REPLACE_EXISTING);
            }
            Files.writeString(file, Json.write(line) + "\n", StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException | RuntimeException e) {
            if (!warned) {
                warned = true;
                warn.accept("Could not write " + file.getFileName() + ": " + e.getMessage());
            }
        }
    }
}
