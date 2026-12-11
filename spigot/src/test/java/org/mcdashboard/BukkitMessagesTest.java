/*
 * Copyright (c) 2026 MVdW-Software
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package org.mcdashboard;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.logging.Logger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mcdashboard.messages.Messages;
import org.mcdashboard.platform.Log;

/**
 * The message catalogue has dotted keys ({@code command.link.self}); Bukkit's YAML reader turns them into nested sections.
 * On a real Paper server every chat message showed as its key until the catalogue joined them back together.
 */
class BukkitMessagesTest {
    @TempDir
    Path data;

    @Test
    void theBundledMessagesAreReadWithBukkitsYamlReader() {
        Messages messages = Messages.load(new BukkitYaml(), data.resolve("locale"), Log.of(Logger.getAnonymousLogger()));
        for (String language : messages.languages()) {
            assertNotEquals("command.link.self", messages.text(language, "command.link.self", "code", "ABCD-2345"), language);
            assertTrue(messages.text(language, "command.link.self", "code", "ABCD-2345").contains("ABCD-2345"), language);
        }
        assertEquals(messages.keys("en"), messages.keys("nl"));
    }

    @Test
    void anOwnersCopyOverridesIt() throws Exception {
        Files.createDirectories(data.resolve("locale"));
        Files.writeString(data.resolve("locale/en.yml"), "command.players-only: \"Players only, sorry.\"\n");
        Messages messages = Messages.load(new BukkitYaml(), data.resolve("locale"), Log.of(Logger.getAnonymousLogger()));
        assertEquals("Players only, sorry.", messages.text("en", "command.players-only"));
    }
}
