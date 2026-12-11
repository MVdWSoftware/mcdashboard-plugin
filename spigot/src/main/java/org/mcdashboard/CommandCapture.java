/*
 * Copyright (c) 2026 MVdW-Software
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package org.mcdashboard;

import org.bukkit.Bukkit;
import org.bukkit.Server;
import org.bukkit.command.CommandSender;

import java.lang.reflect.Method;
import java.util.List;
import java.util.function.Consumer;

/**
 * A command sender that collects what a command says back. Paper (1.20+) offers {@code Server#createCommandSender}, which
 * hands each feedback message to a consumer as an Adventure component; plain Spigot has nothing like it. Both the method
 * and Adventure's plain text serialiser are looked up by reflection, so this jar still loads on Spigot and on a Paper
 * older than the feature, and {@link #create} then returns null ("not captured").
 */
final class CommandCapture {
    private static final Method CREATE = lookupCreate();
    private static final Object PLAIN = lookupPlain();
    private static final Method SERIALIZE = lookupSerialize();

    private CommandCapture() {
    }

    private static Method lookupCreate() {
        try {
            return Server.class.getMethod("createCommandSender", Consumer.class);
        } catch (ReflectiveOperationException | LinkageError e) {
            return null;
        }
    }

    private static Object lookupPlain() {
        try {
            Class<?> type = Class.forName("net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer");
            return type.getMethod("plainText").invoke(null);
        } catch (ReflectiveOperationException | LinkageError e) {
            return null;
        }
    }

    private static Method lookupSerialize() {
        try {
            return Class.forName("net.kyori.adventure.text.serializer.ComponentSerializer")
                    .getMethod("serialize", Class.forName("net.kyori.adventure.text.Component"));
        } catch (ReflectiveOperationException | LinkageError e) {
            return null;
        }
    }

    /**
     * Whether this server can capture command output.
     *
     * @return True on a Paper that has {@code createCommandSender} and Adventure.
     */
    static boolean supported() {
        return CREATE != null && PLAIN != null && SERIALIZE != null;
    }

    /**
     * A sender with console permissions whose feedback is appended to {@code lines}.
     *
     * @param lines Receives the plain text of each message; not thread safe, so only call this on the main thread.
     * @return The sender, or null when {@link #supported()} is false or the server refused.
     */
    static CommandSender create(List<String> lines) {
        if (!supported()) return null;
        Consumer<Object> sink = component -> {
            try {
                lines.add(String.valueOf(SERIALIZE.invoke(PLAIN, component)));
            } catch (ReflectiveOperationException | RuntimeException e) {
                // A message that cannot be read is skipped; the command itself already ran.
            }
        };
        try {
            return (CommandSender) CREATE.invoke(Bukkit.getServer(), sink);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return null;
        }
    }
}
