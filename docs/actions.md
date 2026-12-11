# Actions: buttons and switches that run commands

> **Since:** plugin 1.1.0, app 1.1.0, MCDashboard-proxy 1.1.0.

An action is a command you let a paired device run from a **button** or a **switch** on a dashboard: save the world, warn
about a restart, add somebody to the whitelist, toggle maintenance mode. Nothing runs until you turn it on and list the
action yourself.

```yaml
# config.yml
actions:
  enabled: true              # default false
  requests-per-minute: 30    # per device
```

```yaml
# plugins/MCDashboard/actions.yml
actions:
  restart-warning:
    title: { en: Restart warning, nl: Herstartwaarschuwing }
    description: Tells everybody the server restarts soon
    icon: fa6-solid:triangle-exclamation
    command: "say The server restarts in {minutes} minutes!"
    args:
      minutes: { type: int, min: 1, max: 30, default: 5 }
    confirm: true            # the app asks first; hold = press and hold
    danger: true             # red in the app, flagged in audit.log
    cooldown: 2m

  maintenance:               # a switch: on and off instead of command
    title: Maintenance mode
    state: maintenance-on    # a placeholders.yml id that is true or 1 while it is on
    on: "maintenance on"
    off: "maintenance off"
```

Show them on a dashboard (`dashboards/*.yml`):

```yaml
items:
  - { action: restart-warning, widget: button, column: 0, row: 4, width: 2, height: 1 }
  - { action: maintenance, placeholder: maintenance-on, widget: switch, column: 2, row: 4, width: 2, height: 1 }
```

An action tile needs no placeholder. A `switch` uses its `placeholder` to show whether it is on; without one it only
sends. Developer uploads from the app cannot contain action tiles yet.

## The fields of an action

| Key | Default | What it does |
|---|---|---|
| `command` | none | The command, without a leading `/`, with `{name}` for each argument. Use either `command` or `on` and `off`. |
| `on`, `off` | none | A switch: the commands for on and off. Write them as they are; YAML reads a bare `on:` as `true`, and the plugin accepts that. |
| `title`, `description`, `icon` | the id | Shown on the button; texts can be translated like a dashboard's. |
| `permission` | `mcdashboard.action.<id>` | What the paired player needs. |
| `as` | `console` | `console`, or `player` to run it as the paired player (who must be online). |
| `args` | none | The values a client may choose, see below. |
| `confirm` | `false` | `true` asks "are you sure?", `hold` makes the player press and hold. The app asks, and the server enforces it: a run needs the single-use token the app gets once the player agrees (see Safety). |
| `danger` | `false` | The app draws it red and `audit.log` flags it. |
| `cooldown` | `0` | After a run nobody can run it again for this long (`30s`, `5m`, `1h`, at most a day). It applies to the whole server. |
| `output` | `none` | `capture` returns what the command printed, where the platform can (see below). |

## Arguments

A client never sends a command, only values for the arguments you declare, and each value is checked before it goes into
the command. A value with a newline or any control character is never accepted.

| `type` | Accepts | Options |
|---|---|---|
| `int` | a whole number | `min`, `max`, `default` |
| `decimal` | a number | `min`, `max`, `default` |
| `bool` | `true` or `false` | `default` |
| `enum` | one of `values` (letters, digits and `_ . : + -`) | `values`, `default` |
| `player` | a player name (letters, digits, `.` and `_`) | `max-length` |
| `string` | text that matches `pattern` completely | `pattern` (required), `max-length` (default 64, at most 256) |

A `string` without a `pattern` is refused when the file loads, so there is no argument that takes anything. Prefer `player`,
`enum` and `int`. A `pattern` that allows spaces lets the client send several words; that is your choice to make.
Every argument must appear in the command and every `{name}` must be declared; an action that breaks this is reported in
the console and skipped, the others still work.

## Who may run what

- The paired player needs the action's permission, for example `mcdashboard.action.restart-warning`. Grant it with your
  permissions plugin (`/lp group staff permission set mcdashboard.action.restart-warning true`). On Spigot and Paper the
  nodes are registered as **off for everyone, operators included**, until you grant them.
- Only a **paired device** can run an action. A typed player name (`security.allow-player-names`) never can.
- An action the player may not run does not exist for them: it is left out of the list and `404` answers a run.
- Permissions refresh on join, on quit and every 5 seconds, like the dashboards'.
- The console warns when an action runs `stop`, `restart`, `op`, `deop`, `reload`, `lp` or similar. They are allowed; grant their
  permission to people you trust with the whole server.

## Safety

- Every run is checked, rate limited per device (`actions.requests-per-minute`) and written to `plugins/MCDashboard/audit.log`
  as one JSON line: time, device, player, action, arguments, whether it worked. The file rolls to `audit.log.1` at 5 MB.
- An action with `confirm` cannot be run by simply sending the request. After the player agrees, the app asks the server to prepare that
  exact run (`POST /v1/actions/{id}/prepare`) and gets a token that is good once, for 30 seconds, for this device and exactly these
  values; the run has to carry it (`428` without one, `403` for a wrong or used one). So a run cannot skip the question, be
  replayed from a captured request or carry other values than the player confirmed. It does not protect against someone who holds the
  device's own access token; revoke such a device with `/mcdashboard revoke`.
- A retry is safe: the app sends a `requestId`, and the same one within 60 seconds returns the first answer and runs nothing.
- A run waits at most 5 seconds for the server's main thread; after that the app is told `504`.
- Through a [proxy or tunnel](reverse-proxy.md) actions are only offered when that proxy reports that it carries them.
  MCDashboard-proxy 1.1.0 and later does: it routes `GET /v1/actions` and `POST /v1/actions/{id}` without caching them, forwards the app's
  `X-MCDashboard-Accept` header and caches dashboards with and without action tiles apart. Behind an older proxy a server shows no actions.
- The `actions` feature is only in `/v1/info` when the switch is on and at least one action is valid.

## Output capture and other platforms

`output: capture` returns what the command printed, as plain text without colour codes (at most 50 lines of 500 characters). It
works when the action runs as the console on **Paper** (1.20 and later), **PowerNukkitX**, **Velocity** and **BungeeCord**; on the
proxies an action runs a proxy command such as `glist`, `alert` or `send`. Two cases only report that the command was sent:
**plain Spigot** (it has no way to read a command's feedback) and `as: player` (what a command says to a player goes to that
player, not to the plugin). The app shows output only when the answer says `captured: true`. A few commands answer a moment
after they ran; the plugin waits a fraction of a second for them.

The API is described in [openapi.yaml](../openapi.yaml) (`/actions`).
