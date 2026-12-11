/*
 * Copyright (c) 2026 MVdW-Software
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package org.mcdashboard.web;

import com.sun.net.httpserver.HttpExchange;
import org.mcdashboard.action.ActionService;
import org.mcdashboard.auth.TokenService;
import org.mcdashboard.dashboard.Dashboard;
import org.mcdashboard.placeholder.PlaceholderDefinition;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

import static org.mcdashboard.web.Exchanges.body;
import static org.mcdashboard.web.Exchanges.error;
import static org.mcdashboard.web.Exchanges.languages;
import static org.mcdashboard.web.Exchanges.respond;
import static org.mcdashboard.web.Exchanges.varyLanguage;

/** The dashboards a caller may open, translated for {@code Accept-Language}, and the developer upload. */
final class DashboardRoutes {
    /** The bundled dashboard every caller may open, even before pairing. All others need their permission. */
    private static final String PUBLIC_DASHBOARD = "player";

    private final ApiContext ctx;

    DashboardRoutes(ApiContext ctx) {
        this.ctx = ctx;
    }

    /** {@code GET /v1/dashboards}. */
    void list(HttpExchange ex, String player, ActionService actions) throws IOException {
        List<String> preferred = languages(ex);
        List<Object> list = new ArrayList<>();
        for (Dashboard d : visible(player, actions)) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", d.id());
            m.put("name", d.name().resolve(preferred, ctx.defaultLanguage()));
            if (d.description() != null) m.put("description", d.description().resolve(preferred, ctx.defaultLanguage()));
            list.add(m);
        }
        ex.getResponseHeaders().set("Cache-Control", "private, max-age=10");
        varyLanguage(ex, ctx.allowPlayerNames());
        ex.getResponseHeaders().add("Vary", HttpApi.ACCEPT_HEADER);
        boolean canUpload = player != null && ctx.developerMode().getAsBoolean()
                && ctx.permissions().has(player, HttpApi.DEVELOPER_PERMISSION);
        respond(ex, 200, Map.of("dashboards", list, "canUpload", canUpload));
    }

    /** {@code GET /v1/dashboards/{id}}. */
    void one(HttpExchange ex, String id, String player, ActionService actions) throws IOException {
        Optional<Dashboard> d = visible(player, actions).stream().filter(x -> x.id().equals(id)).findFirst();
        if (d.isEmpty()) {
            error(ex, 404, "unknown dashboard");
            return;
        }
        ex.getResponseHeaders().set("Cache-Control", "private, max-age=10");
        varyLanguage(ex, ctx.allowPlayerNames());
        ex.getResponseHeaders().add("Vary", HttpApi.ACCEPT_HEADER);
        respond(ex, 200, d.get().toJson(languages(ex), ctx.defaultLanguage()));
    }

    /** {@code GET /v1/dashboard}: the first dashboard the caller may open, for apps that predate presets. */
    void first(HttpExchange ex, String player, ActionService actions) throws IOException {
        List<Dashboard> all = visible(player, actions);
        if (all.isEmpty()) {
            error(ex, 404, "no dashboard available");
            return;
        }
        varyLanguage(ex, ctx.allowPlayerNames());
        ex.getResponseHeaders().add("Vary", HttpApi.ACCEPT_HEADER);
        respond(ex, 200, all.get(0).toJson(languages(ex), ctx.defaultLanguage()));
    }

    /**
     * {@code POST /v1/dashboards}: saves the caller's dashboard as {@code dev-<player>.yml}, replacing their previous
     * upload, so a developer always has exactly one.
     */
    void upload(HttpExchange ex, Optional<TokenService.Claims> who) throws IOException {
        if (who.isEmpty()) {
            error(ex, 401, "authentication required");
            return;
        }
        String player = who.get().player();
        if (!ctx.developerMode().getAsBoolean()) {
            error(ex, 403, "developer mode is disabled");
            return;
        }
        if (!ctx.permissions().has(player, HttpApi.DEVELOPER_PERMISSION)) {
            error(ex, 403, "developer permission required");
            return;
        }
        Dashboard draft = DashboardUpload.parse(body(ex), ctx.placeholders());
        String clean = player.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
        String id = "dev-" + (clean + "000000000000").substring(0, 12);
        int maxTiles = ctx.maxTiles();
        if (maxTiles > 0 && draft.items().size() > maxTiles) {
            limit(ex, "tiles-limit", "this server allows at most " + maxTiles + " tiles per dashboard");
            return;
        }
        int maxDashboards = ctx.maxDashboards();
        if (maxDashboards > 0 && ctx.dashboards().all().stream().noneMatch(d -> d.id().equals(id))
                && ctx.dashboards().all().size() >= maxDashboards) {
            limit(ex, "dashboards-limit", "this server allows at most " + maxDashboards + " dashboards");
            return;
        }
        Dashboard saved = new Dashboard(id, draft.name(), draft.description(), 900, draft.background(), draft.backgroundImage(), draft.items());
        try {
            ctx.dashboards().save(saved, player);
        } catch (IOException e) {
            error(ex, 500, "could not save dashboard");
            return;
        }
        ctx.onDashboardsChanged().run();
        ex.getResponseHeaders().set("Cache-Control", "no-store");
        respond(ex, 200, saved.toJson(languages(ex), ctx.defaultLanguage()));
    }

    /** 422: the upload is valid but above a cap the server owner set ({@code limits.*}); the app must not offer a purchase. */
    private static void limit(HttpExchange ex, String code, String message) throws IOException {
        respond(ex, 422, Map.of("error", message, "code", code));
    }

    /**
     * The dashboards this caller may open, in order: those whose permission they hold (an uploaded {@code dev-*} one
     * also through the developer permission), with only the items they may read, and only when an item is left.
     */
    private List<Dashboard> visible(String player, ActionService actions) {
        List<Dashboard> out = new ArrayList<>();
        for (Dashboard d : ctx.dashboards().all()) {
            boolean allowed = (player == null && d.id().equals(PUBLIC_DASHBOARD))
                    || ctx.permissions().has(player, d.permission())
                    || (d.id().startsWith("dev-") && ctx.permissions().has(player, HttpApi.DEVELOPER_PERMISSION));
            if (!allowed) continue;
            Dashboard shown = readable(d, player, actions);
            if (!shown.items().isEmpty()) out.add(shown);
        }
        out.sort(Comparator.comparingInt(Dashboard::order).thenComparing(Dashboard::id));
        return out;
    }

    /**
     * A detail that names another dashboard gets that dashboard's first tiles (at most {@link Dashboard#MAX_DETAIL_ITEMS}, without
     * details of their own). The dashboard itself needs no player permission: what matters is what the tiles inside let the player
     * read or run, so an owner hides a dashboard that only serves as a detail by granting its permission to nobody.
     */
    private static Dashboard.Detail resolve(Dashboard.Detail detail, List<Dashboard> all) {
        if (detail == null || detail.ref() == null) return detail;
        return all.stream().filter(d -> d.id().equals(detail.ref())).findFirst()
                .map(d -> new Dashboard.Detail(detail.title(), false,
                        d.items().stream().limit(Dashboard.MAX_DETAIL_ITEMS).map(x -> x.withDetail(null)).toList()))
                .orElse(null);
    }

    /** A combined tile keeps the placeholders the caller may read; a tile with none left is dropped. */
    private List<Dashboard.Item> readableItems(List<Dashboard.Item> source, String player, ActionService actions) {
        List<Dashboard.Item> items = new ArrayList<>();
        for (Dashboard.Item i : source) {
            List<String> ids = new ArrayList<>();
            for (String id : i.placeholders()) {
                Optional<PlaceholderDefinition> def = ctx.placeholders().definition(id);
                if (def.isPresent() && def.get().readableBy(player, ctx.permissions())) ids.add(id);
            }
            if (i.action() != null) {
                // An action tile is kept only for a client that can draw it and a player who may run the action; a switch
                // whose state placeholder the player may not read is still a working switch, only without a state.
                if (actions != null && actions.find(i.action(), player).isPresent()) items.add(i.withPlaceholders(ids));
            } else if (!ids.isEmpty()) {
                items.add(i.withPlaceholders(ids));
            }
        }
        return items;
    }

    private Dashboard readable(Dashboard d, String player, ActionService actions) {
        List<Dashboard.Item> items = readableItems(d.items(), player, actions);
        List<Dashboard> all = items.stream().anyMatch(i -> i.detail() != null && i.detail().ref() != null) ? ctx.dashboards().all() : List.of();
        // A tile whose detail has nothing left for this player is simply not tappable.
        items = items.stream().map(i -> {
            Dashboard.Detail detail = resolve(i.detail(), all);
            if (detail == null || detail.auto()) return i.withDetail(detail);
            List<Dashboard.Item> inner = readableItems(detail.items(), player, actions);
            return i.withDetail(inner.isEmpty() ? null : new Dashboard.Detail(detail.title(), false, inner));
        }).toList();
        return new Dashboard(d.id(), d.name(), d.description(), d.order(), d.background(), d.backgroundImage(), items);
    }
}
