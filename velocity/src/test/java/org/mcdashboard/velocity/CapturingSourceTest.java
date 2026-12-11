/*
 * Copyright (c) 2026 MVdW-Software
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package org.mcdashboard.velocity;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.velocitypowered.api.permission.Tristate;
import java.text.MessageFormat;
import java.util.ArrayList;
import java.util.Locale;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.translation.GlobalTranslator;
import net.kyori.adventure.translation.TranslationStore;
import java.util.List;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.junit.jupiter.api.Test;

class CapturingSourceTest {
    @Test
    void whatACommandSaysIsCollectedAsPlainText() {
        List<String> lines = new ArrayList<>();
        CapturingSource source = new CapturingSource(lines);
        source.sendMessage(Component.text("1 player is ", NamedTextColor.GREEN).append(Component.text("connected")));
        source.sendMessage(Component.text("lobby (1): Steve"));
        assertEquals(List.of("1 player is connected", "lobby (1): Steve"), lines);
    }

    @Test
    void aTranslatableMessageIsRenderedLikeTheConsoleDoes() {
        TranslationStore.StringBased<MessageFormat> store = TranslationStore.messageFormat(Key.key("mcdashboard", "test"));
        store.register("mcdashboard.test.players", Locale.ENGLISH, new MessageFormat("{0} players online"));
        GlobalTranslator.translator().addSource(store);
        List<String> lines = new ArrayList<>();
        new CapturingSource(lines).sendMessage(Component.translatable("mcdashboard.test.players", Component.text("3")));
        assertEquals(List.of("3 players online"), lines);
    }

    @Test
    void itMayDoEverything() {
        CapturingSource source = new CapturingSource(new ArrayList<>());
        assertEquals(Tristate.TRUE, source.getPermissionValue("velocity.command.anything"));
        assertTrue(source.hasPermission("another.node"));
    }
}
