/*
 * Copyright (c) 2026 MVdW-Software
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package org.mcdashboard.commands;

import org.mcdashboard.MCDashboardCore;
import org.mcdashboard.auth.DeviceStore;
import org.mcdashboard.auth.OtpService;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * The text of {@code /mcdashboard}, independent of the server: each platform parses its own command line, builds a
 * {@link Sender} and calls the sub-command; a platform that can show clickable text or maps adds that on top. Every
 * line comes from the catalogue in {@code locale/}, in the sender's own language when it is known.
 */
public final class DashboardCommands {
    /** The sub-commands, for tab completion and the usage line. */
    public static final List<String> SUBCOMMANDS = List.of("link", "qr", "devices", "revoke", "developer", "tunnel", "about");
    /** The permission node that gates the admin sub-commands. */
    public static final String ADMIN_PERMISSION = "mcdashboard.admin";

    /** Whoever ran the command: a player or the console. */
    public interface Sender {
        /** Sends a chat message to this sender.
         *
         * @param message The text to send.
         */
        void send(String message);

        /** Whether this sender holds the given permission node.
         *
         * @param node The permission node to test.
         * @return True when the sender holds it.
         */
        boolean hasPermission(String node);

        /** The player's UUID, or null for the console.
         *
         * @return The player's UUID as a string, or null for the console.
         */
        String playerUuid();

        /** The client's language tag, such as {@code nl_BE}, or null when the platform does not know it.
         *
         * @return The client's language tag, or null for the console.
         */
        default String language() {
            return null;
        }

        /** Links and commands to offer; a platform with clickable text overrides this, the rest get plain lines.
         *
         * @param actions The links or commands to present to the sender.
         */
        default void sendActions(List<Action> actions) {
            for (Action a : actions) send(" §8» §7" + a.label() + ": §f" + (a.url() != null ? a.url() : a.command()));
        }
    }

    /** Something to open or run: a link ({@code url}) or a command, with a hover text on platforms that have one.
     *
     * @param label The text shown for the action.
     * @param url The link to open, or null.
     * @param command The command to run, or null.
     * @param hover The hover text, or null.
     */
    public record Action(String label, String url, String command, String hover) {
        /** Factory for an external link.
         *
         * @param label The text shown for the action.
         * @param url The link to open.
         * @param hover The hover text, or null.
         * @return The link action.
         */
        public static Action link(String label, String url, String hover) {
            return new Action(label, url, null, hover);
        }

        /** Factory for a chat command.
         *
         * @param label The text shown for the action.
         * @param command The command to run.
         * @param hover The hover text, or null.
         * @return The command action.
         */
        public static Action command(String label, String command, String hover) {
            return new Action(label, null, command, hover);
        }
    }

    private final MCDashboardCore core;

    /** Creates a command handler for the given core instance.
     *
     * @param core The core whose services the commands use.
     */
    public DashboardCommands(MCDashboardCore core) {
        this.core = core;
    }

    /**
     * Renders a catalogue entry in the sender's language, so a platform can reuse the shared text.
     *
     * @param sender The player or console the text is for.
     * @param key The catalogue key.
     * @param placeholders Name/value pairs filling {@code {name}} in the text.
     * @return The rendered text, with § colour codes.
     */
    public String text(Sender sender, String key, Object... placeholders) {
        return core.messages().text(core.messageLanguage(sender.language()), key, placeholders);
    }

    /** Returns the usage string for {@code /mcdashboard}.
     *
     * @param sender The player or console that asked for it.
     * @param label The command label as typed by the player.
     * @return A usage hint like {@code Usage: /mcdashboard <link|qr|...>}.
     */
    public String usageLine(Sender sender, String label) {
        return text(sender, "command.usage", "label", label, "subcommands", String.join("|", SUBCOMMANDS));
    }

    /**
     * Sends an informational message in grey.
     *
     * @param sender The player or console receiving the message.
     * @param message The text to display.
     */
    public void info(Sender sender, String message) {
        sender.send(core.chatPrefix() + "§7" + message);
    }

    /**
     * Sends good news in green.
     *
     * @param sender The player or console receiving the message.
     * @param message The text to display.
     */
    public void success(Sender sender, String message) {
        sender.send(core.chatPrefix() + "§a" + message);
    }

    /**
     * Reports a problem in red.
     *
     * @param sender The player or console receiving the message.
     * @param message The text to display.
     */
    public void error(Sender sender, String message) {
        sender.send(core.chatPrefix() + "§c" + message);
    }

    /**
     * Appends an indented follow-up line without prefix.
     *
     * @param sender The player or console receiving the message.
     * @param message The text to indent.
     */
    public void detail(Sender sender, String message) {
        sender.send(" §8» §7" + message);
    }

    /** Tells the sender they may not do this, and which permission would let them.
     *
     * @param sender The player or console being refused.
     * @param node The permission node that would allow it.
     */
    public void denied(Sender sender, String node) {
        error(sender, text(sender, "command.denied", "node", node));
    }

    /** Shows the usage line for a sub-command, e.g. {@code Usage: /mcd revoke <device id>}.
     *
     * @param sender The player or console to tell.
     * @param label The command label used in the usage line.
     * @param arguments The sub-command arguments to show.
     */
    public void usage(Sender sender, String label, String arguments) {
        error(sender, text(sender, "command.usage.arguments", "label", label, "arguments", arguments));
    }

    /** Shows an unknown-command error with available sub-commands listed.
     *
     * @param sender The player or console to tell.
     * @param label The command label used in the hint.
     * @param subcommands The sub-commands to list.
     */
    public void usageOverview(Sender sender, String label, List<String> subcommands) {
        error(sender, text(sender, "command.usage.unknown", "label", label,
                "subcommands", String.join("|", subcommands)));
    }

    /** Tells a sender they must be a player to use this command.
     *
     * @param sender The console or other non-player sender.
     */
    public void playersOnly(Sender sender) {
        error(sender, text(sender, "command.players-only"));
    }

    /** Tells a sender that a named player is not online.
     *
     * @param sender The player or console to tell.
     * @param name The player name that is not online.
     */
    public void notOnline(Sender sender, String name) {
        error(sender, text(sender, "command.player-not-online", "name", name));
    }

    /** Store pages of the app; the Android listing is public, the iOS listing uses the app's App Store id. */
    static final String ANDROID_URL = "https://play.google.com/store/apps/details?id=org.mcdashboard.app";
    static final String IOS_URL = "https://apps.apple.com/app/id6836318219";

    /**
     * What MCDashboard is, how to get the app and how to link it; the first thing a player sees.
     *
     * @param sender The player receiving the about information.
     * @param label The command label used in sub-command references.
     */
    public void about(Sender sender, String label) {
        sender.send(text(sender, "command.about.title", "version", core.pluginVersion()));
        sender.send(text(sender, "command.about.tagline"));
        sender.send(text(sender, "command.about.step-app"));
        sender.sendActions(List.of(
                Action.link(text(sender, "command.about.store-android"), ANDROID_URL,
                        text(sender, "command.about.store-android-hover")),
                Action.link(text(sender, "command.about.store-ios"), IOS_URL,
                        text(sender, "command.about.store-ios-hover"))));
        sender.send(text(sender, "command.about.step-link"));
        if (core.otps() == null) {
            detail(sender, text(sender, "command.about.link-disabled"));
        } else {
            sender.sendActions(List.of(Action.command(text(sender, "command.about.link-button"), "/" + label + " link",
                    text(sender, "command.about.link-hover", "label", label))));
        }
        sender.send(text(sender, "command.about.more", "language", core.messageLanguage(sender.language())));
        if (sender.hasPermission(ADMIN_PERMISSION)) {
            detail(sender, text(sender, "command.about.admin", "label", label));
            var update = core.updateAvailable();
            if (update != null) {
                detail(sender, text(sender, "command.about.update", "version", update.version(),
                        "running", core.pluginVersion(), "url", update.url()));
            }
        }
    }

    /** Toggles developer mode on or off for admins.
     *
     * @param sender The admin running the command.
     * @param label The command label used in usage hints.
     * @param args The sub-command arguments.
     */
    public void developer(Sender sender, String label, String[] args) {
        if (!sender.hasPermission(ADMIN_PERMISSION)) {
            denied(sender, ADMIN_PERMISSION);
            return;
        }
        if (args.length < 2) {
            String state = text(sender, core.developerMode() ? "command.on" : "command.off");
            info(sender, text(sender, "command.developer.status", "state", state));
            detail(sender, text(sender, "command.developer.hint", "label", label));
            return;
        }
        String value = args[1].toLowerCase(java.util.Locale.ROOT);
        if (!value.equals("on") && !value.equals("off")) {
            usage(sender, label, "developer on|off");
            return;
        }
        core.setDeveloperMode(value.equals("on"));
        success(sender, text(sender, "command.developer.set", "value", value));
    }

    /** Reports the current tunnel status to an admin.
     *
     * @param sender The admin running the command.
     */
    public void tunnel(Sender sender) {
        if (!sender.hasPermission(ADMIN_PERMISSION)) {
            denied(sender, ADMIN_PERMISSION);
            return;
        }
        var t = core.tunnel();
        if (t == null) {
            info(sender, text(sender, "command.tunnel.off"));
            return;
        }
        var st = t.status();
        if (st.connected()) {
            sender.send(core.chatPrefix() + text(sender, "command.tunnel.connected",
                    "duration", duration(sender, st.connectedSinceMs()), "ping", st.rttMs(), "channels", st.channels()));
        } else {
            String extra = st.lastError() == null ? ""
                    : text(sender, "command.tunnel.down-detail", "error", st.lastError(),
                            "ago", ago(sender, st.lastErrorMs()));
            sender.send(core.chatPrefix() + text(sender, "command.tunnel.down",
                    "attempts", st.attempts(), "detail", extra));
        }
    }

    /** Whether MCDashboard is running and ready to accept commands.
     *
     * @param sender The sender to notify when the server is not running.
     * @return True if the web server is active and OTPs are available.
     */
    public boolean running(Sender sender) {
        if (core.otps() != null) return true;
        error(sender, text(sender, "command.not-running"));
        return false;
    }

    /** Creates a pairing code for the player and tells the sender; returns the code.
     *
     * @param sender The player receiving the code message.
     * @param targetUuid UUID of the player to pair.
     * @param targetName Display name of the player to pair.
     * @return The generated pairing code.
     */
    public String link(Sender sender, String targetUuid, String targetName) {
        String code = core.otps().create(targetUuid, targetName);
        boolean self = targetUuid.equals(sender.playerUuid());
        success(sender, text(sender, self ? "command.link.self" : "command.link.other",
                "name", targetName, "code", OtpService.display(code)));
        String link = connectLink(code);
        if (link != null) detail(sender, text(sender, "command.link.open", "link", link));
        return code;
    }

    /** Tells a player how long a code works.
     *
     * @param sender The player being told.
     */
    public void expiryNote(Sender sender) {
        detail(sender, text(sender, "command.link.expiry", "minutes", core.otpTimeoutSeconds() / 60));
    }

    /** Lists the player's devices as plain text, each with the command that removes it.
     *
     * @param sender The player receiving the device list.
     * @param label The command label used in sub-command references.
     * @param playerUuid UUID of the player whose devices to list.
     */
    public void devices(Sender sender, String label, String playerUuid) {
        List<DeviceStore.Device> list = core.devices().devicesOf(playerUuid);
        if (list.isEmpty()) {
            info(sender, text(sender, "command.devices.empty", "label", label, "command", "link"));
            return;
        }
        info(sender, text(sender, "command.devices.header", "summary", summary(sender, list)));
        for (DeviceStore.Device d : list) {
            String seen = core.devices().lastSeen(d.id())
                    .map(t -> text(sender, "command.devices.seen-before", "ago", ago(sender, t)))
                    .orElse(text(sender, "command.devices.seen-never"));
            String client = d.client() == null ? text(sender, "command.devices.client-unknown") : d.client();
            String line = text(sender, "command.devices.entry", "device", d.label(), "client", client,
                    "entitlement", entitlementText(sender, d.entitlement()), "linked", ago(sender, d.createdMs()),
                    "seen", seen)
                    + text(sender, "command.devices.remove", "label", label, "id", d.id());
            detail(sender, line);
        }
    }

    /** {@code 12 devices: 7 via your licence, 3 app unlock, 2 free}; devices that have not said yet are counted last. Self-reported by the app.
     *
     * @param sender The player the summary is written for.
     * @param list The devices to count.
     * @return The sentence describing the list.
     */
    public String summary(Sender sender, List<DeviceStore.Device> list) {
        int server = 0, app = 0, free = 0;
        for (DeviceStore.Device d : list) {
            if ("server".equals(d.entitlement())) server++;
            else if ("app".equals(d.entitlement())) app++;
            else if ("free".equals(d.entitlement())) free++;
        }
        int unknown = list.size() - server - app - free;
        String unreported = unknown > 0 ? text(sender, "command.devices.summary-unknown", "count", unknown) : "";
        return text(sender, list.size() == 1 ? "command.devices.summary-one" : "command.devices.summary",
                "count", list.size(), "server", server, "app", app, "free", free, "unknown", unreported);
    }

    /** What a device says it runs under (self-reported, informational).
     *
     * @param sender The player the text is written for.
     * @param entitlement The entitlement the app reported, or null.
     * @return The description of that entitlement.
     */
    public String entitlementText(Sender sender, String entitlement) {
        if (entitlement == null) return text(sender, "command.entitlement.none");
        return switch (entitlement) {
            case "server" -> text(sender, "command.entitlement.server");
            case "app" -> text(sender, "command.entitlement.app");
            default -> text(sender, "command.entitlement.free");
        };
    }

    /** Revokes a device by id; tells the sender whether it was removed or unknown.
     *
     * @param sender The player or console running the command.
     * @param label The command label used in usage hints.
     * @param args The sub-command arguments; {@code args[1]} is the device id.
     * @param playerUuid The UUID of the player whose devices are checked.
     */
    public void revoke(Sender sender, String label, String[] args, String playerUuid) {
        if (args.length < 2) {
            usage(sender, label, "revoke <device id>");
            return;
        }
        boolean mine = core.devices().get(args[1]).filter(d -> d.playerUuid().equals(playerUuid)).isPresent();
        if (mine && core.devices().remove(args[1])) success(sender, text(sender, "command.revoke.removed"));
        else error(sender, text(sender, "command.revoke.unknown"));
    }

    /** The deep link for a code, or null when the server has no public address configured.
     *
     * @param code The pairing code to embed in the link.
     * @return The {@code mcdashboard://connect} URI string, or null.
     */
    public String connectLink(String code) {
        String publicUrl = core.publicUrl();
        if (publicUrl == null) return null;
        String pin = core.pinnedFingerprint();
        return "mcdashboard://connect?url=" + URLEncoder.encode(publicUrl, StandardCharsets.UTF_8) + "&code=" + code
                + (pin == null ? "" : "&pin=" + pin);
    }

    /** A human-friendly relative time like {@code "5 min ago"} or {@code "just now"}.
     *
     * @param sender The player the text is written for.
     * @param ms Epoch milliseconds to convert.
     * @return A relative-time string from the current moment.
     */
    public String ago(Sender sender, long ms) {
        long s = Math.max(0, (System.currentTimeMillis() - ms) / 1000);
        if (s < 90) return text(sender, "command.ago.now");
        if (s < 5400) return text(sender, "command.ago.minutes", "count", Math.round(s / 60.0));
        if (s < 129600) return text(sender, "command.ago.hours", "count", Math.round(s / 3600.0));
        return text(sender, "command.ago.days", "count", Math.round(s / 86400.0));
    }

    /** A duration without "ago", for "connected for ...".
     *
     * @param sender The player the text is written for.
     * @param ms Epoch milliseconds to convert.
     * @return A duration string from the current moment.
     */
    public String duration(Sender sender, long ms) {
        long s = Math.max(0, (System.currentTimeMillis() - ms) / 1000);
        if (s < 90) return text(sender, "command.duration.now");
        if (s < 5400) return text(sender, "command.duration.minutes", "count", Math.round(s / 60.0));
        if (s < 129600) return text(sender, "command.duration.hours", "count", Math.round(s / 3600.0));
        return text(sender, "command.duration.days", "count", Math.round(s / 86400.0));
    }
}
