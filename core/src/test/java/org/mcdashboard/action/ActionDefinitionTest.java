/*
 * Copyright (c) 2026 MVdW-Software
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package org.mcdashboard.action;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ActionDefinitionTest {
    private static Map<String, Object> map(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) m.put((String) kv[i], kv[i + 1]);
        return m;
    }

    private static ActionDefinition parse(String id, Map<String, Object> m) {
        return ActionDefinition.parse(id, m);
    }

    private static String problem(String id, Map<String, Object> m) {
        return assertThrows(IllegalArgumentException.class, () -> parse(id, m)).getMessage();
    }

    @Test
    void aPlainActionHasDefaults() {
        ActionDefinition d = parse("save-all", map("command", "/save-all"));
        assertEquals("save-all", d.command());
        assertEquals("mcdashboard.action.save-all", d.permission());
        assertFalse(d.toggle());
        assertFalse(d.asPlayer());
        assertFalse(d.danger());
        assertFalse(d.capture());
        assertEquals(ActionDefinition.Confirm.NONE, d.confirm());
        assertEquals(0, d.cooldownMs());
        assertEquals("save-all", d.render(Map.of(), false));
    }

    @Test
    void everyOptionIsRead() {
        ActionDefinition d = parse("w", map("command", "whitelist add {player}", "as", "player", "permission", "my.node",
                "args", map("player", map("type", "player")), "confirm", "hold", "danger", true, "cooldown", "2m",
                "output", "capture", "icon", "fa6-solid:x", "title", map("en", "Add", "nl", "Toevoegen"), "description", "Adds"));
        assertTrue(d.asPlayer());
        assertEquals("my.node", d.permission());
        assertEquals(ActionDefinition.Confirm.HOLD, d.confirm());
        assertTrue(d.danger());
        assertEquals(120_000, d.cooldownMs());
        assertTrue(d.capture());
        assertEquals("fa6-solid:x", d.icon());
        assertEquals("Toevoegen", d.toJson(List.of("nl"), "en").get("title"));
        assertEquals("whitelist add Steve", d.render(Map.of("player", "Steve"), false));
    }

    @Test
    void aSwitchHasOnAndOffAndTheClientNeverSeesTheCommand() {
        ActionDefinition d = parse("maintenance", map("on", "maintenance on", "off", "maintenance off", "state", "maintenance-on"));
        assertTrue(d.toggle());
        assertEquals("maintenance on", d.render(Map.of(), true));
        assertEquals("maintenance off", d.render(Map.of(), false));
        Map<String, Object> json = d.toJson(List.of(), "en");
        assertEquals("switch", json.get("kind"));
        assertEquals("maintenance-on", json.get("state"));
        assertEquals("maintenance", json.get("title"));
        assertFalse(json.toString().contains("maintenance off"));
        assertFalse(json.containsKey("command"));
    }

    @Test
    void aSwitchWrittenWithBareOnAndOffKeysWorksBecauseYamlReadsThemAsBooleans() {
        Map<Object, Object> raw = new LinkedHashMap<>();
        raw.put(Boolean.TRUE, "maintenance on");
        raw.put(Boolean.FALSE, "maintenance off");
        ActionDefinition d = ActionDefinition.parse("maintenance", raw);
        assertTrue(d.toggle());
        assertEquals("maintenance on", d.render(Map.of(), true));
        assertEquals("maintenance off", d.render(Map.of(), false));
    }

    @Test
    void aSwitchWithBareKeysAlsoWorksWhenTheServerLoaderTurnedThemIntoStrings() {
        // Bukkit's YamlConfiguration stringifies every key, so `on:` and `off:` reach the parser as "true" and "false".
        Map<Object, Object> raw = new LinkedHashMap<>();
        raw.put("true", "whitelist on");
        raw.put("false", "whitelist off");
        ActionDefinition d = ActionDefinition.parse("whitelist", raw);
        assertTrue(d.toggle());
        assertEquals("whitelist on", d.render(Map.of(), true));
        assertEquals("whitelist off", d.render(Map.of(), false));
    }

    @Test
    void bothConfirmSpellingsAndTheOthers() {
        assertEquals(ActionDefinition.Confirm.CONFIRM, parse("a", map("command", "x", "confirm", true)).confirm());
        assertEquals(ActionDefinition.Confirm.CONFIRM, parse("a", map("command", "x", "confirm", "confirm")).confirm());
        assertEquals(ActionDefinition.Confirm.CONFIRM, parse("a", map("command", "x", "confirm", "true")).confirm());
        assertEquals(ActionDefinition.Confirm.NONE, parse("a", map("command", "x", "confirm", false)).confirm());
        assertEquals(ActionDefinition.Confirm.NONE, parse("a", map("command", "x", "confirm", "none")).confirm());
        assertEquals(ActionDefinition.Confirm.NONE, parse("a", map("command", "x", "confirm", "false")).confirm());
        assertTrue(problem("a", map("command", "x", "confirm", "maybe")).contains("confirm"));
    }

    @Test
    void cooldownUnits() {
        assertEquals(90_000, ActionDefinition.cooldown(90));
        assertEquals(30_000, ActionDefinition.cooldown("30s"));
        assertEquals(250, ActionDefinition.cooldown("250ms"));
        assertEquals(3_600_000, ActionDefinition.cooldown("1h"));
        assertEquals(0, ActionDefinition.cooldown(null));
        assertThrows(IllegalArgumentException.class, () -> ActionDefinition.cooldown("soon"));
        assertThrows(IllegalArgumentException.class, () -> ActionDefinition.cooldown("-5"));
        assertThrows(IllegalArgumentException.class, () -> ActionDefinition.cooldown("25h"));
    }

    @Test
    void badDefinitionsAreExplained() {
        assertTrue(problem("Bad Id", map("command", "x")).contains("ids"));
        assertTrue(problem("a", map()).contains("needs a command"));
        assertTrue(problem("a", map("command", "x", "on", "y", "off", "z")).contains("either"));
        assertTrue(problem("a", map("on", "y")).contains("both on and off"));
        assertTrue(problem("a", map("command", "  /  ")).contains("empty"));
        assertTrue(problem("a", map("command", "say hi\nstop")).contains("one line"));
        assertTrue(problem("a", map("command", "x".repeat(300))).contains("longer"));
        assertTrue(problem("a", map("command", "say {who}")).contains("{who}"));
        assertTrue(problem("a", map("command", "say hi", "args", map("n", map("type", "int")))).contains("never used"));
        assertTrue(problem("a", map("command", "x", "as", "root")).contains("console or player"));
        assertTrue(problem("a", map("command", "x", "permission", "bad node!")).contains("permission"));
        assertTrue(problem("a", map("command", "x", "state", "p")).contains("switch"));
        assertTrue(problem("a", map("command", "say {n}", "args", map("n", "int"))).contains("must be a map"));
    }

    @Test
    void parseAllSkipsTheBrokenAndWarnsAboutRiskyCommands() {
        Map<String, Object> section = new LinkedHashMap<>();
        section.put("good", map("command", "save-all"));
        section.put("broken", map("command", "say {nope}"));
        section.put("stopper", map("command", "stop"));
        section.put("notamap", "text");
        List<String> warnings = new ArrayList<>();
        List<ActionDefinition> all = ActionDefinition.parseAll(section, warnings::add);
        assertEquals(List.of("good", "stopper"), all.stream().map(ActionDefinition::id).toList());
        assertEquals(3, warnings.size());
        assertTrue(warnings.stream().anyMatch(w -> w.contains("broken") && w.contains("ignored")));
        assertTrue(warnings.stream().anyMatch(w -> w.contains("stopper") && w.contains("take over")));
        assertTrue(warnings.stream().anyMatch(w -> w.contains("notamap")));
        assertTrue(ActionDefinition.parseAll(null, warnings::add).isEmpty());
    }

    // ---- arguments -------------------------------------------------------------------------------------------------

    private static ActionArg arg(String name, Map<String, Object> m) {
        return ActionArg.parse(name, m);
    }

    @Test
    void integersAreChecked() {
        ActionArg a = arg("n", map("type", "int", "min", 1, "max", 30, "default", 5));
        assertEquals("7", a.resolve(7));
        assertEquals("7", a.resolve("7"));
        assertEquals("5", a.resolve(null));
        assertTrue(assertThrows(IllegalArgumentException.class, () -> a.resolve(31)).getMessage().contains("between"));
        assertThrows(IllegalArgumentException.class, () -> a.resolve("7; stop"));
        assertThrows(IllegalArgumentException.class, () -> a.resolve("1.5"));
        assertEquals(1L, a.toJson().get("min"));
        assertEquals("5", a.toJson().get("default"));
    }

    @Test
    void decimalsAndBooleans() {
        ActionArg d = arg("x", map("type", "decimal", "min", 0, "max", 2));
        assertEquals("1.5", d.resolve("1.5"));
        assertEquals("100", arg("y", map("type", "number")).resolve("100"));
        assertThrows(IllegalArgumentException.class, () -> d.resolve("3"));
        assertThrows(IllegalArgumentException.class, () -> d.resolve("abc"));
        ActionArg b = arg("b", map("type", "bool"));
        assertEquals("true", b.resolve(true));
        assertThrows(IllegalArgumentException.class, () -> b.resolve("yes"));
    }

    @Test
    void enumsAndPlayers() {
        ActionArg e = arg("w", map("type", "enum", "values", List.of("clear", "rain", "thunder")));
        assertEquals("rain", e.resolve("rain"));
        assertTrue(assertThrows(IllegalArgumentException.class, () -> e.resolve("snow")).getMessage().contains("clear, rain, thunder"));
        assertEquals(List.of("clear", "rain", "thunder"), e.toJson().get("values"));
        ActionArg p = arg("player", map("type", "player"));
        assertEquals("Steve_1", p.resolve("Steve_1"));
        assertThrows(IllegalArgumentException.class, () -> p.resolve("Steve griefing"));
        assertThrows(IllegalArgumentException.class, () -> p.resolve("Steve\nstop"));
        assertThrows(IllegalArgumentException.class, () -> p.resolve("a".repeat(65)));
        assertEquals(64, p.toJson().get("maxLength"));
    }

    @Test
    void stringsNeedAPatternAndNeverTakeControlCharacters() {
        ActionArg s = arg("reason", map("type", "string", "pattern", "[a-z ]+", "max-length", 20));
        assertEquals("be nice", s.resolve("be nice"));
        assertThrows(IllegalArgumentException.class, () -> s.resolve("BE NICE"));
        assertThrows(IllegalArgumentException.class, () -> s.resolve("a".repeat(21)));
        ActionArg any = arg("any", map("type", "string", "pattern", ".*"));
        assertThrows(IllegalArgumentException.class, () -> any.resolve("line one\nstop"));
        assertThrows(IllegalArgumentException.class, () -> any.resolve("tab\there"));
        assertThrows(IllegalArgumentException.class, () -> any.resolve(""));
        assertThrows(IllegalArgumentException.class, () -> any.resolve(List.of("a")));
        assertThrows(IllegalArgumentException.class, () -> any.resolve(null));
    }

    @Test
    void badArgumentDefinitions() {
        assertTrue(assertThrows(IllegalArgumentException.class, () -> arg("Bad", map("type", "int"))).getMessage().contains("names"));
        assertTrue(assertThrows(IllegalArgumentException.class, () -> arg("a", map("type", "blob"))).getMessage().contains("type"));
        assertTrue(assertThrows(IllegalArgumentException.class, () -> arg("a", map("type", "string"))).getMessage().contains("pattern"));
        assertTrue(assertThrows(IllegalArgumentException.class, () -> arg("a", map("type", "string", "pattern", "["))).getMessage().contains("invalid pattern"));
        assertTrue(assertThrows(IllegalArgumentException.class, () -> arg("a", map("type", "enum"))).getMessage().contains("values"));
        assertTrue(assertThrows(IllegalArgumentException.class, () -> arg("a", map("type", "enum", "values", List.of("a b")))).getMessage().contains("enum value"));
        assertTrue(assertThrows(IllegalArgumentException.class, () -> arg("a", map("type", "int", "min", 5, "max", 1))).getMessage().contains("min is above max"));
        assertTrue(assertThrows(IllegalArgumentException.class, () -> arg("a", map("type", "int", "min", "low"))).getMessage().contains("must be a number"));
        assertTrue(assertThrows(IllegalArgumentException.class, () -> arg("a", map("type", "int", "max", 5, "default", 9))).getMessage().contains("default"));
        assertNull(arg("a", map("type", "bool")).defaultValue());
    }
}
