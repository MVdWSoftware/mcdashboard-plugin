---
'mcdashboard-plugin': minor
---

The plugin now asks GitHub once a day whether a newer release exists and names it in the log and in `/mcdashboard about`
for admins. Switch it off with `update-check.enabled: false`; the check makes no request then and sends nothing beyond a
plain GitHub API call with the plugin version.
