# Runs the test suite inside a vmactions guest for vm.yaml, from the repository root.
#
# Plain POSIX sh: the guests include OpenBSD's ksh, Solaris's sh and Alpine's busybox ash.
# Every argument is passed on to Maven.

# The newest JDK the prepare step installed. Package managers put it in different places, and
# vm.yaml's prepare lines fall back to an older JDK where a newer one is not packaged, so look for
# 25 first everywhere, then 21, then 17 (the oldest JDK the test sources compile on).
JAVA_HOME=
for v in 25 21 17; do
  for d in /usr/lib/jvm/java-$v-* /usr/lib/jvm/java-$v /usr/local/openjdk$v /usr/local/jdk-$v* \
      /usr/pkg/java/openjdk$v /usr/jdk/openjdk$v /usr/jdk/instances/jdk$v* /usr/jdk/instances/jdk-$v*; do
    if [ -x "$d/bin/java" ]; then
      JAVA_HOME=$d
      break 2
    fi
  done
done
if [ -z "$JAVA_HOME" ]; then
  echo "ERROR: no JDK 17, 21 or 25 found; the prepare step did not install one" >&2
  exit 1
fi
export JAVA_HOME
export PATH="$JAVA_HOME/bin:$PATH"

# Extra JVM options from vm.yaml (VM_JAVA_OPTS), working around emulator faults on some guests.
# JAVA_TOOL_OPTIONS reaches the Maven JVM and the forked test JVMs alike.
opts="${VM_JAVA_OPTS:-}"

# JNA's jar ships no native library for some of these platforms. OpenBSD's jna package builds one
# into its own jar; extract it and point JNA at it, as unix.yaml does for NetBSD's pkgsrc library.
if [ -f /usr/local/share/java/classes/jna.jar ]; then
  jnadir=/tmp/jna-native
  mkdir -p "$jnadir"
  (cd "$jnadir" && jar xf /usr/local/share/java/classes/jna.jar)
  # JNA names its native directories <os>-<arch>, with its own spelling of the architecture
  case "$(uname -m)" in
    arm64 | aarch64) jnaarch=aarch64 ;;
    amd64 | x86_64) jnaarch=x86-64 ;;
    *) jnaarch=$(uname -m) ;;
  esac
  lib=$(find "$jnadir" -path "*/$(uname -s | tr '[:upper:]' '[:lower:]')-$jnaarch/libjnidispatch.so" | head -1)
  if [ -n "$lib" ]; then
    opts="$opts -Djna.boot.library.path=$(dirname "$lib")"
  fi
fi
if [ -n "$opts" ]; then
  export JAVA_TOOL_OPTIONS="$opts"
fi

uname -a
java -version

# The BSDs read some process details from procfs, which their images do not mount.
case "$(uname -s)" in
  NetBSD | FreeBSD) mount -t procfs procfs /proc 2>/dev/null || true ;;
  *) ;;
esac

# Fetch from Google's Maven Central mirror first; see the script
. .github/use-maven-mirror.sh

# native-comparison compiles and runs the oshi.comparison tests, which check that the JNA and FFM
# implementations agree. It needs JDK 25, and is ignored on an older JDK, whose reactor has no
# oshi-benchmark module.
# Emulation makes a test take up to thirty times as long as on hardware: the system dumps run past two minutes on
# riscv64, against the 60 s default sized for hardware.
if ./mvnw clean test -B -Pnative-comparison -Dmaven.gitcommitid.skip=true "-Djunit.timeout.default=5 m" "$@"; then
  rc=0
else
  rc=$?
  sh .github/dump-crash-reports.sh
fi

# The ten slowest tests, from the JUnit reports, since the guest and its reports are discarded with it. A test that
# is slow only under emulation, or only sometimes, shows up here before it reaches the job timeout.
echo "===== slowest tests (seconds) ====="
find . -path '*/target/junit-platform/*.xml' -type f -exec cat {} + 2>/dev/null | tr '>' '\n' \
  | sed -n 's/.*<testcase name="\([^"]*\)" classname="\([^"]*\)" time="\([^"]*\)".*/\3 \2.\1/p' \
  | sort -rn | head -10
exit $rc
