#!/usr/bin/env bash
# Copyright (c) 2026 MVdW-Software
# SPDX-License-Identifier: AGPL-3.0-or-later
#
# Copies the version that changesets wrote to package.json into pom.xml and the <parent> block of every module pom.
# The jars filter ${project.version} into their descriptors, so the poms stay the source of truth for a build; package.json
# only exists so changesets can track the version and write the changelog. Run by `pnpm version-packages`; with --check it
# only fails when the two disagree (CI and the release workflow).
set -euo pipefail
cd "$(dirname "$0")/.."
version="$(node -p "require('./package.json').version")"
current="$(mvn -B -ntp -q help:evaluate -Dexpression=project.version -DforceStdout)"
if [ "${1:-}" = "--check" ]; then
  if [ "$version" != "$current" ]; then
    echo "package.json says $version but the poms say $current: run scripts/sync-version.sh" >&2
    exit 1
  fi
  exit 0
fi
mvn -B -ntp -q versions:set -DnewVersion="$version" -DgenerateBackupPoms=false
echo "poms set to $version"
