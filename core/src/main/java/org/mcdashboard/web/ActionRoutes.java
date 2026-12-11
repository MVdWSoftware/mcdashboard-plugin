/*
 * Copyright (c) 2026 MVdW-Software
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package org.mcdashboard.web;

import com.sun.net.httpserver.HttpExchange;
import org.mcdashboard.action.ActionDefinition;
import org.mcdashboard.action.ActionService;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import static org.mcdashboard.web.Exchanges.body;
import static org.mcdashboard.web.Exchanges.error;
import static org.mcdashboard.web.Exchanges.languages;
import static org.mcdashboard.web.Exchanges.respond;

/**
 * {@code /v1/actions}: the actions the paired player may run, and running one. Only a paired device may use it: a typed
 * player name ({@code security.allow-player-names}) is not an identity and never runs a command.
 */
final class ActionRoutes {
    /** The path of the list and the prefix of one action. */
    static final String PATH = "/v1/actions";
    private static final Pattern REQUEST_ID = Pattern.compile("[A-Za-z0-9_-]{8,64}");
    private static final Pattern TOKEN = Pattern.compile("[A-Za-z0-9_-]{16,64}");
    private static final String PREPARE = "/prepare";

    private final ActionService actions;
    private final String defaultLanguage;

    ActionRoutes(ActionService actions, String defaultLanguage) {
        this.actions = actions;
        this.defaultLanguage = defaultLanguage;
    }

    /** Whether there is any action; the feature is not advertised, and the routes answer 404, otherwise. */
    boolean available() {
        return actions.available();
    }

    /** The service, for the dashboard routes that decide which action tiles a player sees. */
    ActionService service() {
        return actions;
    }

    /** Handles one request of an authenticated device; {@code path} is {@code /v1/actions} or {@code /v1/actions/{id}}. */
    void handle(HttpExchange ex, String path, String deviceId, String player) throws IOException {
        if (!actions.available()) {
            error(ex, 404, "not found");
            return;
        }
        String method = ex.getRequestMethod();
        if (path.equals(PATH)) {
            if (!method.equals("GET")) {
                error(ex, 405, "method not allowed");
                return;
            }
            list(ex, player);
            return;
        }
        String rest = path.substring(PATH.length() + 1);
        if (!method.equals("POST")) {
            error(ex, 405, "method not allowed");
            return;
        }
        boolean prepare = rest.endsWith(PREPARE);
        run(ex, prepare ? rest.substring(0, rest.length() - PREPARE.length()) : rest, deviceId, player, prepare);
    }

    private void list(HttpExchange ex, String player) throws IOException {
        List<String> preferred = languages(ex);
        List<Object> list = new ArrayList<>();
        for (ActionDefinition d : actions.visible(player)) {
            Map<String, Object> m = d.toJson(preferred, defaultLanguage);
            long left = actions.cooldownLeft(d.id());
            if (left > 0) m.put("cooldownLeftMs", left);
            list.add(m);
        }
        ex.getResponseHeaders().set("Cache-Control", "no-store");
        Exchanges.varyLanguage(ex);
        respond(ex, 200, Map.of("actions", list));
    }

    private void run(HttpExchange ex, String id, String deviceId, String player, boolean prepare) throws IOException {
        Map<String, Object> in = body(ex);
        Object args = in.get("args");
        if (args != null && !(args instanceof Map<?, ?>)) throw new BadRequest("args must be an object");
        Object state = in.get("state");
        Object requestId = in.get("requestId");
        if (requestId != null && !REQUEST_ID.matcher(requestId.toString()).matches()) {
            throw new BadRequest("requestId must be 8 to 64 letters, digits, - or _");
        }
        Object token = in.get("token");
        if (token != null && !TOKEN.matcher(token.toString()).matches()) throw new BadRequest("token is not valid");
        Map<String, Object> values = new LinkedHashMap<>();
        if (args instanceof Map<?, ?> map) for (Map.Entry<?, ?> e : map.entrySet()) values.put(String.valueOf(e.getKey()), e.getValue());
        ActionService.Request request = new ActionService.Request(deviceId, player, id, values, state == null ? null : state.toString(),
                requestId == null ? null : requestId.toString(), token == null ? null : token.toString());
        ActionService.Outcome out = prepare ? actions.prepare(request) : actions.run(request);
        ex.getResponseHeaders().set("Cache-Control", "no-store");
        if (out.status() == 429 && out.body().get("cooldownMs") instanceof Long ms) {
            ex.getResponseHeaders().set("Retry-After", String.valueOf(Math.max(1, (ms + 999) / 1000)));
        }
        respond(ex, out.status(), out.body());
    }
}
