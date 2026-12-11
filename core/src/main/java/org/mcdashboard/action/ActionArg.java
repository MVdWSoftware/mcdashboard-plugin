/*
 * Copyright (c) 2026 MVdW-Software
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package org.mcdashboard.action;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * One argument of an action, with the type that decides what a client may send for it. Every value is validated against
 * its type before it is put into the command, and none can contain whitespace the owner did not allow or a control
 * character, so an argument can never become a second command.
 *
 * @param name         The name used as {@code {name}} in the command.
 * @param type         What the value is.
 * @param min          The smallest allowed number ({@link Type#INT}, {@link Type#DECIMAL}).
 * @param max          The largest allowed number.
 * @param defaultValue The value used when the client sends none; null when the argument is required.
 * @param values       The allowed values of an {@link Type#ENUM}.
 * @param pattern      The whole value must match this ({@link Type#STRING}).
 * @param maxLength    The longest value in characters.
 */
public record ActionArg(String name, Type type, double min, double max, String defaultValue, List<String> values,
                        Pattern pattern, int maxLength) {
    /** The kinds of argument. */
    public enum Type {
        /** A whole number between {@code min} and {@code max}. */
        INT,
        /** A decimal number between {@code min} and {@code max}. */
        DECIMAL,
        /** {@code true} or {@code false}. */
        BOOL,
        /** One of a fixed list of words. */
        ENUM,
        /** A player name: letters, digits, dot and underscore. */
        PLAYER,
        /** Text that matches the owner's pattern. */
        STRING;

        /**
         * The type with this name in the YAML.
         *
         * @param name The YAML value.
         * @return The type, or null when it is unknown.
         */
        static Type of(String name) {
            if (name == null) return null;
            return switch (name.trim().toLowerCase(Locale.ROOT)) {
                case "int", "integer" -> INT;
                case "decimal", "number", "double" -> DECIMAL;
                case "bool", "boolean" -> BOOL;
                case "enum" -> ENUM;
                case "player" -> PLAYER;
                case "string", "text" -> STRING;
                default -> null;
            };
        }
    }

    /** A name in an action's command. */
    static final Pattern NAME = Pattern.compile("[a-z][a-z0-9_]{0,31}");
    private static final Pattern PLAYER_NAME = Pattern.compile("[A-Za-z0-9_.]{1,32}");
    private static final Pattern WORD = Pattern.compile("[A-Za-z0-9_.:+-]{1,32}");
    private static final int DEFAULT_LENGTH = 64;
    private static final int MAX_LENGTH = 256;

    /**
     * Reads one argument of {@code actions.yml}.
     *
     * @param name The argument name.
     * @param raw  The YAML map that describes it.
     * @return The argument.
     * @throws IllegalArgumentException When the description is not valid; the message says why.
     */
    static ActionArg parse(String name, Map<?, ?> raw) {
        if (!NAME.matcher(name).matches()) {
            throw new IllegalArgumentException("argument '" + name + "': names are lower case letters, digits and _, starting with a letter");
        }
        Type type = Type.of(raw.get("type") == null ? null : raw.get("type").toString());
        if (type == null) {
            throw new IllegalArgumentException("argument '" + name + "': type must be int, decimal, bool, enum, player or string");
        }
        double min = number(raw.get("min"), -1_000_000_000d, name, "min");
        double max = number(raw.get("max"), 1_000_000_000d, name, "max");
        if (min > max) throw new IllegalArgumentException("argument '" + name + "': min is above max");
        int length = DEFAULT_LENGTH;
        if (raw.get("max-length") instanceof Number n) length = Math.max(1, Math.min(MAX_LENGTH, n.intValue()));
        List<String> values = List.of();
        Pattern pattern = null;
        if (type == Type.ENUM) {
            List<String> list = new ArrayList<>();
            if (raw.get("values") instanceof List<?> l) {
                for (Object o : l) {
                    String v = String.valueOf(o).trim();
                    if (!WORD.matcher(v).matches()) {
                        throw new IllegalArgumentException("argument '" + name + "': enum value '" + v + "' may only use letters, digits and _ . : + -");
                    }
                    list.add(v);
                }
            }
            if (list.isEmpty()) throw new IllegalArgumentException("argument '" + name + "': an enum needs values");
            values = List.copyOf(list);
        } else if (type == Type.STRING) {
            Object p = raw.get("pattern");
            if (p == null || p.toString().isBlank()) {
                throw new IllegalArgumentException("argument '" + name + "': a string needs a pattern (a regular expression the whole value must match)");
            }
            try {
                pattern = Pattern.compile(p.toString());
            } catch (PatternSyntaxException e) {
                throw new IllegalArgumentException("argument '" + name + "': invalid pattern: " + e.getDescription());
            }
        }
        String fallback = raw.get("default") == null ? null : raw.get("default").toString();
        ActionArg arg = new ActionArg(name, type, min, max, null, values, pattern, length);
        if (fallback != null) {
            try {
                fallback = arg.check(fallback);
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException("argument '" + name + "': default is not valid: " + e.getMessage());
            }
            arg = new ActionArg(name, type, min, max, fallback, values, pattern, length);
        }
        return arg;
    }

    private static double number(Object o, double fallback, String name, String key) {
        if (o == null) return fallback;
        if (o instanceof Number n && Double.isFinite(n.doubleValue())) return n.doubleValue();
        throw new IllegalArgumentException("argument '" + name + "': " + key + " must be a number");
    }

    /**
     * The value to use: what the client sent, else the default.
     *
     * @param sent What the client sent, or null.
     * @return The validated text to put into the command.
     * @throws IllegalArgumentException When the value is missing or not valid; the message is safe to show to the client.
     */
    String resolve(Object sent) {
        if (sent == null) {
            if (defaultValue != null) return defaultValue;
            throw new IllegalArgumentException("missing argument '" + name + "'");
        }
        return check(sent instanceof Boolean || sent instanceof Number || sent instanceof CharSequence ? sent.toString() : "\0");
    }

    /** Validates one value and returns it in the form the command uses. */
    private String check(String raw) {
        String v = raw.trim();
        if (v.isEmpty() || v.length() > maxLength) throw bad("must be 1 to " + maxLength + " characters");
        for (int i = 0; i < v.length(); i++) {
            if (Character.isISOControl(v.charAt(i))) throw bad("must not contain control characters");
        }
        switch (type) {
            case INT -> {
                long n;
                try {
                    n = Long.parseLong(v);
                } catch (NumberFormatException e) {
                    throw bad("must be a whole number");
                }
                if (n < min || n > max) throw bad("must be between " + (long) Math.max(min, Long.MIN_VALUE) + " and " + (long) Math.min(max, Long.MAX_VALUE));
                return Long.toString(n);
            }
            case DECIMAL -> {
                BigDecimal n;
                try {
                    n = new BigDecimal(v);
                } catch (NumberFormatException e) {
                    throw bad("must be a number");
                }
                if (n.doubleValue() < min || n.doubleValue() > max) throw bad("must be between " + min + " and " + max);
                return n.toPlainString();
            }
            case BOOL -> {
                if (!v.equals("true") && !v.equals("false")) throw bad("must be true or false");
                return v;
            }
            case ENUM -> {
                if (!values.contains(v)) throw bad("must be one of " + String.join(", ", values));
                return v;
            }
            case PLAYER -> {
                if (!PLAYER_NAME.matcher(v).matches()) throw bad("is not a player name");
                return v;
            }
            default -> {
                if (!pattern.matcher(v).matches()) throw bad("has the wrong format");
                return v;
            }
        }
    }

    private IllegalArgumentException bad(String problem) {
        return new IllegalArgumentException("argument '" + name + "' " + problem);
    }

    /**
     * The argument as the app needs it to build a form.
     *
     * @return A JSON-ready description: name, type and its limits.
     */
    Map<String, Object> toJson() {
        Map<String, Object> o = new java.util.LinkedHashMap<>();
        o.put("name", name);
        o.put("type", type.name().toLowerCase(Locale.ROOT));
        if (type == Type.INT || type == Type.DECIMAL) {
            if (min > -1_000_000_000d) o.put("min", type == Type.INT ? (Object) (long) min : min);
            if (max < 1_000_000_000d) o.put("max", type == Type.INT ? (Object) (long) max : max);
        }
        if (type == Type.ENUM) o.put("values", values);
        if (type == Type.STRING || type == Type.PLAYER) o.put("maxLength", maxLength);
        if (defaultValue != null) o.put("default", defaultValue);
        return o;
    }
}
