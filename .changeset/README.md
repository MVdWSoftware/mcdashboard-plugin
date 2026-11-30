Every change that a server owner, a player or an API client can notice ships with a changeset: run `pnpm changeset`, pick
`mcdashboard-plugin` and the semver bump, and describe the change in one or two sentences for the release notes (what
changes for them, not how). Commit the generated file with the change. Internal work (CI, tests, refactors) needs none.

`pnpm version-packages` turns the pending changesets into `CHANGELOG.md`, bumps `package.json` and copies the version into
every `pom.xml` (`scripts/sync-version.sh`). Commit it as `chore: release vX.Y.Z`, tag that commit and push the tag
(`CONTRIBUTING.md#releasing`).
