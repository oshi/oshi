# Runs on cfarm216.cfarm.net (Solaris SPARC) through its login shell, with REPO_URL and BRANCH
# exported, via .github/cfarm/remote.sh from cfarm.yaml.
set -e
source .profile
# Backup reaper: kill stale JVMs from a previously killed run (older
# than the build budget) so they can't hold the workspace hostage.
for pid in $(ps -u oshi -o pid=,etime=,comm= 2>/dev/null | awk '$3 ~ /java/ {
      et=$2; n=split(et,a,/[-:]/);
      m=(et ~ /-/)?999:(n==3?a[1]*60+a[2]:a[1]);
      if (m>=24) print $1 }'); do
  kill -9 "$pid" 2>/dev/null || true
done
cd ~/oshi
# Fetch + reset to the triggering ref regardless of local state.
# FETCH_HEAD avoids touching the cfarm clone's named branches.
git fetch "$REPO_URL" "$BRANCH"
git reset --hard FETCH_HEAD
# Force-remove leftover build output (incl. NFS .nfs* sillyrenames).
git clean -xffd
# The exit code the EXIT trap below reports; 1 so a run cut short fails rather
# than passing untested. See aix.sh for why the trap cannot read $?.
rc=1
# Reap the build's process group on exit (orphaned test JVMs) while
# shielding this shell so the build's real exit code is preserved.
trap 'trap "" TERM; kill 0 2>/dev/null; exit $rc' EXIT
set +e
# jna-aggregate: JDK 17 aggregate report (oshi-common + oshi-core, no FFM) via oshi-demo;
# the oshi-benchmark aggregator needs JDK 25, unavailable on this SPARC box.
# Retries once on failure, within one time budget for the whole script; see build.sh
. .github/cfarm/build.sh
# mvnw 3.4 pipes each property through sed with no trailing newline, and Solaris's /usr/bin/sed
# drops such a line, leaving distributionUrl empty; the one in /usr/xpg4/bin fails on it. Put only GNU
# sed first on the PATH: all of /usr/gnu/bin would also change the commands OSHI runs in the tests.
mkdir -p ~/.oshi-ci-bin
ln -sf /usr/gnu/bin/sed ~/.oshi-ci-bin/sed
export PATH=~/.oshi-ci-bin:$PATH
cfarm_build ./mvnw clean test -Pjna-aggregate -B "-Djunit.timeout.default=$CFARM_TEST_TIMEOUT"
rc=$?
# The next run's git clean wipes any crash report, so print it now
[ "$rc" -eq 0 ] || sh .github/dump-crash-reports.sh
exit $rc
