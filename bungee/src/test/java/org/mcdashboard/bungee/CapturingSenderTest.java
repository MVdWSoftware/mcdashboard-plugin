/*
 * Copyright (c) 2026 MVdW-Software
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package org.mcdashboard.bungee;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import net.md_5.bungee.api.CommandSender;
import net.md_5.bungee.api.chat.TextComponent;
import org.junit.jupiter.api.Test;

class CapturingSenderTest {
    @Test
    @SuppressWarnings("deprecation")
    void everyWayACommandCanSpeakEndsUpAsPlainText() {
        List<String> lines = new ArrayList<>();
        CommandSender sender = CapturingSender.create(lines);
        sender.sendMessage("§aone");
        sender.sendMessages("two", "§7three");
        sender.sendMessage(new TextComponent("four"));
        sender.sendMessage(new TextComponent("five"), new TextComponent(" six"));
        sender.sendMessage((net.md_5.bungee.api.chat.BaseComponent[]) null);
        assertEquals(List.of("one", "two", "three", "four", "five six"), lines);
    }

    @Test
    void itMayDoEverythingAndHasNoGroups() {
        CommandSender sender = CapturingSender.create(new ArrayList<>());
        assertEquals("MCDashboard", sender.getName());
        assertTrue(sender.hasPermission("anything.at.all"));
        assertTrue(sender.getGroups().isEmpty());
        assertTrue(sender.getPermissions().isEmpty());
        assertEquals(sender, sender);
        assertFalse(sender.equals(CapturingSender.create(new ArrayList<>())));
        assertEquals("CapturingSender", sender.toString());
        assertEquals(sender.hashCode(), sender.hashCode());
        sender.setPermission("x", true); // anything else is ignored
    }
}
