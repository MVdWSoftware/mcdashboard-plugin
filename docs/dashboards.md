# Preset dashboards (for server owners)

Besides the placeholders you allow (`placeholders.yml`), you can offer ready-made dashboards: one YAML file per
dashboard in `plugins/MCDashboard/dashboards/`. Players pick between the presets you offer them and can also build their
own dashboard in the app.

```yaml
# plugins/MCDashboard/dashboards/server.yml
name: Server
description: Performance and players
order: 20                                   # optional; lower comes first
background: stone                           # optional; a subtle pattern behind the dashboard (see below)
items:
  # widget: gauge is the half circle; its maximum comes from `max-from` in placeholders.yml
  - { placeholder: online, widget: gauge, title: Players, column: 0, row: 0, width: 2, height: 2 }
  - { placeholder: tps, widget: gauge, title: TPS, column: 2, row: 0, width: 2, height: 2 }
  - { placeholder: tps, widget: area, title: TPS history, column: 0, row: 2, width: 4, height: 3 }
```

- **Who sees a preset.** The permission is derived from the file name: `admin.yml` needs
  `mcdashboard.dashboard.admin`, `server.yml` needs `mcdashboard.dashboard.server`. Grant it with your permissions
  plugin, for example `/lp group staff permission set mcdashboard.dashboard.admin true`. The bundled `player.yml`
  is granted to everyone (it is also the one dashboard a caller can open before pairing) and `server.yml` to operators;
  any dashboard you add is off until you grant its permission.
  Items a player may not read are left out, and a preset with nothing left to show is not offered at all.
- **The permission is not only cosmetic.** A placeholder can carry its own `permission:` in `placeholders.yml`; the API then
  refuses it (403) for everyone without it, on every route. A dashboard
  permission only decides what is offered; use placeholder permissions for data that must stay private.
- **Permissions refresh** on join, on quit and every 5 seconds for online players. An offline player keeps what they had
  when they left, until they join again.
- **Widgets** are the app's widget ids: `text`, `ticker`, `image`, `number`, `countdown`, `stat` (value with its trend),
  `progress`, `list`, `heads`, `leaderboard`, `status`, `gauge` (half circle), `ring`, `line`, `area`, `stacked`
  (several series summed), `heatmap` (day by hour), `bar`, `pie`, `sky`. Every widget, style, accent and background is
  free; the limits are on counts, history and player features, not on visualisations. `stat`, `line`, `area`, `stacked`
  and `heatmap` need history for the placeholder: `history:` in `placeholders.yml` or `history.include` in `config.yml`
  ([history.md](history.md)). The grid has 4 columns.
- **The layout is checked.** A tile that reaches past the fourth column, or two tiles on the same cells, are reported in the
  console when the dashboard loads (`dashboards/<file>.yml: tiles 1 and 2 overlap at column 2, row 1.`). The dashboard is
  still served, so one mistake does not hide the rest; fix the file and the next read has no warning. A developer upload
  with such a layout is refused with `400` and the same sentence.
- **Maximum from another placeholder.** `max-from: max-players` on `online` makes gauges and rings show players online out
  of the real maximum, even when it changes.
- Presets are created from the defaults only on the first start; delete a file to remove a preset.
- The files are read on every request, so an edit to an existing dashboard is there on the next open or pull-to-refresh.
  A **new or renamed** file needs one restart (or any dashboard upload from the app) before its permission is watched;
  granting that node to an online player is picked up within five seconds.

The app shows the presets as tabs, plus "My dashboard". Editing a preset first copies it into "My dashboard"; the preset
itself never changes.

## Developer mode (build a dashboard in the app)

Creating YAML by hand is not for everyone. A server owner can turn on developer mode for the server; players who also
hold `mcdashboard.developer` then get an upload button on "My dashboard" in the app. They build the dashboard with the
normal tile editor and upload it; the server writes the YAML for them.

1. Turn developer mode on, either in `config.yml` (restart) or at runtime (the choice is stored in
   `plugins/MCDashboard/developer.yml`):

   ```yaml
   developer:
     enabled: true
   ```

   ```
   /mcdashboard developer on
   ```

   The command writes `plugins/MCDashboard/developer.yml`, which overrides the `config.yml` value until you delete it.

2. Give the player the permission. It is off by default; operators do not get it automatically:

   ```
   /lp user Steve permission set mcdashboard.developer true
   ```

   Everyone with that permission may upload while developer mode is on; there is no per-player allow list.

3. In the app, open the server, choose "My dashboard", add tiles, then press the upload button and give the dashboard
   a name. The app shows the button only when the server allows uploads and the player has the permission. The upload
   itself also needs a licensed server or the full app, the same rule as home-screen widgets.

The server writes `plugins/MCDashboard/dashboards/dev-<player>.yml` (the file name is `dev-` plus a short prefix of the
player's UUID); uploading again replaces that file, so every developer has one dashboard. The file gets the normal
derived permission, `mcdashboard.dashboard.dev-<player>`, which is automatically granted to `mcdashboard.developer`.
That is why only developers see it: an uploaded dashboard is a draft, not a public preset. To offer it to someone
else, grant that derived permission, or rename the file and grant the new one (for example `admin.yml` ->
`mcdashboard.dashboard.admin`). Turning developer mode off stops new uploads; the dashboard stays available to the
players who hold its permission.

Caps: with `limits.max-tiles` or `limits.max-dashboards` set ([configuration.md](configuration.md#limits)) an upload with more
tiles than allowed, or one that would add a dashboard above the cap, is rejected with `422` and the code `tiles-limit` or
`dashboards-limit`; replacing the developer's own dashboard never adds one. The same caps also limit what the app shows of your
preset dashboards, whatever licence or App unlock a player has.

## Languages

The app is available in English, Dutch, French, German and Spanish and sends its UI language to the plugin as
`Accept-Language`. Translate a dashboard by replacing a text with a language map; leave it a plain string to show the
same text everywhere:

```yaml
# English, Dutch, French, German and Spanish are supported; regions such as nl-BE are ignored.
name:
  en: Server
  nl: Server
  fr: Serveur
  de: Server
  es: Servidor
description:
  en: Performance and players
  nl: Prestaties en spelers
items:
  - { placeholder: online, widget: gauge, title: { en: Players, nl: Spelers, fr: Joueurs, de: Spieler, es: Jugadores }, column: 0, row: 0, width: 2, height: 2 }
```

Set the language used when the app asks for one this dashboard does not provide in `config.yml` (it is also what older
apps and non-localised dashboards get):

```yaml
server:
  default-language: en   # en, nl, fr, de or es
```

Resolution order for every `name`, `description` and item `title`: the app's language, then `server.default-language`,
then the first language the dashboard provides. A text that is a plain string wins over the last step and is not
translated. The server reports `defaultLanguage` and every `languages` it publishes, so the app can tell what is
available. Nothing needs to change in `plugin.yml`: the languages live with the dashboard content, not in the plugin
descriptor.

## Icons and tile options

Every item can have an `icon` and `options`; both are optional and an older app ignores them.

```yaml
items:
  - placeholder: tps
    widget: number
    title: TPS
    icon: fa6-solid:gauge-high
    options:
      decimals: 1
      thresholds:                       # checked in order; the first match colours the value
        - { when: below, value: 15, color: red }
        - { when: below, value: 18, color: orange }
  - { placeholder: player-health, widget: progress, icon: game-icons:health-normal, options: { style: hearts }, column: 0, row: 1, width: 2, height: 1 }
```

- `icon` is `pack:name`. The app bundles Font Awesome Free (`fa6-solid`, `fa6-regular`, `fa6-brands`), Game Icons
  (`game-icons`), Pixelarticons (`pixelarticons`), Ionicons (`ion`) and Material Design Icons (`mdi`); browse names
  on [icon-sets.iconify.design](https://icon-sets.iconify.design/). An icon the app does not have is simply not drawn.
- `options`:
  - `style`: the progress widget's look: `bar` (default), `segments`, `battery`, `bullet` (with `target`), `hearts`, `hunger`,
    `armor` or `xp`; `count` sets the number of icons or segments (1-20); `hideValue: true` drops the number, so e.g. a
    health bar shows only the hearts.
  - `color` and `thresholds`: `accent`, `green`, `yellow`, `orange`, `red`, `purple`, `cyan` or `muted`. They follow the
    player's style, so there are no hex colours.
  - Number format: `decimals` (0-4), `compact` (`false` shows `1,234` instead of `1.2k`), `unit` (empty hides it),
    `prefix`, `unitSize` (`s` small by default, `m`, `l`) and `unitColor` (a named colour, `muted` by default). The unit
    is drawn next to the value, also for text placeholders, so `unit: MB` gives `567 MB`.
  - Layout: `hideTitle`, `align` (`start`, `center`, `end`), `size` (`s`, `m`, `l`), `card` (`default`, `accent`, `plain`).
  - `invertTrend: true` on a `stat` tile makes a falling value green (lag, ping).
  - Images: `fit` (`contain` default, `cover` edge to edge and cropped, `fill`, `none`), `position` (`center`, `top`, `bottom`:
    what stays visible when `cover` crops) and `smoothing` (`auto`, `pixelated`, `smooth`). With `fit: cover` the title is
    drawn over the picture unless `hideTitle` is set.
  - `padding`: `none`, `s` or `m`, the space between the card edge and the content.
  - `markerIcon`: an icon (`pack:name`, like `icon`) drawn at the value's position on a `gauge` arc, a `ring` or a `progress`
    bar, e.g. a sun on the arc of the time of day.
  - `speed`: `slow`, `normal` or `fast`, the scroll speed of the `ticker`.
  - `background`: a background behind this tile only, under its content:
    ```yaml
    options:
      background:
        color: purple          # a named colour
        gradient: cyan         # optional: fades diagonally from color (default accent) into this one
        url: https://cdn.example.com/tile.jpg   # optional, https only
        dim: 0.4               # 0-0.9, with url (default 0.4)
        blur: 0                # 0-20 pixels, with url
        fit: cover             # cover, contain or tile, with url
    ```
    It is left out entirely when nothing valid is left.

### Action tiles

*Since plugin 1.1.0 (app 1.1.0).*

`button` and `switch` tiles run an [action](actions.md) instead of showing a value:
`- { action: restart-warning, widget: button, column: 0, row: 4, width: 2, height: 1 }`. They need no `placeholder` (a `switch` can
name one to show its state). The plugin only sends them to an app that asks for them, for an action the player may run, so
an older app simply does not see these tiles. They are not available in developer uploads yet.

### Tap for more: `detail`

*Since plugin 1.1.0 (app 1.1.0).*

A tile can open a dialog when the player taps it, in the same card style, with more tiles of its own: a history chart behind a
gauge, the buttons that belong to a number.

```yaml
items:
  - placeholder: tps
    widget: gauge
    title: TPS
    detail:
      title: Performance                  # optional; the tile's own title otherwise
      items:                              # the same items as a dashboard, on their own four-column grid
        - { placeholder: tps, widget: area, column: 0, row: 0, width: 4, height: 3 }
        - { placeholder: mspt, widget: stat, column: 0, row: 3, width: 2, height: 1 }
        - { action: save-all, widget: button, column: 2, row: 3, width: 2, height: 1 }
  - { placeholder: online, widget: number, detail: auto }   # the app builds a large chart with its range
```

- `detail: auto` has no tiles: the app draws a large chart of the tile's placeholder with a range picker, the current value and its
  trend. It only does that when the placeholder is numeric and has [history](history.md); otherwise the tile is not tappable. It is
  opt-in so no existing dashboard changes.
- `detail: some-dashboard` fills the dialog with the first 12 tiles of another dashboard file (`dashboards/some-dashboard.yml`). That
  dashboard needs no permission for the player to be used this way; what counts is what its tiles let the player read or run. To keep
  it from also showing up as a tab, grant `mcdashboard.dashboard.some-dashboard` to nobody. A tile in it has no detail of its own, and a
  name that matches no dashboard leaves the tile untappable.
- Tiles in a detail count toward the app's tile limit of the dashboard (`limits.max-tiles` and the free tier's twelve), together with the
  tile that opens them: a tile that fits but whose detail does not opens a smaller dialog.
- An inline detail holds at most 12 tiles and cannot contain another detail. Its layout is checked like the dashboard's
  (`the detail of tile 1: tiles 1 and 2 overlap ...`).
- A player only gets the detail tiles they may read (placeholder permissions) and run (action permissions); a detail with nothing
  left is not offered. The app reads the detail's values only while the dialog is open.
- Action tiles in a detail only reach an app that asks for them, like on the dashboard. A tile that runs an action has no detail.
- The home-screen widgets ignore `detail`, and developer uploads cannot contain it yet.

### More widgets

Besides `number`, `gauge`, `progress`, `list`, `area` and the others, the app has: `sky` (a day/night sky; placeholder 1
is the world time as ticks 0-24000 or `HH:mm`, an optional second placeholder the weather, an optional third the biome (such as `%player_biome%`) or a fixed `biome` option
(`snowy_plains`, `desert`, ...): weather is per world, the biome decides what falls in a storm (rain, snow in snowy and frozen
biomes, nothing in deserts, badlands and savannas); `style`: `overworld`, `nether`, `end`), `ticker` (scrolling text from a text placeholder or a `LIST`, with `speed`), `countdown` (a unix timestamp, or with
`style: seconds` the seconds remaining), `heads` (a wall of player faces from a name list or a `LIST` with a `name`
column, `count` caps it) and `leaderboard` (a `LIST` as a podium and ranked rows; `value` column, `count`, `decimals`,
`compact`, `unit`, `prefix`). See [placeholders.md](placeholders.md#lists-and-leaderboards) for `LIST`.

The server drops unknown keys and bad values instead of sending them on.

## Background

`background:` sets a subtle pattern behind the dashboard: `grid`, `dirt`, `stone`, `planks`, `checker`, `cobble` or
`creeper`. The patterns are generated in the app (nothing is downloaded), drawn in mid grey at low opacity so they
read on every style and accent, and only appear behind the dashboard, never in the rest of the app. An unknown
name shows no background, so a server can use a pattern an older app does not have yet.

`background-image:` puts a picture behind the dashboard instead (it wins over `background`):

```yaml
background-image:
  url: https://cdn.example.com/spawn.jpg   # https only; the app loads it directly from there
  dim: 0.5                                 # 0-0.9: how much the dashboard colour covers it, so tiles stay readable (default 0.4)
  blur: 4                                  # 0-20 pixels (default 0)
  fit: cover                               # cover, contain or tile (default cover)
```

Host the picture somewhere that serves it over HTTPS. Every player's app fetches it from there, so that host sees their
IP addresses.

The player can override it under Settings > Dashboard background: *Server default* (the default), *None*, *Picture*
(a photo from their device or an image URL) or any pattern of their own.
