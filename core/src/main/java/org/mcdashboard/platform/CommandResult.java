/*
 * Copyright (c) 2026 MVdW-Software
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package org.mcdashboard.platform;

import java.util.List;

/**
 * What running one command on the server came to.
 *
 * @param ran      Whether the server accepted the command (it knew it and did not refuse it); a command that ran and failed
 *                 for its own reasons can still be {@code true}, which only the {@code output} can tell.
 * @param captured Whether {@code output} is the command's real feedback. When {@code false} the platform cannot read it
 *                 (plain Spigot, a player as the sender, Bedrock, proxies) and {@code output} is empty.
 * @param output   The feedback lines, plain text without colour codes; empty when nothing was said or it was not captured.
 * @param error    Why the command was not run (an offline player, an unsupported platform); null when it ran.
 */
public record CommandResult(boolean ran, boolean captured, List<String> output, String error) {
    /** Keeps the lists immutable. */
    public CommandResult {
        output = output == null ? List.of() : List.copyOf(output);
    }

    /**
     * The command ran and its feedback was not captured.
     *
     * @return A successful result without output.
     */
    public static CommandResult sent() {
        return new CommandResult(true, false, List.of(), null);
    }

    /**
     * The command ran and this is what it printed, cleaned: colour codes removed, blank lines dropped, at most
     * {@link #MAX_LINES} lines of {@link #MAX_LINE} characters.
     *
     * @param output The captured feedback lines.
     * @return A successful result with output.
     */
    public static CommandResult captured(List<String> output) {
        List<String> clean = new java.util.ArrayList<>();
        for (String line : output) {
            String text = line.replaceAll("§.|\u001B\\[[0-9;]*m", "").strip();
            if (text.isEmpty()) continue;
            if (clean.size() == MAX_LINES) break;
            clean.add(text.length() > MAX_LINE ? text.substring(0, MAX_LINE) : text);
        }
        return new CommandResult(true, true, clean, null);
    }

    /** The most lines of feedback kept. */
    public static final int MAX_LINES = 50;
    /** The longest line of feedback kept. */
    public static final int MAX_LINE = 500;

    /**
     * The command was not run.
     *
     * @param reason Why, in a sentence for the audit log and the app.
     * @return A failed result.
     */
    public static CommandResult failed(String reason) {
        return new CommandResult(false, false, List.of(), reason);
    }
}
