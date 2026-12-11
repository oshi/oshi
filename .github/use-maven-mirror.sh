# Sourced (". .github/use-maven-mirror.sh") from the repository root by every vmactions job that runs
# Maven, before calling ./mvnw. The guests are uncached by design, so each run downloads everything;
# this sends those downloads to Google's mirror of Maven Central first, keeping them off Central's
# per-IP rate limit. Central stays the fallback for plugins and dependencies: see ci-settings.xml.
#
# Plain POSIX sh, for OpenBSD's ksh, illumos's sh and busybox ash alike.

# Maven 3.9+ reads extra command-line arguments from MAVEN_ARGS. The second skips the prefix index
# Maven would otherwise fetch from the Central fallback on every run, which itself drew 429s; without
# it the fallback is simply asked for whatever the mirror lacked.
MAVEN_ARGS="${MAVEN_ARGS:+$MAVEN_ARGS }-s $(pwd)/.github/ci-settings.xml"
MAVEN_ARGS="$MAVEN_ARGS -Daether.remoteRepositoryFilter.prefixes.resolvePrefixFiles.maven-central=false"
export MAVEN_ARGS
# The wrapper fetches the Maven distribution itself, from here instead of Central. It has no
# fallback, so a mirror outage fails the run here just as a Central outage would.
MVNW_REPOURL=https://maven-central.storage-download.googleapis.com/maven2
export MVNW_REPOURL
