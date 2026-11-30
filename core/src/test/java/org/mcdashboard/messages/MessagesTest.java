/*
 * Copyright (c) 2026 MVdW-Software
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package org.mcdashboard.messages;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mcdashboard.FakePlatform;
import org.mcdashboard.SnakeYamlCodec;

class MessagesTest {
    @TempDir
    Path data;

    private Messages load() {
        return Messages.load(new SnakeYamlCodec(), data.resolve("locale"), new FakePlatform().log());
    }

    @Test
    void everyShippedLanguageDefinesTheSameKeys() {
        Messages messages = load();
        Set<String> english = messages.keys("en");
        assertFalse(english.isEmpty());
        assertEquals(Set.of("en", "nl", "fr", "de", "es"), Set.copyOf(messages.languages()));
        for (String language : messages.languages()) {
            assertEquals(english, messages.keys(language), "the " + language + " catalogue is incomplete");
        }
    }

    @Test
    void anOwnersFileOverridesTheBundledTextAndTheRestFallsBack() throws Exception {
        Files.createDirectories(data.resolve("locale"));
        Files.writeString(data.resolve("locale/en.yml"), "command.players-only: \"Players only, sorry.\"\n");
        Messages messages = load();
        assertEquals("Players only, sorry.", messages.text("en", "command.players-only"));
        assertTrue(messages.keys("en").contains("command.not-running"));
    }

    @Test
    void placeholdersAreFilledAndColourCodesBecomeSectionSigns() {
        Messages messages = load();
        String text = messages.text("en", "command.denied", "node", "mcdashboard.admin");
        assertTrue(text.contains("§fmcdashboard.admin§7"), text);
        assertTrue(text.startsWith("You don't have permission"), text);
    }

    @Test
    void anUnsupportedLanguageFallsBackToEnglishAndAnUnknownKeyStaysVisible() {
        Messages messages = load();
        assertEquals(messages.text("en", "command.players-only"), messages.text("pt-BR", "command.players-only"));
        assertEquals("no.such.key", messages.text("nl", "no.such.key"));
    }

    @Test
    void brokenAndOddOwnerFilesAreIgnoredKeyByKey() throws Exception {
        Files.createDirectories(data.resolve("locale"));
        Files.writeString(data.resolve("locale/nl.yml"), "broken: [unclosed\n");
        Files.writeString(data.resolve("locale/de.yml"),
                "command.players-only: 42\ncommand.not-running: null\ncommand.reload.success: \"Weiter\"\n");
        Messages messages = load();
        assertEquals("Dit commando kan alleen door een speler gebruikt worden.", messages.text("nl", "command.players-only"));
        assertEquals("Weiter", messages.text("de", "command.reload.success"));
        assertEquals(messages.text("de", "command.players-only"), "Dieser Befehl kann nur von einem Spieler verwendet werden.");
        assertTrue(messages.keys("pt").isEmpty());
    }

    @Test
    void aMissingBundledFileDoesNotStopTheCatalogue() {
        Messages messages = Messages.load(new SnakeYamlCodec(), data.resolve("nowhere"), new FakePlatform().log());
        assertTrue(messages.keys("en").contains("command.about.title"));
    }
}
