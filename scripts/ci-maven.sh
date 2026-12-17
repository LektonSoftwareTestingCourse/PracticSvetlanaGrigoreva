#!/usr/bin/env bash
# Retry resolution failures once via the other Maven Central endpoint.
# Lint, compilation, test and coverage failures remain fatal.
set -euo pipefail

log=$(mktemp)
trap 'rm -f -- "$log"' EXIT
args=(-B -ntp -U -f services/pom.xml "$@")
if mvn "${args[@]}" 2>&1 | tee "$log"; then
  exit 0
fi
if ! grep -Eq 'PluginResolutionException|DependencyResolutionException|Non-resolvable .*POM|Could not (transfer|find) artifact' "$log"; then
  exit 1
fi

echo 'Dependency resolution failed. Retrying once via repo1.maven.org.'
mvn --settings .github/maven-central.xml "${args[@]}"
