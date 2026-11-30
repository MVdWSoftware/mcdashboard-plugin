/*
 * Copyright (c) 2026 MVdW-Software
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package org.mcdashboard.commands;

import net.md_5.bungee.api.ChatColor;
import net.md_5.bungee.api.chat.ClickEvent;
import net.md_5.bungee.api.chat.HoverEvent;
import net.md_5.bungee.api.chat.TextComponent;
import net.md_5.bungee.api.chat.hover.content.Text;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.mcdashboard.MCDashboard;
import org.mcdashboard.auth.DeviceStore;
import org.mcdashboard.auth.OtpService;
import org.mcdashboard.commands.DashboardCommands;
import org.mcdashboard.qr.QrMap;

import java.util.List;
import java.util.Locale;
import java.util.Map;

/** {@code /mcdashboard link [player]|qr|devices|revoke|developer|tunnel|about}; {@code link <player>} is for admins and the console. */
public final class MCDashboardCommand implements CommandExecutor, TabCompleter {
    private final MCDashboard plugin;
    private final DashboardCommands commands;

    /**
     * Creates a new command handler for the /mcdashboard command.
     *
     * @param plugin The main plugin instance.
     * @param commands The shared dashboard command logic.
     */
    public MCDashboardCommand(MCDashboard plugin, DashboardCommands commands) {
        this.plugin = plugin;
        this.commands = commands;
    }

    private static DashboardCommands.Sender sender(CommandSender sender) {
        return new DashboardCommands.Sender() {
            @Override
            public void send(String message) {
                sender.sendMessage(message);
            }

            @Override
            public boolean hasPermission(String node) {
                return sender.hasPermission(node);
            }

            @Override
            public String playerUuid() {
                return sender instanceof Player p ? p.getUniqueId().toString() : null;
            }

            @Override
            public String language() {
                return sender instanceof Player p ? p.getLocale() : null;
            }

            @Override
            public void sendActions(List<DashboardCommands.Action> actions) {
                if (!(sender instanceof Player p)) {
                    DashboardCommands.Sender.super.sendActions(actions);
                    return;
                }
                for (DashboardCommands.Action a : actions) p.spigot().sendMessage(ChatActions.line(a));
            }
        };
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        String sub = args.length == 0 ? "about" : args[0].toLowerCase(Locale.ROOT);
        DashboardCommands.Sender who = sender(sender);
        switch (sub) {
            case "about" -> {
                commands.about(who, label);
                return true;
            }
            case "developer" -> {
                commands.developer(who, label, args);
                return true;
            }
            case "tunnel" -> {
                commands.tunnel(who);
                return true;
            }
            default -> {
            }
        }
        if (!commands.running(who)) return true;
        if (sub.equals("link")) {
            OfflinePlayer target = linkTarget(sender, args);
            if (target == null) {
                commands.usage(who, label, "link" + (sender instanceof Player ? "" : " <player>"));
                return true;
            }
            String name = target.getName() == null ? args[1] : target.getName();
            if (target instanceof Player targetPlayer) QrMap.destroyFor(targetPlayer); // the old map is stale
            String code = plugin.otps().create(target.getUniqueId().toString(), name);
            boolean self = sender instanceof Player me && me.getUniqueId().equals(target.getUniqueId());
            commands.success(who, commands.text(who, self ? "command.link.self" : "command.link.other",
                    "name", name, "code", OtpService.display(code)));
            String link = commands.connectLink(code);
            if (link != null) commands.detail(who, commands.text(who, "command.link.open", "link", link));
            if (sender instanceof Player p) {
                TextComponent copy = new TextComponent(commands.text(who, "command.link.copy"));
                copy.setColor(ChatColor.GREEN);
                copy.setClickEvent(new ClickEvent(ClickEvent.Action.COPY_TO_CLIPBOARD, OtpService.display(code)));
                copy.setHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,
                        new Text(commands.text(who, "command.link.copy-hover"))));
                TextComponent line = new TextComponent(" §8» ");
                line.addExtra(copy);
                if (link != null) {
                    TextComponent qr = new TextComponent("  " + commands.text(who, "command.link.qr"));
                    qr.setColor(ChatColor.AQUA);
                    qr.setClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, "/mcdashboard qr"));
                    qr.setHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,
                            new Text(commands.text(who, "command.link.qr-hover"))));
                    line.addExtra(qr);
                }
                p.spigot().sendMessage(line);
                commands.expiryNote(who);
            }
            return true;
        }
        if (!(sender instanceof Player player)) {
            commands.playersOnly(who);
            return true;
        }
        switch (sub) {
            case "qr" -> {
                QrMap.destroyFor(player); // one live map per player, and it may free the only slot
                if (!hasStorageRoom(player)) {
                    commands.error(who, commands.text(who, "command.qr.room", "label", label));
                    return true;
                }
                String code = plugin.otps().create(player.getUniqueId().toString(), player.getName());
                String link = commands.connectLink(code);
                if (link == null) {
                    commands.info(who, commands.text(who, "command.qr.no-url", "code", OtpService.display(code)));
                    return true;
                }
                long seconds = plugin.otpTimeoutSeconds() < 0 ? 300 : Math.min(300, plugin.otpTimeoutSeconds());
                ItemStack map = QrMap.create(player, link, System.currentTimeMillis() + seconds * 1000,
                        commands.text(who, "command.map.name"),
                        List.of(commands.text(who, "command.map.lore-owner"),
                                commands.text(who, "command.map.lore-expiry", "minutes", Math.max(1, seconds / 60))));
                Map<Integer, ItemStack> leftover = player.getInventory().addItem(map);
                if (!leftover.isEmpty()) {
                    // Never drop a pairing code on the ground and never claim a map the player did not receive.
                    commands.error(who, commands.text(who, "command.qr.room", "label", label));
                    return true;
                }
                commands.success(who, commands.text(who, "command.qr.given", "minutes", Math.max(1, seconds / 60)));
            }
            case "devices" -> {
                List<DeviceStore.Device> list = plugin.devices().devicesOf(player.getUniqueId().toString());
                if (list.isEmpty()) commands.info(who, commands.text(who, "command.devices.empty", "label", label, "command", "qr"));
                else commands.info(who, commands.text(who, "command.devices.header", "summary", commands.summary(who, list)));
                for (DeviceStore.Device d : list) {
                    String seen = plugin.devices().lastSeen(d.id())
                            .map(t -> commands.text(who, "command.devices.seen-before", "ago", commands.ago(who, t)))
                            .orElse(commands.text(who, "command.devices.seen-never"));
                    String client = d.client() == null ? commands.text(who, "command.devices.client-unknown") : d.client();
                    TextComponent line = new TextComponent(" §8» " + commands.text(who, "command.devices.entry",
                            "device", d.label(), "client", client,
                            "entitlement", commands.entitlementText(who, d.entitlement()),
                            "linked", commands.ago(who, d.createdMs()), "seen", seen) + "  ");
                    TextComponent revoke = new TextComponent(commands.text(who, "command.devices.revoke"));
                    revoke.setColor(ChatColor.RED);
                    revoke.setClickEvent(new ClickEvent(ClickEvent.Action.SUGGEST_COMMAND, "/mcdashboard revoke " + d.id()));
                    revoke.setHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,
                            new Text(commands.text(who, "command.devices.revoke-hover"))));
                    line.addExtra(revoke);
                    player.spigot().sendMessage(line);
                }
            }
            case "revoke" -> {
                commands.revoke(who, label, args, player.getUniqueId().toString());
            }
            default -> commands.usageOverview(who, label, DashboardCommands.SUBCOMMANDS);
        }
        return true;
    }

    /**
     * Whether the inventory has an empty storage slot for the QR map. The storage contents are checked because those
     * are the slots {@code addItem} fills; the armour and offhand slots cannot hold a map.
     *
     * @param player The player who is about to receive the map.
     * @return True if {@code addItem} can store the map without dropping it.
     */
    private static boolean hasStorageRoom(Player player) {
        for (ItemStack item : player.getInventory().getStorageContents()) {
            if (item == null || item.getType() == Material.AIR) return true;
        }
        return false;
    }

    /** A player links themselves; an admin (or the console) can link any player by name. */
    private OfflinePlayer linkTarget(CommandSender sender, String[] args) {
        if (args.length > 1 && sender.hasPermission("mcdashboard.admin")) return Bukkit.getOfflinePlayer(args[1]);
        return sender instanceof Player p ? p : null;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        return args.length == 1 ? DashboardCommands.SUBCOMMANDS
                : args.length == 2 && args[0].equalsIgnoreCase("developer") ? List.of("on", "off") : List.of();
    }
}
