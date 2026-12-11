/*
 * Copyright (c) 2026 MVdW-Software
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package org.mcdashboard.nukkit;

import org.powernukkitx.command.ConsoleCommandSender;

import java.util.List;

/**
 * The console, but what a command says to it is collected instead of printed. Text containers and command output both
 * end in {@link #sendMessage(String)} in {@link ConsoleCommandSender}, so overriding that one method reads them all.
 */
final class CapturingConsole extends ConsoleCommandSender {
    private final List<String> lines;

    /**
     * Creates the sender.
     *
     * @param lines Receives one entry per message.
     */
    CapturingConsole(List<String> lines) {
        this.lines = lines;
    }

    @Override
    public void sendMessage(String message) {
        lines.add(message.replaceAll("§.", ""));
    }
}
