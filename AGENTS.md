# AGENTS.md

- **No runtime dependencies.** spigot-api, PlaceholderAPI, velocity-api and bungeecord-api are `provided`; JDK only otherwise (two exceptions: `velocity/` shades SnakeYAML relocated to `org/mcdashboard/libs/`, because Velocity has no YAML library for plugins, and `spigot/`, `bungee/` and `velocity/` shade bStats relocated to `org/mcdashboard/lib/bstats` for anonymous usage metrics; Nukkit has no bStats adapter). CI fails if the
  jar contains anything but `org/mcdashboard`. JDBC drivers are never shaded (`history/JdbcConnector`).
- **The PowerNukkitX API is vendored.** `repo.powernukkitx.org` has been offline since 2026-11-25 and was the only place
  `org.powernukkitx:server:3.0.6` and its PlaceholderAPI were published, so `nukkit/` resolves them from the `file://`
  repository in `third-party/maven-repo` (origin, SHA-256 hashes and licence notes in its README). Keep the `*:*`
  exclusion on the server dependency: its published pom still names snapshot artifacts from that offline repository.
  If upstream comes back, point the `<url>` in `nukkit/pom.xml` at it again and delete the directory.
- **`core/` knows no server platform.** It must not import `org.bukkit` or `me.clip`; everything it needs from the
  server (logger, placeholder engine, permissions, main thread, player count) comes through `platform/Platform`,
  and YAML through `config/YamlCodec`. Platform code goes in `spigot/`, `nukkit/`, `velocity/` or `bungee/` (the proxy ones share `proxy-common/`, which has no proxy API) and is wired up
  with `new MCDashboardCore(platform, yaml, dataDir)`. `spigot/` shades `core/` into `MCDashboard.jar`; the proxy jars also shade `proxy-common/`.
- **Contract first.** Change `openapi.yaml` together with `web/HttpApi` (and its `*Routes` classes) / `web/SenMl`
  and add a test. The companion app (closed source) and MCDashboard-proxy follow this file.
- **Values are SenML**, tokens are JWT HS256 (reject `alg` other than HS256), caching headers are set in
  `PlaceholderRoutes.cacheable`. Anything per-player must stay `private`.
- Only `placeholders.yml` entries are ever resolved; never evaluate client-supplied templates.
- **History schema** (`history/SosaSchema`): every table, column and foreign key names the SOSA/SSN term it maps
  to (`COMMENT ON` on PostgreSQL, inline `COMMENT` on MySQL). Sensors share the `ssn:System` supertype table.
- **Proxies** have no PlaceholderAPI: `proxy-common/ProxyValueSource` answers the built-in `%proxy_*%` placeholders from cached or in-memory data and must never block or ping on the calling thread. Federation (`network.backends`) only contacts the configured URLs: no redirects, timeouts, size cap, PUBLIC placeholders only.
- Commands: `mvn -B verify` (all modules); `mvn -B -pl core verify` for the platform independent part only. `/mcdashboard` text lives in `core/commands/DashboardCommands`; platforms add only what is specific to them (clickable text, QR maps).
- Skills: the owner-facing agent skills live in `.agents/skills/` at the repository root. `core/pom.xml` packages them as
  `skills/` in the jar and `DataFolder` writes them to `plugins/MCDashboard/.agents/skills/` on every start (a file whose
  content changed is replaced; extra files are kept). Change a skill together with the `docs/` page it summarises.
- Docs: no ASCII repo trees; keep README and `docs/` current in the same change.
- **Javadoc is validated.** `mvn -B verify` runs doclint `all` and fails on every warning: document public/protected
  types, fields, constructors and methods, give each record component its `@param`, add `@return` to anything that
  returns and write tags as `@param name Description.` (no ` - `). Escape `<` inside `{@code ...}` as `{@code &lt;}`.
- **A release is a tag.** Pushing `vX.Y.Z` runs `.github/workflows/release.yml`, which builds the four jars and publishes them
  as a GitHub Release with a `SHA256SUMS.txt`. The version is the one in the poms: it is filtered into `plugin.yml`,
  `nukkit/plugin.yml`, `velocity-plugin.json` and `bungee.yml`, and the workflow stops when tag and poms disagree. Cutting a
  release therefore runs `pnpm version-packages`: changesets writes the changelog's `## X.Y.Z` section and bumps the
  root `package.json`, and `scripts/sync-version.sh` copies that version into `pom.xml` *and* the `<parent>` of every module
  (the steps are in `CONTRIBUTING.md`); a tagged commit never carries `-SNAPSHOT`.
- **Changesets track the changelog.** Every change a server owner, player or API client can notice adds
  `.changeset/<name>.md` (`pnpm changeset`, package `mcdashboard-plugin`, patch/minor/major, one or two user-facing
  sentences); internal work needs none. Never edit `CHANGELOG.md` by hand for a new version, and never bump a pom by hand:
  `package.json` is the version changesets tracks and the poms must equal it (`scripts/sync-version.sh --check`).
- **The descriptors are written by hand, not generated.** `scripts/check-jar-descriptors.sh` (CI and the release workflow)
  fails if a jar's descriptor lost the version, because that is what `/v1/info` and the app report. Keep
  `<proc>none</proc>` in `velocity/pom.xml`: the `@Plugin` processor in velocity-api writes its own
  `velocity-plugin.json` over the filtered one, without version, description or url, and the plugin then reports `dev`.
- **The marketing site is part of the change.** A new or changed placeholder type, command,
  permission, config key, dashboard feature, history behaviour, licence limit or network
  feature must update `docs/` **and** the public site
  (`../mcdashboard-server/docs/website`): the documentation pages under `src/en/docs/` and
  `src/nl/docs/` (both languages) and, when the change is visible in the product story, the
  marketing copy in `src/_data/i18n.json`. Change an `.agents/skills/` entry together with its
  `docs/` page. The site describes what the plugin can do; stale copy is a bug.
- **Store artwork comes from the app.** `docs/store-page/` holds the SpigotMC listing and `generate.py`, which draws the
  logo banner, buttons, section headers, feature icons, plan cards and phone collages from the marketing screenshots in
  `../mcdashboard-server/docs/website/src/assets/media/`. When the app's UI, navigation or dashboard styles change,
  recapture those screenshots, then run `python3 docs/store-page/generate.py --publish` and update the copy and prices in
  `listing.bbcode`. The output in `mcdashboard-server/docs/website/src/assets/store/` is generated: never hand-edit it,
  and bump the `?v=` query in the listing when an image is replaced at the same URL.
