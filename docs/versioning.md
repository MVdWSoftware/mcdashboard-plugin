# Versioning and compatibility

The app and the plugin are released separately, so every change must work across versions. The rules:

- **`protocol`** in `/v1/info` is the API's major version. It is bumped only for a change that would break an older app. An app that
  does not know a higher value asks its player to update. A missing value counts as 1.
- **`features`** in `/v1/info` lists the optional capabilities of this plugin (`presets`, `history-points`, `upload`, and when on, `tls`, `background`, `client-verification`, `player-names`, `push`, `actions`). An
  addition is a new feature, not a new protocol version. The app gates what needs the plugin on this list and keeps working without
  it, so a new app works with an old plugin. An old app ignores features it does not know, so an old app works with a new plugin.
- **The client's version** is in every request's `User-Agent` (`MCDashboard/x.y.z (android|ios)`). The plugin refuses apps below its
  minimum with `426` and publishes the minimum as `minClientVersion`; the app also reads it from `/v1/info` and asks for an update
  before connecting.
- **Forcing an update.** A plugin release that needs a newer app sets `ClientPolicy.BUILT_IN_MIN_CLIENT` to that app version. Owners
  can raise it further with `security.min-client-version`, never lower it. The plugin never forces a plugin update: an older plugin
  just lacks features, and the app degrades. It only reports in the log and to admins in `/mcdashboard about` that a newer
  release exists (`update-check`, which the owner can switch off).
- **A plugin release is a `vX.Y.Z` tag.** `plugin.yml`, `nukkit/plugin.yml`, `velocity-plugin.json` and `bungee.yml` carry
  `${project.version}`, so the version in the poms is what a running plugin reports; the tag only points at the commit and
  must match the poms, which `.github/workflows/release.yml` checks before it publishes the jars.
- **Proxies.** A proxy is a separate release that only routes what it knows. It reports the features it can carry (in the
  tunnel's `ready`, or over plain HTTP in `X-MCDashboard-Proxy-Features`), and `/v1/info` publishes only the intersection with
  the plugin's list; a proxy that reports nothing carries no optional features. The tunnel protocol is separate from the API
  protocol, and unknown tunnel frames are ignored, so a newer plugin keeps working through an older proxy.

New response fields are additive and optional; a field is never removed or given a new meaning within a `protocol`.
Code: `ApiContext.PROTOCOL` and `FEATURES`, `ClientPolicy`, `ProxyLink` and `TunnelClient.PROTOCOL`, and in the app
`checkCompatibility`, `hasFeature` (`packages/protocol`).

## Which release added what

| Feature (`/v1/info` `features`) | Plugin | App | MCDashboard-proxy |
|---|---|---|---|
| `push` | 1.0.1 | 1.0.1 | 1.0.1 |
| `actions`: button and switch tiles, [actions.md](actions.md) | 1.1.0 | 1.1.0 | 1.1.0 |
| Tap for more (`detail` on a tile, [dashboards.md](dashboards.md#tap-for-more-detail)) | 1.1.0 | 1.1.0 | not needed (part of the dashboard) |
| Output capture on Paper, PowerNukkitX, Velocity and BungeeCord | 1.1.0 | 1.1.0 | not needed |
| Watch cards (Apple Watch, Wear OS) | not needed | 1.1.0 | not needed |

Older releases than the one listed simply lack the feature; nothing else changes (see the rules above).
