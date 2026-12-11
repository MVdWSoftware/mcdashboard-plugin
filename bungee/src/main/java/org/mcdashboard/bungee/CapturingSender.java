/*
 * Copyright (c) 2026 MVdW-Software
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package org.mcdashboard.bungee;

import net.md_5.bungee.api.CommandSender;
import net.md_5.bungee.api.chat.BaseComponent;

import java.lang.reflect.Proxy;
import java.util.List;

/**
 * A command sender with every permission that collects what a command says to it, as plain text. It is a dynamic proxy
 * because {@link CommandSender} has grown overloads of {@code sendMessage} over the BungeeCord releases; whichever one a
 * command calls, the text ends up in the list.
 */
final class CapturingSender {
    private CapturingSender() {
    }

    /**
     * Creates the sender.
     *
     * @param lines Receives one entry per message; must be safe for the threads commands run on.
     * @return The sender.
     */
    static CommandSender create(List<String> lines) {
        return (CommandSender) Proxy.newProxyInstance(CommandSender.class.getClassLoader(), new Class<?>[]{CommandSender.class}, (proxy, method, args) -> {
            switch (method.getName()) {
                case "sendMessage", "sendMessages" -> {
                    if (args != null) for (Object arg : args) collect(arg, lines);
                    return null;
                }
                case "getName" -> {
                    return "MCDashboard";
                }
                case "hasPermission" -> {
                    return true;
                }
                case "getGroups", "getPermissions" -> {
                    return java.util.List.of();
                }
                case "hashCode" -> {
                    return System.identityHashCode(proxy);
                }
                case "equals" -> {
                    return proxy == args[0];
                }
                case "toString" -> {
                    return "CapturingSender";
                }
                default -> {
                    return method.getReturnType() == boolean.class ? (Object) false : null;
                }
            }
        });
    }

    private static void collect(Object arg, List<String> lines) {
        if (arg instanceof String s) lines.add(s.replaceAll("§.", ""));
        else if (arg instanceof String[] all) for (String s : all) collect(s, lines);
        else if (arg instanceof BaseComponent c) lines.add(c.toPlainText());
        else if (arg instanceof BaseComponent[] all) lines.add(BaseComponent.toPlainText(all));
    }
}
