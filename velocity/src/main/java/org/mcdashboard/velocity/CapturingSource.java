/*
 * Copyright (c) 2026 MVdW-Software
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package org.mcdashboard.velocity;

import com.velocitypowered.api.command.CommandSource;
import com.velocitypowered.api.permission.Tristate;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import net.kyori.adventure.translation.GlobalTranslator;
import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.Locale;

/** A command source with every permission that collects what a command says to it, as plain text. */
final class CapturingSource implements CommandSource {
    private final List<String> lines;

    /**
     * Creates the source.
     *
     * @param lines Receives one entry per message; must be safe for the threads commands run on.
     */
    CapturingSource(List<String> lines) {
        this.lines = lines;
    }

    @Override
    public void sendMessage(@NotNull Component message) {
        // Velocity's own messages are translatable components that its console renders through the global translator; plain text
        // alone would give their keys.
        lines.add(PlainTextComponentSerializer.plainText().serialize(GlobalTranslator.render(message, Locale.ENGLISH)));
    }

    @Override
    public Tristate getPermissionValue(String permission) {
        return Tristate.TRUE;
    }
}
