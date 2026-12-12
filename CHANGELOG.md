# Changelog

## 1.1.0

### Minor Changes

- Actions: let a paired device run commands you list in the new `actions.yml` (save the world, warn about a restart, add to the whitelist, toggle maintenance mode) from button and switch tiles on a dashboard. Nothing runs until `actions.enabled` is true; a client only names an action and typed arguments, the paired player needs the action's permission (off for operators too until granted), and every run is rate limited and written to `audit.log`. See docs/actions.md.

### Patch Changes

- New PlaceholderAPI placeholder `%mcdashboard_paired%` (`true` or `false`): whether the player being asked about has paired a device with the app, for example to show "app connected" or "get the app" on a scoreboard such as FeatherBoard. It reads memory only, so it is safe on the main thread; it is not offered to the app. See docs/placeholders-api.md.
- An action with `output: capture` now returns what the command printed on PowerNukkitX, Velocity and BungeeCord as well as on Paper, when it runs as the console. Plain Spigot and actions that run as the player still only report that the command was sent.
- Fixed the plugin's own chat text on Spigot and Paper: `/mcdashboard`, the pairing code and the other messages showed their internal names (such as `command.link.self`) instead of their text, because Bukkit's YAML reader split the message keys at the dots. The configuration files are now read exactly as written, which also fixes permission nodes used as keys in `security.min-interval-permissions`.
- Tiles can open a detail dialog: `detail: auto` shows a large history chart of the tile's value, and `detail: { title, items }` opens a dialog with tiles of its own (charts, numbers, action buttons). Players only get the tiles they may read or run, and nothing changes for dashboards without `detail`. See docs/dashboards.md. `detail: some-dashboard` fills the dialog from another dashboard file, and the tiles of a detail count toward the dashboard's tile limit.

## 1.0.1

### Patch Changes

- db0fc0e: End-to-end smoke tests now cover every platform: `scripts/nukkit-smoke-test.sh` runs `MCDashboard-Nukkit.jar` on a real
  PowerNukkitX in Docker (with the PlaceholderAPI for PowerNukkitX) and checks the API and the plugin's own placeholders;
  `scripts/proxy-smoke-test.sh` additionally checks the Paper backend's own API, not just the proxies federating it. Both
  run in CI on changes to the scripts and nightly ([.github/workflows/e2e.yml](.github/workflows/e2e.yml)).
- db0fc0e: The plugin now asks GitHub once a day whether a newer release exists and names it in the log and in `/mcdashboard about`
  for admins. Switch it off with `update-check.enabled: false`; the check makes no request then and sends nothing beyond a
  plain GitHub API call with the plugin version.
- ad60a77: Localisation of the plugin's own chat text in the five app languages (`en`, `nl`, `fr`, `de`, `es`). `/mcdashboard`, the pairing and QR messages and the "a device was linked" notice now follow each player's client language; `messages.language` (`auto` by default) can force one. The wording lives in editable `plugins/MCDashboard/locale/<language>.yml` files, written on the first start with the bundled text as the per-key fallback.
- 57d8a6f: Push notifications for licensed servers (docs/push.md). A paired device can ask the server to watch threshold alerts (`PUT /v1/devices/self/push`); when one fires the plugin sends it, end-to-end encrypted, through the portal to the phone, also while the app is closed. The `push` feature in `/v1/info` is advertised only for a licensed server, so older apps and unlicensed servers see no change. New option `push.enabled` (default `true`); bindings live in `push.json`, `devices.json` keeps its format.
