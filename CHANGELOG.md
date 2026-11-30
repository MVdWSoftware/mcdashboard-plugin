# Changelog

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
