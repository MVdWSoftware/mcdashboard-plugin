/*
 * Copyright (c) 2026 MVdW-Software
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package org.mcdashboard.messages;

import org.mcdashboard.config.YamlCodec;
import org.mcdashboard.dashboard.Languages;
import org.mcdashboard.platform.Log;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * The plugin's own chat text, in every language a dashboard can be published in. The bundled English file is the
 * fallback: a key missing from another language (or from an owner's copy in {@code locale/}) is read from there, and a
 * key that exists nowhere is returned as-is so a broken translation never hides the command.
 */
public final class Messages {
    /** Where the bundled catalogue lives in the jar. */
    static final String RESOURCE = "locale/";
    /** The language every lookup falls back to. */
    private static final String FALLBACK = "en";

    private final Map<String, Map<String, String>> languages;

    private Messages(Map<String, Map<String, String>> languages) {
        this.languages = languages;
    }

    /**
     * Reads the bundled catalogue and overlays the owner's files from {@code locale/}, language by language. A missing
     * or unreadable file changes nothing: the bundled text keeps being used.
     *
     * @param yaml      The YAML codec of this platform.
     * @param localeDir {@code plugins/MCDashboard/locale/}, which may not exist yet.
     * @param log       Where a broken file is reported.
     * @return The loaded catalogue; never null.
     */
    public static Messages load(YamlCodec yaml, Path localeDir, Log log) {
        Map<String, Map<String, String>> loaded = new LinkedHashMap<>();
        for (String language : Languages.SUPPORTED) {
            Map<String, String> texts = new LinkedHashMap<>(readBundled(yaml, language, log));
            texts.putAll(readFile(yaml, localeDir.resolve(language + ".yml"), log));
            loaded.put(language, Map.copyOf(texts));
        }
        return new Messages(java.util.Collections.unmodifiableMap(new LinkedHashMap<>(loaded)));
    }

    /**
     * The text of a key in one language, with {@code &} colour codes turned into {@code §} and every {@code {name}}
     * replaced by the value that follows it in {@code placeholders}.
     *
     * @param language     A language tag such as {@code nl-BE}, or null for English.
     * @param key          The catalogue key, for example {@code command.denied}.
     * @param placeholders Name/value pairs: {@code "node", "mcdashboard.admin"}.
     * @return The rendered text; the key itself when no language defines it.
     */
    public String text(String language, String key, Object... placeholders) {
        String code = Languages.normaliseOrDefault(language);
        String value = languages.getOrDefault(code, Map.of()).get(key);
        if (value == null) value = languages.getOrDefault(FALLBACK, Map.of()).get(key);
        if (value == null) value = key;
        // Colour first: a placeholder (a link, a player name) must not have its & read as a colour code.
        value = value.replace('&', '§');
        for (int i = 0; i + 1 < placeholders.length; i += 2) {
            value = value.replace("{" + placeholders[i] + "}", String.valueOf(placeholders[i + 1]));
        }
        return value;
    }

    /**
     * The keys one language defines, for tests and for explaining a catalogue.
     *
     * @param language A language code such as {@code en}.
     * @return The keys of that language, empty when it is not loaded.
     */
    public Set<String> keys(String language) {
        Map<String, String> texts = languages.get(language);
        return texts == null ? Set.of() : texts.keySet();
    }

    /**
     * The languages with a catalogue.
     *
     * @return The language codes, in the order {@link Languages#SUPPORTED} lists them.
     */
    public List<String> languages() {
        return List.copyOf(languages.keySet());
    }

    private static InputStream resource(String language) {
        return Messages.class.getResourceAsStream("/" + RESOURCE + language + ".yml");
    }

    private static Map<String, String> readBundled(YamlCodec yaml, String language, Log log) {
        try (InputStream in = resource(language)) {
            if (in == null) {
                log.warning("The bundled " + RESOURCE + language + ".yml is missing.");
                return Map.of();
            }
            return flatten(yaml.parse(new String(in.readAllBytes(), StandardCharsets.UTF_8)));
        } catch (IOException | RuntimeException e) {
            log.warning("Could not read the bundled " + RESOURCE + language + ".yml: " + e.getMessage());
            return Map.of();
        }
    }

    private static Map<String, String> readFile(YamlCodec yaml, Path path, Log log) {
        if (!Files.isRegularFile(path)) return Map.of();
        try {
            return flatten(yaml.parse(Files.readString(path, StandardCharsets.UTF_8)));
        } catch (IOException | RuntimeException e) {
            log.warning("Could not read locale/" + path.getFileName() + ": " + e.getMessage() + ". The bundled text is used.");
            return Map.of();
        }
    }

    /** The catalogue is a flat map of keys to strings; anything else in an owner's file is ignored. */
    private static Map<String, String> flatten(Map<String, Object> parsed) {
        Map<String, String> texts = new LinkedHashMap<>();
        for (Map.Entry<String, Object> entry : parsed.entrySet()) {
            if (entry.getKey() == null || entry.getValue() == null) continue;
            if (entry.getValue() instanceof String s) texts.put(entry.getKey().toLowerCase(Locale.ROOT), s);
        }
        return texts;
    }
}
