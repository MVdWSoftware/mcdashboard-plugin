/*
 * Copyright (c) 2026 MVdW-Software
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package org.mcdashboard.action;

import org.mcdashboard.auth.PermissionCache;
import org.mcdashboard.auth.RateLimiter;
import org.mcdashboard.platform.CommandResult;
import org.mcdashboard.platform.Platform;

import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Runs the actions of {@code actions.yml} for paired devices. It decides who may run what (the paired player's
 * permission), validates the arguments, enforces the cooldown and the per-device rate, runs the command through the
 * {@link Platform} and writes the audit log. A request never contains a command, only an action id and argument values.
 */
public final class ActionService {
    /** How long a run may take before the caller is told the server did not answer. */
    static final long WAIT_MS = 5_000;
    /** How long a request id is remembered, so a retried request runs the action only once. */
    static final long REPLAY_MS = 60_000;
    /** How long the player has to press the button after the app asked the server to prepare the run. */
    static final long CONFIRM_MS = 30_000;
    /** The most unused confirmations one device may hold, so a client cannot fill the server's memory. */
    static final int MAX_CONFIRMATIONS = 20;
    private static final int MAX_REPLAYS = 2_000;

    /**
     * One request to run an action.
     *
     * @param deviceId   The paired device.
     * @param playerUuid The player the device is paired to.
     * @param actionId   The action to run.
     * @param args       The argument values the client sent.
     * @param state      For a switch {@code on} or {@code off}; null for a plain action.
     * @param requestId  A client-chosen id that makes a retry safe; null when the client sent none.
     * @param token      The confirmation token from {@link #prepare}, for an action that asks the player first; null otherwise.
     */
    public record Request(String deviceId, String playerUuid, String actionId, Map<String, Object> args, String state, String requestId,
                          String token) {
        /**
         * A request without a confirmation token.
         *
         * @param deviceId   The paired device.
         * @param playerUuid The player the device is paired to.
         * @param actionId   The action to run.
         * @param args       The argument values the client sent.
         * @param state      For a switch {@code on} or {@code off}; null for a plain action.
         * @param requestId  A client-chosen id that makes a retry safe; null when the client sent none.
         */
        public Request(String deviceId, String playerUuid, String actionId, Map<String, Object> args, String state, String requestId) {
            this(deviceId, playerUuid, actionId, args, state, requestId, null);
        }
    }

    private record Confirmation(String deviceId, String actionId, String fingerprint, long expires) {
    }

    /**
     * The answer to a request.
     *
     * @param status The HTTP status.
     * @param body   The JSON body.
     */
    public record Outcome(int status, Map<String, Object> body) {
    }

    private record Replay(Outcome outcome, long expires) {
    }

    private final Map<String, ActionDefinition> definitions = new LinkedHashMap<>();
    private final PermissionCache permissions;
    private final Platform platform;
    private final AuditLog audit;
    private final Clock clock;
    private final RateLimiter limiter;
    private final long waitMs;
    private final Map<String, Long> cooldownUntil = new ConcurrentHashMap<>();
    private final Map<String, Replay> replays = new ConcurrentHashMap<>();
    private final Map<String, Confirmation> confirmations = new ConcurrentHashMap<>();
    private final java.security.SecureRandom random = new java.security.SecureRandom();

    /**
     * Creates the service.
     *
     * @param actions     The valid actions.
     * @param permissions The permissions the paired players held at their last snapshot.
     * @param platform    Where commands run.
     * @param audit       The audit log.
     * @param clock       The clock for cooldowns.
     * @param perMinute   How many runs one device may start per minute.
     */
    public ActionService(List<ActionDefinition> actions, PermissionCache permissions, Platform platform, AuditLog audit, Clock clock, int perMinute) {
        this(actions, permissions, platform, audit, clock, perMinute, WAIT_MS);
    }

    /**
     * Creates the service with its own wait for the server; for tests that must not wait five seconds.
     *
     * @param actions     The valid actions.
     * @param permissions The permissions the paired players held at their last snapshot.
     * @param platform    Where commands run.
     * @param audit       The audit log.
     * @param clock       The clock for cooldowns.
     * @param perMinute   How many runs one device may start per minute.
     * @param waitMs      How long a run may take before the caller is told the server did not answer.
     */
    ActionService(List<ActionDefinition> actions, PermissionCache permissions, Platform platform, AuditLog audit, Clock clock, int perMinute,
                  long waitMs) {
        this.waitMs = waitMs;
        for (ActionDefinition d : actions) definitions.put(d.id(), d);
        this.permissions = permissions;
        this.platform = platform;
        this.audit = audit;
        this.clock = clock;
        this.limiter = new RateLimiter(clock, Math.max(1, perMinute), 60_000);
    }

    /**
     * Whether there is anything to offer: the {@code actions} feature is only advertised then.
     *
     * @return True when at least one action is defined.
     */
    public boolean available() {
        return !definitions.isEmpty();
    }

    /**
     * Every permission node of the actions, so the platform keeps the players' snapshots of them.
     *
     * @return The nodes.
     */
    public List<String> permissionNodes() {
        return definitions.values().stream().map(ActionDefinition::permission).distinct().toList();
    }

    /**
     * The actions a player may run, in file order.
     *
     * @param playerUuid The paired player; null (not paired) sees none.
     * @return The actions.
     */
    public List<ActionDefinition> visible(String playerUuid) {
        if (playerUuid == null) return List.of();
        List<ActionDefinition> out = new ArrayList<>();
        for (ActionDefinition d : definitions.values()) if (permissions.has(playerUuid, d.permission())) out.add(d);
        return out;
    }

    /**
     * The action when the player may run it.
     *
     * @param id         The action id.
     * @param playerUuid The paired player, or null.
     * @return The action, or empty when it does not exist or the player lacks its permission (the two look the same to a client).
     */
    public Optional<ActionDefinition> find(String id, String playerUuid) {
        ActionDefinition d = definitions.get(id);
        return d != null && playerUuid != null && permissions.has(playerUuid, d.permission()) ? Optional.of(d) : Optional.empty();
    }

    /**
     * The milliseconds left of an action's cooldown.
     *
     * @param id The action id.
     * @return The time left, 0 when it can run.
     */
    public long cooldownLeft(String id) {
        Long until = cooldownUntil.get(id);
        return until == null ? 0 : Math.max(0, until - clock.millis());
    }

    /**
     * Runs an action. Blocks the calling (HTTP worker) thread for at most {@link #WAIT_MS} while the server's main thread
     * runs the command.
     *
     * @param r The request.
     * @return The answer; the body never contains the command.
     */
    public Outcome run(Request r) {
        Optional<ActionDefinition> found = find(r.actionId(), r.playerUuid());
        if (found.isEmpty()) return error(404, "unknown action");
        ActionDefinition action = found.get();
        String replayKey = r.requestId() == null ? null : r.deviceId() + "|" + r.actionId() + "|" + r.requestId();
        if (replayKey != null) {
            Replay earlier = replays.get(replayKey);
            if (earlier != null && earlier.expires() > clock.millis()) return earlier.outcome();
        }
        if (!limiter.allow(r.deviceId())) return error(429, "too many actions, try again in a minute");
        Map<String, String> values = new LinkedHashMap<>();
        boolean on;
        try {
            on = validate(action, r, values);
        } catch (IllegalArgumentException e) {
            return error(422, e.getMessage());
        }
        if (action.confirm() != ActionDefinition.Confirm.NONE) {
            Outcome refused = checkConfirmation(action, r, values, on);
            if (refused != null) return refused;
        }
        long left = claimCooldown(action);
        if (left > 0) {
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("error", "this action is cooling down");
            body.put("cooldownMs", left);
            return new Outcome(429, body);
        }
        Outcome outcome = execute(action, r, values, on);
        if (replayKey != null && outcome.status() != 504) remember(replayKey, outcome);
        return outcome;
    }

    /**
     * Fills {@code values} from the request, checking each against its argument type.
     *
     * @return For a switch whether it is switched on; false for a plain action.
     * @throws IllegalArgumentException When a value or the state is missing or not valid.
     */
    private static boolean validate(ActionDefinition action, Request r, Map<String, String> values) {
        for (ActionArg a : action.args().values()) values.put(a.name(), a.resolve(r.args() == null ? null : r.args().get(a.name())));
        if (!action.toggle()) return false;
        if (!"on".equals(r.state()) && !"off".equals(r.state())) throw new IllegalArgumentException("state must be on or off");
        return "on".equals(r.state());
    }

    /**
     * The first step of an action that asks the player first ({@code confirm} is {@code true} or {@code hold}): the app shows
     * its question, and once the player agrees it asks the server to prepare exactly this run. The server validates the values
     * and answers with a single-use token that is only good for this device, this action and these values, for 30 seconds.
     * The run then has to present it, so a run cannot skip the question, be replayed from a captured request or carry other
     * values than the ones the player saw. It does not protect against someone who holds the device's own token.
     *
     * @param r The request to prepare; its {@code token} is ignored.
     * @return {@code 200} with the token and its lifetime, or the reason the run would be refused ({@code 404}, {@code 422}, {@code 429}).
     */
    public Outcome prepare(Request r) {
        Optional<ActionDefinition> found = find(r.actionId(), r.playerUuid());
        if (found.isEmpty()) return error(404, "unknown action");
        ActionDefinition action = found.get();
        Map<String, String> values = new LinkedHashMap<>();
        boolean on;
        try {
            on = validate(action, r, values);
        } catch (IllegalArgumentException e) {
            return error(422, e.getMessage());
        }
        Map<String, Object> body = new LinkedHashMap<>();
        if (action.confirm() == ActionDefinition.Confirm.NONE) {
            body.put("required", false);
            return new Outcome(200, body);
        }
        long left = cooldownLeft(action.id());
        if (left > 0) {
            body.put("error", "this action is cooling down");
            body.put("cooldownMs", left);
            return new Outcome(429, body);
        }
        long now = clock.millis();
        confirmations.entrySet().removeIf(e -> e.getValue().expires() <= now);
        long mine = confirmations.values().stream().filter(c -> c.deviceId().equals(r.deviceId())).count();
        if (mine >= MAX_CONFIRMATIONS) return error(429, "too many unconfirmed actions, try again in a moment");
        byte[] raw = new byte[18];
        random.nextBytes(raw);
        String token = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(raw);
        confirmations.put(token, new Confirmation(r.deviceId(), action.id(), fingerprint(action, values, on), now + CONFIRM_MS));
        body.put("required", true);
        body.put("token", token);
        body.put("expiresInMs", CONFIRM_MS);
        return new Outcome(200, body);
    }

    /** Null when the run may go on: the token is the one prepared for this device, action and these values, and is used up. */
    private Outcome checkConfirmation(ActionDefinition action, Request r, Map<String, String> values, boolean on) {
        if (r.token() == null) {
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("error", "this action must be confirmed first");
            body.put("code", "confirm-required");
            return new Outcome(428, body);
        }
        Confirmation c = confirmations.remove(r.token()); // single use, also when it turns out not to match
        if (c == null || c.expires() <= clock.millis() || !c.deviceId().equals(r.deviceId()) || !c.actionId().equals(action.id())
                || !java.security.MessageDigest.isEqual(c.fingerprint().getBytes(java.nio.charset.StandardCharsets.UTF_8),
                fingerprint(action, values, on).getBytes(java.nio.charset.StandardCharsets.UTF_8))) {
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("error", "the confirmation is not valid any more, confirm again");
            body.put("code", "confirm-invalid");
            return new Outcome(403, body);
        }
        return null;
    }

    /** What a confirmation is bound to: the action, whether a switch goes on or off, and every validated value. */
    private static String fingerprint(ActionDefinition action, Map<String, String> values, boolean on) {
        StringBuilder sb = new StringBuilder(action.id()).append('|').append(action.toggle() ? (on ? "on" : "off") : "-");
        for (Map.Entry<String, String> e : values.entrySet()) {
            sb.append('|').append(e.getKey().length()).append(':').append(e.getKey()).append('=').append(e.getValue().length()).append(':').append(e.getValue());
        }
        return sb.toString();
    }

    private Outcome execute(ActionDefinition action, Request r, Map<String, String> values, boolean on) {
        String command = action.render(values, on);
        CommandResult result;
        try {
            result = platform.runCommand(command, action.asPlayer() ? r.playerUuid() : null, action.capture())
                    .get(waitMs, TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            record(action, r, values, "timeout", false);
            return error(504, "the server did not run the action in time");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return error(500, "interrupted");
        } catch (ExecutionException | RuntimeException e) {
            cooldownUntil.remove(action.id());
            record(action, r, values, "failed", false);
            return error(500, "the action could not be run");
        }
        record(action, r, values, result.ran() ? "ok" : result.error(), result.ran());
        if (!result.ran()) {
            cooldownUntil.remove(action.id()); // nothing happened, so nobody has to wait
            return error(409, result.error() == null ? "the server did not run the action" : result.error());
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("ok", true);
        body.put("action", action.id());
        if (action.toggle()) body.put("state", on ? "on" : "off");
        body.put("captured", result.captured());
        body.put("output", result.output());
        if (action.cooldownMs() > 0) body.put("cooldownMs", action.cooldownMs());
        return new Outcome(200, body);
    }

    /** Starts the cooldown, or returns what is left of the running one; atomic, so two simultaneous runs cannot both pass. */
    private long claimCooldown(ActionDefinition action) {
        if (action.cooldownMs() <= 0) return 0;
        long now = clock.millis();
        long[] left = {0};
        cooldownUntil.compute(action.id(), (k, until) -> {
            if (until != null && until > now) {
                left[0] = until - now;
                return until;
            }
            return now + action.cooldownMs();
        });
        return left[0];
    }

    private void record(ActionDefinition action, Request r, Map<String, String> values, String result, boolean ok) {
        Map<String, Object> entry = new LinkedHashMap<>();
        entry.put("device", r.deviceId());
        entry.put("player", r.playerUuid());
        entry.put("action", action.id());
        if (!values.isEmpty()) entry.put("args", values);
        if (action.toggle()) entry.put("state", r.state());
        if (action.danger()) entry.put("danger", true);
        entry.put("ok", ok);
        if (!"ok".equals(result)) entry.put("result", result);
        audit.record(entry);
    }

    private void remember(String key, Outcome outcome) {
        long now = clock.millis();
        if (replays.size() >= MAX_REPLAYS) replays.entrySet().removeIf(e -> e.getValue().expires() <= now);
        if (replays.size() < MAX_REPLAYS) replays.put(key, new Replay(outcome, now + REPLAY_MS));
    }

    private static Outcome error(int status, String message) {
        return new Outcome(status, Map.of("error", message));
    }
}
