#!/usr/bin/env bash
#
# Asserts that the Maven cache warmer still downloads what every job reading its cache needs.
#
# maven-cache.yaml is the only writer of the caches the hosted jobs restore, and its keys are
# immutable: whatever the warmer did not fetch, every consumer fetches from the mirror on every
# run, forever, until the next pom change rolls the key. That is the failure this guards against,
# and it is silent -- the consumer still passes, just slower and noisier. It was how the lint jobs
# came to hit HTTP 429 (see the header of maven-cache.yaml).
#
# So: collect the Maven profiles and plugins used by every workflow that restores the cache, and
# require the warmer to name each one. Profiles must match exactly, since each selects a different
# set of modules and dependencies. Plugins match on the prefix alone, because the warmer resolves
# some of them through `<plugin>:help` -- enough to download the plugin and its dependencies
# without running it.
#
# Two things it cannot see, so check them by hand when they change:
#  - Plugins the pom's own <reporting> section pulls in during the `site` lifecycle. site:help
#    resolves the site plugin, not the report plugins it then invokes.
#  - A consumer running a different JDK from the warmer's 25. A JDK-activated profile can change
#    the reactor, as the [25,) module profile does.
set -euo pipefail

cd "$(dirname "$0")/.."
warmer=.github/workflows/maven-cache.yaml

# Profiles that select no artifacts the warmer's own invocations already fetch, so the warmer has
# nothing to add for them. Each needs a reason, and the reason has to be about resolution.
allowed_missing_profiles=(
  # Adds only <modules> -- oshi-core-ffm and oshi-benchmark -- which the warmer's JDK 25 build
  # already has in the reactor through the [25,) profile this one stands in for on an older JDK.
  coverity
)

# Every mvnw invocation in every workflow that restores the warmer's cache, the warmer excepted.
consumers=$(grep -l 'restore-maven-cache' .github/workflows/*.yaml | grep -v "$warmer")
# Comment lines are dropped, so prose about an invocation is not mistaken for one.
# shellcheck disable=SC2086 # intentional word splitting of the file list
invocations=$(grep -h 'mvnw' $consumers | grep -v '^[[:space:]]*#')

tokens() { # <text> <grep pattern for the token> <sed program to reduce it to a bare name>
  local text=$1 pattern=$2 program=$3
  printf '%s\n' "$text" | grep -oE "$pattern" | sed -E "$program" | sort -u
}

used_profiles=$(tokens "$invocations" '[[:space:]]-P[A-Za-z0-9_-]+' 's/.*-P//')
used_plugins=$(tokens "$invocations" '[[:space:]][a-z][a-z0-9-]*:[a-zA-Z-]+' 's/[[:space:]]*//; s/:.*//')
warmed=$(cat "$warmer")

missing=0
for p in $used_profiles; do
  for ok in "${allowed_missing_profiles[@]}"; do
    [[ "$p" = "$ok" ]] && continue 2
  done
  case "$warmed" in
    *"-P$p"*) ;;
    *) echo "::error file=$warmer::The warmer never builds with -P$p, so every job that does downloads it from the mirror on every run. Add it to a warmer step, or allowlist it in $(basename "$0") with a reason." ; missing=1 ;;
  esac
done
for g in $used_plugins; do
  case "$warmed" in
    *"$g:"*) ;;
    *) echo "::error file=$warmer::The warmer never resolves the $g plugin, so every job that runs it downloads it from the mirror on every run. Add '$g:help' to the warmer's resolve-only step." ; missing=1 ;;
  esac
done

if [[ "$missing" -ne 0 ]]; then
  exit 1
fi
echo "Maven cache warmer covers every profile and plugin its consumers use."
