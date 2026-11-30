---
'mcdashboard-plugin': minor
---

Localisation of the plugin's own chat text in the five app languages (`en`, `nl`, `fr`, `de`, `es`). `/mcdashboard`, the pairing and QR messages and the "a device was linked" notice now follow each player's client language; `messages.language` (`auto` by default) can force one. The wording lives in editable `plugins/MCDashboard/locale/<language>.yml` files, written on the first start with the bundled text as the per-key fallback.
