<div align="center">

[![MCDashboard](https://mcdashboard.org/assets/store/logo.png)](https://mcdashboard.org)

**The plugin and the app are free. Paid options are the one-time app unlock and the server licence. All prices include VAT where applicable; sold by MVdW-Software (BE 0729.544.225). [Terms of service](https://mcdashboard.org/en/terms-of-service/).**

[![Get it on Google Play](https://mcdashboard.org/assets/store/badge-google-play-sm.png?v=2)](https://play.google.com/store/apps/details?id=org.mcdashboard.app) [![Download on the App Store](https://mcdashboard.org/assets/store/badge-app-store-sm.png?v=2)](https://apps.apple.com/app/id6836318219)

[![Installation guide](https://mcdashboard.org/assets/store/btn-install.png)](https://mcdashboard.org/en/docs/server/installation/) [![Documentation](https://mcdashboard.org/assets/store/btn-docs.png?v=1)](https://mcdashboard.org/en/docs/) [![Pricing](https://mcdashboard.org/assets/store/btn-pricing.png)](https://mcdashboard.org/en/pricing/)

**For support: [support@mcdashboard.org](mailto:support@mcdashboard.org)**

</div>

# Your server, in every player's pocket.

*Not another admin panel. A **live dashboard** for the people who actually play on your server, built from the placeholders you already have.*

MCDashboard is a free plugin that turns PlaceholderAPI into a dashboard on **Android and iOS**. Players see their stats, your world and your server health in an app that needs no account and has no ads or third-party analytics. The app's anonymous usage statistics can be turned off and child mode never sends them; the plugin reports anonymous bStats metrics, which you can opt out of in plugins/BStats/config.yml. You decide what is visible, one placeholder at a time, and nothing is exposed until you turn it on. **Every number, table, chart and picture on a dashboard is one of those placeholders**; there is no separate content system.

[![MCDashboard demo video](https://img.youtube.com/vi/2DGKbVuuvOU/hqdefault.jpg)](https://www.youtube.com/watch?v=2DGKbVuuvOU)

<div align="center">

![Three app screens: dashboard, Minecraft style, edit mode.](https://mcdashboard.org/assets/store/app.png)

</div>

## Features

Everything your server already tracks, in a dashboard people want to open. Every tile below is a placeholder you chose to expose.

![Live](https://mcdashboard.org/assets/store/ic-live.png?v=3) **Live, not refreshed.**

Values arrive the moment they change, over a live connection. Polling is only the fallback when that connection is not available.

![Privacy](https://mcdashboard.org/assets/store/ic-shield.png?v=3) **Only what you allow.**

The app asks for a placeholder by id. Arbitrary text is never evaluated, and a player's values stay private to their own device. The plugin is open source, so you can audit that instead of taking our word for it.

![Security](https://mcdashboard.org/assets/store/ic-lock.png?v=3) **HTTPS and pairing, built in.**

The plugin serves HTTPS itself, with a certificate it generates or your own. Players pair with a five-minute code or a QR map, and you can cut a device off instantly.

![History](https://mcdashboard.org/assets/store/ic-chart.png?v=3) **Charts that survive a restart.**

Keep history in memory, or in SQLite, MySQL, MariaDB or PostgreSQL. From a couple of hours to a year of graphs, ready to query with SQL if you want to build on it.

![Widgets](https://mcdashboard.org/assets/store/ic-widgets.png?v=3) **Every widget. Every style. Free.**

Gauges, rings, graphs, heatmaps, lists, leaderboards, player heads, images and more, in nine dashboard styles and seven accents. A LIST placeholder returns the rows for a leaderboard; an IMAGE placeholder is a picture or a map. The limits are on how many dashboards you make, never on how they look.

![Maps](https://mcdashboard.org/assets/store/ic-map.png?v=3) **Your world, on the dashboard.**

A map is an IMAGE placeholder: map:dynmap, map:squaremap, map:pl3xmap or map:bluemap, or any HTTPS image. The app draws it like any other picture tile, so the world around the player, your logo and an event banner are all the same mechanism.

![Layouts](https://mcdashboard.org/assets/store/ic-layout.png?v=3) **Dashboards on your terms.**

One YAML file per board, a permission taken from its file name, a four-column grid, backgrounds and translations. Or design it on your phone in developer mode.

![Networks](https://mcdashboard.org/assets/store/ic-network.png?v=3) **A network, not a pile of servers.**

The Velocity and BungeeCord jars put one dashboard on the whole proxy. On Bedrock, PowerNukkitX runs the same plugin and the same app.

_Java 17, Spigot or Paper 1.18+, PlaceholderAPI. No other plugins needed, and the only bundled library is the opt-out bStats metrics client: the HTTP server, the live feed and the JSON are the JDK's own._

## The app

The app is free on **Android and iOS**, needs no account, and follows your phone's light or dark mode and language (English, Dutch, French, German, Spanish).

Add a server, run **/mcdashboard link** in game and enter the code (or scan the QR map). The app finds the server while you type, shows its name, MOTD and player count, and remembers the certificate you trusted. From then on its dashboards are tabs: the presets you publish and **My dashboard** for tiles of their own. A server without the plugin can be added too: the app shows its icon, MOTD and players, warns that dashboards need the plugin, and offers a ready-made message with mcdashboard.org to send to the owner. When the plugin appears, one tap turns that entry into a normal server.

Tap a tile for its value, unit, range and chart period. One glance tells you whether it is live, polling or offline; when the signal drops, the last values stay, with their age. Players can drag, resize and preview their own tiles without touching the server's presets.

**Widgets** put a card, or a whole dashboard, on the home screen. **Notifications** watch a value and warn when it crosses a line, with six operators and a cooldown so a flapping value does not become a stream of alerts. Both are part of the paid side: the app unlock gives them on every server, a licensed server gives them to all of its players. An app lock, a backup of servers and dashboards, and an age mode for younger players are free.

<div align="center">

![Android and iOS home-screen widgets.](https://mcdashboard.org/assets/store/widgets.png)

</div>

**Try it before you install anything.** Add **mc.mcdashboard.org** in the app for a live demo with simulated players, dashboards, history and the world map. No pairing code is needed; type a player name such as _Mira_ to see that player's own view. **It is a demo that speaks the plugin's protocol, not a Minecraft server: you cannot join it from Minecraft.** **mc2.mcdashboard.org** is the same demo as an unlicensed economy server, so you can compare the free and paid tiers.

**The world tab** is not a separate map integration: it is an IMAGE placeholder. Point it at dynmap, squaremap, Pl3xMap or BlueMap, or at any picture, and it appears next to the stats like any other tile. It looks like this.

<div align="center">

![A live map tile on a dashboard.](https://mcdashboard.org/assets/store/map.png)

</div>

## Free vs paid

Start free. Stay free if that is enough. There are two paid options, for two different people: the person holding the phone, and the person running the server.

![Free plan](https://mcdashboard.org/assets/store/plan-free.png)

- ✔ 1 dashboard and 12 tiles per server
- ✔ 24 hours of history
- ✔ Every theme, widget and visualisation
- ✔ Live values, pairing and the whole plugin
- — Home-screen widgets and notifications
- — Personal dashboards
- — Values no faster than every 30 seconds
- — Up to 3 unlicensed servers in the app

![App unlock plan](https://mcdashboard.org/assets/store/plan-app.png)

- ✔ Unlimited servers, dashboards and tiles
- ✔ Personal dashboards on any server
- ✔ Home-screen widgets and notifications
- ✔ Developer mode (design on your phone)
- ✔ No 30-second minimum
- ✔ Yours on every server, forever
- — History stays at 24 hours; a server licence extends it

![Server licence plan](https://mcdashboard.org/assets/store/plan-server.png)

- ✔ Everything above, for **every player**, even on a free app
- ✔ 30 days of history
- ✔ Developer mode and the API for your own tools
- ✔ Network tier for Velocity and BungeeCord
- ✔ 14-day free trial per organization, for one server

**Running the server?** The server licence is the one that changes something for your community. **Just playing?** The app unlock follows you to every server you join. If you have both, nothing changes: you already have everything.

Prices include VAT. Cancel any time. Nothing is deleted when a licence ends: extra dashboards and tiles stay visible as locked cards, and the longer history comes back with the licence.

## Getting started

Four steps, and the security is as strict as you want it to be.

1. **Install** [PlaceholderAPI](https://www.spigotmc.org/resources/placeholderapi.6245/) and the expansions you want to show, then put the jar for your platform in `plugins/` (see Downloads below).

2. **Start the server once**, open `plugins/MCDashboard/config.yml` and set `server.enabled: true`. Choose the certificate: self-signed, your own, or TLS off behind a reverse proxy.

3. **Choose what is visible** in `placeholders.yml`, and arrange the preset dashboards in `dashboards/`. A placeholder can be PUBLIC (anyone with the address) or PLAYER (only the paired player), and can require a permission.

4. **Run `/mcdashboard link`**, open the app, add the server and enter the code. `/mcdashboard devices` lists the paired devices; `/mcdashboard revoke <id>` cuts one off immediately.

**Downloads.** Every version is published on [GitHub Releases](https://github.com/MVdWSoftware/mcdashboard-plugin/releases), with a checksums file and the changelog. Pick the jar for your platform ([latest release](https://github.com/MVdWSoftware/mcdashboard-plugin/releases/latest)):

- **Spigot / Paper 1.18+** (Java 17, needs PlaceholderAPI): `MCDashboard-<version>.jar`
- **BungeeCord / Waterfall** (Java 17): `MCDashboard-Bungee-<version>.jar`
- **Velocity 3.x** (Java 17): `MCDashboard-Velocity-<version>.jar`
- **PowerNukkitX 3, Bedrock** (Java 21, needs PlaceholderAPI for PowerNukkitX): `MCDashboard-Nukkit-<version>.jar`

_Pre-releases (for example v1.1.0-rc1) are marked as such on GitHub and are not the latest release._

**Required:** Java 17 and Spigot or Paper 1.18+, with PlaceholderAPI. **Bedrock:** PowerNukkitX 3 and Java 21, with the PlaceholderAPI for PowerNukkitX. **Networks:** Velocity 3.x or BungeeCord/Waterfall, Java 17, no PlaceholderAPI needed.

By default every player pairs before they see anything (`security.require-authentication`). Public values can be read without pairing if you turn that off, and per-player values stay private to that player's device. Rate limits, client verification and background updates are in the security guide.

<div align="center">

![Linking an app to a server: in-game QR code, the app's add sheet, the paired dashboard.](https://mcdashboard.org/assets/store/link.png?v=2)

_1. Run /mcdashboard qr in game. 2. Open the code in the app: the server and pairing code are filled in. 3. Tap Connect and the live dashboards are yours._

</div>

## About

Hi, I'm Maxim. I have been making Minecraft plugins for more than 13 years, including FeatherBoard. The idea goes back to [MCPlaceholderDashboard](https://www.spigotmc.org/resources/mcplaceholderdashboard-legacy.16351/), a project I released in 2015 that never stopped sparking my interest. The first MCDashboard prototypes followed in 2020, built for private servers that wanted a scoreboard outside the game. That is still the idea: players see their own progress and their favourite server without an admin panel in the middle, and owners publish exactly the information they choose, and nothing else.

The plugin is open source under the AGPL-3.0, primarily so you can audit what runs on your server and verify what leaves it: your placeholder values go only to the app that asks for them, and the only calls the plugin makes by itself are the opt-out bStats metrics and, if you set a licence id, an hourly licence report to the portal. The app and the licence service are run by my company, [MVdW-Software](https://mvdw-software.com). You can read more about me on [my website](https://maximvdw.be/about).

The plugin is free to download and free to use. The app is free too. The paid options exist to cover the servers, the app stores and the years of maintenance behind them, and they are listed above without small print.

<div align="center">

_(c) 2026 MVdW-Software. The name "MCDashboard", the artwork, the plugin source code and the binary file(s) are copyrighted to MVdW-Software. The plugin source is licensed under the GNU AGPL v3. MVdW-Software is registered in Belgium under the BTW/VAT number BE 0729.544.225. For more information contact us at [info@mvdw-software.com](mailto:info@mvdw-software.com) or visit [mvdw-software.com](https://mvdw-software.com). Not an official Minecraft product: not approved by or associated with Mojang or Microsoft. PlaceholderAPI, Spigot and Paper are projects of third parties._

</div>
