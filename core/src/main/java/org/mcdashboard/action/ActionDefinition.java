/*
 * Copyright (c) 2026 MVdW-Software
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package org.mcdashboard.action;

import org.mcdashboard.dashboard.LocalizedText;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * One entry of {@code actions.yml}: a command the owner lets a paired device run. The command is a fixed template;
 * a client can only choose the values of the declared arguments, each checked against its type.
 *
 * @param id          The action id (the key in {@code actions.yml}).
 * @param title       The name shown on the button, translatable; null falls back to the id.
 * @param description What the action does, translatable; null when there is none.
 * @param icon        An icon in {@code pack:name} format; null when unset.
 * @param command     The command template, without a leading slash; null for a switch.
 * @param on          The command that switches a switch on; null for a plain action.
 * @param off         The command that switches a switch off; null for a plain action.
 * @param state       The placeholder that tells whether a switch is on; null when none.
 * @param asPlayer    Whether the command runs as the paired player instead of the console.
 * @param permission  The permission node the paired player needs.
 * @param args        The arguments a client may send, in order.
 * @param confirm     How the app asks before it runs the action.
 * @param danger      Whether the app marks the action as dangerous and the audit log flags it.
 * @param cooldownMs  The time after a run during which nobody can run it again; 0 for none.
 * @param capture     Whether the command's own feedback is wanted, where the platform can provide it.
 */
public record ActionDefinition(String id, LocalizedText title, LocalizedText description, String icon, String command,
                               String on, String off, String state, boolean asPlayer, String permission,
                               Map<String, ActionArg> args, Confirm confirm, boolean danger, long cooldownMs, boolean capture) {
    /** Prefix of the permission an action gets when it names none. */
    public static final String PERMISSION_PREFIX = "mcdashboard.action.";
    /** How the app asks the player before it runs an action. */
    public enum Confirm {
        /** Runs at once. */
        NONE,
        /** Asks "are you sure?" first. */
        CONFIRM,
        /** The player must press and hold the button. */
        HOLD
    }

    private static final Pattern ID = Pattern.compile("[a-z0-9][a-z0-9-]{0,47}");
    private static final Pattern TOKEN = Pattern.compile("\\{([a-z][a-z0-9_]*)}");
    private static final Pattern NODE = Pattern.compile("[A-Za-z0-9_.*-]{1,100}");
    private static final int MAX_COMMAND = 256;
    /** First words whose commands hand out control of the server; allowed, but the console warns about them. */
    private static final Set<String> RISKY = Set.of("stop", "restart", "op", "deop", "reload", "lp", "luckperms", "pex", "perms", "minecraft:op", "minecraft:stop");

    /**
     * Whether this action is a switch with an on and an off command.
     *
     * @return True for a switch.
     */
    public boolean toggle() {
        return command == null;
    }

    /**
     * The command line for one run.
     *
     * @param values The validated argument values by name.
     * @param on     For a switch whether to switch it on; ignored for a plain action.
     * @return The command to run, without a leading slash.
     */
    public String render(Map<String, String> values, boolean on) {
        String template = toggle() ? (on ? this.on : off) : command;
        Matcher m = TOKEN.matcher(template);
        StringBuilder out = new StringBuilder();
        while (m.find()) m.appendReplacement(out, Matcher.quoteReplacement(values.getOrDefault(m.group(1), "")));
        m.appendTail(out);
        return out.toString();
    }

    /**
     * Every command of this action, for the load-time checks.
     *
     * @return The templates.
     */
    List<String> templates() {
        List<String> out = new ArrayList<>();
        if (command != null) out.add(command);
        if (on != null) out.add(on);
        if (off != null) out.add(off);
        return out;
    }

    /**
     * The action as the app lists it.
     *
     * @param preferred       The caller's languages, best first.
     * @param defaultLanguage The server's fallback language.
     * @return A JSON-ready map without the command: a client never sees the template.
     */
    public Map<String, Object> toJson(List<String> preferred, String defaultLanguage) {
        Map<String, Object> o = new LinkedHashMap<>();
        o.put("id", id);
        o.put("title", title == null ? id : title.resolve(preferred, defaultLanguage));
        if (description != null) o.put("description", description.resolve(preferred, defaultLanguage));
        if (icon != null) o.put("icon", icon);
        o.put("kind", toggle() ? "switch" : "button");
        if (state != null) o.put("state", state);
        o.put("confirm", confirm.name().toLowerCase(Locale.ROOT));
        o.put("danger", danger);
        if (cooldownMs > 0) o.put("cooldownMs", cooldownMs);
        List<Object> list = new ArrayList<>();
        for (ActionArg a : args.values()) list.add(a.toJson());
        o.put("args", list);
        return o;
    }

    /**
     * Reads the {@code actions:} section; an entry that is not valid is reported and skipped, so one mistake does not
     * hide the others.
     *
     * @param section The parsed {@code actions} map, id to description; may be null.
     * @param warn    Receives one sentence per problem.
     * @return The valid actions in file order.
     */
    public static List<ActionDefinition> parseAll(Map<String, Object> section, Consumer<String> warn) {
        List<ActionDefinition> out = new ArrayList<>();
        if (section == null) return out;
        for (Map.Entry<String, Object> e : section.entrySet()) {
            try {
                if (!(e.getValue() instanceof Map<?, ?> m)) throw new IllegalArgumentException("must be a map");
                ActionDefinition d = parse(e.getKey(), m);
                if (out.stream().anyMatch(x -> x.id().equals(d.id()))) throw new IllegalArgumentException("is defined twice");
                for (String t : d.templates()) {
                    String first = t.split(" ", 2)[0].toLowerCase(Locale.ROOT);
                    if (RISKY.contains(first)) {
                        warn.accept("action '" + d.id() + "' runs '" + first + "', which can take over or stop the server. "
                                + "Only grant " + d.permission() + " to people you trust with that.");
                    }
                }
                out.add(d);
            } catch (IllegalArgumentException ex) {
                warn.accept("action '" + e.getKey() + "': " + ex.getMessage() + ". It is ignored.");
            }
        }
        return out;
    }

    /** The first of these keys the entry has, so a switch written with bare on: and off: works however the loader read the keys. */
    private static Object first(Map<?, ?> m, Object... keys) {
        for (Object key : keys) if (m.get(key) != null) return m.get(key);
        return null;
    }

    /**
     * Reads one entry.
     *
     * @param id The key in the file.
     * @param m  The entry.
     * @return The action.
     * @throws IllegalArgumentException When the entry is not valid; the message says why.
     */
    static ActionDefinition parse(String id, Map<?, ?> m) {
        if (!ID.matcher(id).matches()) throw new IllegalArgumentException("ids are lower case letters, digits and -");
        String command = template(m.get("command"), "command");
        // YAML 1.1 reads the bare keys on: and off: as the booleans true and false, so a switch written the natural way arrives that way.
        // Bukkit's YamlConfiguration turns every key into a string, so through the server they arrive as "true" and "false".
        String on = template(first(m, "on", Boolean.TRUE, "true"), "on");
        String off = template(first(m, "off", Boolean.FALSE, "false"), "off");
        if (command != null && (on != null || off != null)) throw new IllegalArgumentException("use either command, or on and off, not both");
        if (command == null && (on == null || off == null)) throw new IllegalArgumentException("needs a command (or, for a switch, both on and off)");
        Map<String, ActionArg> args = new LinkedHashMap<>();
        if (m.get("args") instanceof Map<?, ?> raw) {
            for (Map.Entry<?, ?> a : raw.entrySet()) {
                if (!(a.getValue() instanceof Map<?, ?> am)) {
                    throw new IllegalArgumentException("argument '" + a.getKey() + "' must be a map with a type");
                }
                args.put(String.valueOf(a.getKey()), ActionArg.parse(String.valueOf(a.getKey()), am));
            }
        }
        ActionDefinition draft = new ActionDefinition(id, null, null, null, command, on, off, null, false, null, args,
                Confirm.NONE, false, 0, false);
        Set<String> used = new java.util.HashSet<>();
        for (String t : draft.templates()) {
            Matcher tm = TOKEN.matcher(t);
            while (tm.find()) {
                if (!args.containsKey(tm.group(1))) throw new IllegalArgumentException("the command uses {" + tm.group(1) + "} but no such argument is declared");
                used.add(tm.group(1));
            }
        }
        for (String a : args.keySet()) {
            if (!used.contains(a)) throw new IllegalArgumentException("argument '" + a + "' is declared but never used in the command");
        }
        String as = m.get("as") == null ? "console" : m.get("as").toString().trim().toLowerCase(Locale.ROOT);
        if (!as.equals("console") && !as.equals("player")) throw new IllegalArgumentException("as must be console or player");
        String permission = m.get("permission") == null ? PERMISSION_PREFIX + id : m.get("permission").toString().trim();
        if (!NODE.matcher(permission).matches()) throw new IllegalArgumentException("permission is not a valid permission node");
        String state = m.get("state") == null || m.get("state").toString().isBlank() ? null : m.get("state").toString().trim();
        if (state != null && command != null) throw new IllegalArgumentException("state only applies to a switch (on and off)");
        return new ActionDefinition(id, LocalizedText.parse(m.get("title")), LocalizedText.parse(m.get("description")),
                m.get("icon") == null || m.get("icon").toString().isBlank() ? null : m.get("icon").toString().trim(),
                command, on, off, state, as.equals("player"), permission, java.util.Collections.unmodifiableMap(args),
                confirm(m.get("confirm")), Boolean.TRUE.equals(m.get("danger")), cooldown(m.get("cooldown")),
                m.get("output") != null && m.get("output").toString().trim().equalsIgnoreCase("capture"));
    }

    private static String template(Object o, String key) {
        if (o == null) return null;
        String t = o.toString().trim();
        if (t.startsWith("/")) t = t.substring(1).trim();
        if (t.isEmpty()) throw new IllegalArgumentException(key + " is empty");
        if (t.length() > MAX_COMMAND) throw new IllegalArgumentException(key + " is longer than " + MAX_COMMAND + " characters");
        for (int i = 0; i < t.length(); i++) {
            if (Character.isISOControl(t.charAt(i))) throw new IllegalArgumentException(key + " must be one line");
        }
        return t;
    }

    private static Confirm confirm(Object o) {
        if (o == null || Boolean.FALSE.equals(o)) return Confirm.NONE;
        if (Boolean.TRUE.equals(o)) return Confirm.CONFIRM;
        String s = o.toString().trim().toLowerCase(Locale.ROOT);
        if (s.equals("hold")) return Confirm.HOLD;
        if (s.equals("true") || s.equals("confirm")) return Confirm.CONFIRM;
        if (s.equals("false") || s.equals("none")) return Confirm.NONE;
        throw new IllegalArgumentException("confirm must be true, false or hold");
    }

    /** {@code 90}, {@code 90s}, {@code 5m}, {@code 1h}: seconds by default; at most a day. */
    static long cooldown(Object o) {
        if (o == null) return 0;
        String s = o.toString().trim().toLowerCase(Locale.ROOT);
        long unit = 1000;
        if (s.endsWith("ms")) {
            unit = 1;
            s = s.substring(0, s.length() - 2);
        } else if (s.endsWith("s")) {
            s = s.substring(0, s.length() - 1);
        } else if (s.endsWith("m")) {
            unit = 60_000;
            s = s.substring(0, s.length() - 1);
        } else if (s.endsWith("h")) {
            unit = 3_600_000;
            s = s.substring(0, s.length() - 1);
        }
        try {
            long ms = Math.round(Double.parseDouble(s.trim()) * unit);
            if (ms < 0 || ms > 86_400_000L) throw new IllegalArgumentException("cooldown must be between 0 and 24 hours");
            return ms;
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("cooldown must be a duration such as 30s, 5m or 1h");
        }
    }
}
