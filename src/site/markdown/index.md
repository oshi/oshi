![OSHI](https://github.com/user-attachments/assets/e84eabc9-8a92-40f0-bfa4-c312eee6f34a)

[![MIT License](https://img.shields.io/badge/license-MIT-blue.svg)](https://opensource.org/licenses/MIT)
[![Maven Central](https://img.shields.io/maven-central/v/com.github.oshi/oshi-core.svg?label=Maven%20Central)](https://central.sonatype.com/search?namespace=com.github.oshi&amp;sort=name)
[![javadoc](https://javadoc.io/badge2/com.github.oshi/oshi-core/javadoc.svg)](https://javadoc.io/doc/com.github.oshi)
[![first-timers-only](https://img.shields.io/badge/first--timers--only-friendly-blue.svg?style=flat-square)](https://www.firsttimersonly.com/)
[![GitHub contributors](https://img.shields.io/github/contributors/oshi/oshi)](https://github.com/oshi/oshi/graphs/contributors)

OSHI is a free native (JNA or FFM) Operating System and Hardware Information library for Java.
It does not require the installation of any additional native libraries and aims to provide a
cross-platform implementation to retrieve system information, such as OS version, processes,
memory and CPU usage, disks and partitions, devices, sensors, etc.

Supported Platforms
---------------------------
- Windows
- macOS
- Linux (Android)
- UNIX (AIX, DragonFly BSD, FreeBSD, NetBSD, OpenBSD, Solaris (illumos))

Tested on x86-64, AArch64 (Linux, macOS, FreeBSD, OpenBSD, NetBSD), POWER (AIX, Linux ppc64le), RISC-V, LoongArch, s390x and SPARC (Solaris)

Supported Features
------------------
* Computer System and firmware, baseboard
* Operating System and Version/Build, virtualization (hypervisor) detection
* Physical (core) and Logical (hyperthreaded) CPUs, processor groups, NUMA nodes, caches, feature flags
* System and per-processor load, usage tick counters, interrupts, uptime
* Process uptime, CPU, memory usage, user/group, command line args, thread details
* Services and daemons, login sessions, desktop windows, installed applications and their available updates
* Physical and virtual memory used/available
* Mounted filesystems (type, usable and total space, options, reads and writes)
* Disk drives (model, serial, size, reads and writes), partitions, and logical volume groups
* Network interfaces (IPs, bandwidth in/out), network parameters, routing table, TCP/UDP statistics
* Battery state (% capacity, time remaining, power usage stats)
* Peripheral devices (USB, Bluetooth)
* Connected displays (with EDID info), graphics and audio cards
* GPU utilization, VRAM and shared memory used, temperature, power draw, clock speeds
* Sensors (temperature, fan speeds, voltage) on some hardware
* Container resource limits and usage (cgroup v1/v2)
* Printers (name, status, driver)

Native Access Implementations
----------------------------
OSHI provides two native access implementations:
- **JNA** (`oshi-core`): Uses [Java Native Access](https://github.com/java-native-access/jna). Supports JDK 8+. JPMS module: `com.github.oshi`.
- **FFM** (`oshi-core-ffm`): Uses the JDK [Foreign Function & Memory API](https://openjdk.org/jeps/454). Requires JDK 25+. JPMS module: `com.github.oshi.ffm`.

Both implementations share the same API interfaces from `oshi-common`. Choose one at compile time, or include both and select at runtime (see [Usage](#usage) below).

`oshi-common` also carries a third, pure-Java implementation (`oshi.nativefree`) that reads only procfs, sysfs, `sysctl` and other command-line tools. It needs no native access at all, so it runs without an `--enable-native-access` flag and without the warning the JDK prints when one is missing. It covers Linux and NetBSD only, and is selected when neither `oshi-core` nor `oshi-core-ffm` is on the classpath.

Downloads and Dependency Management
-----------------------------------
Stable Release Versions
  * JNA: [oshi-core-7.9.1](https://central.sonatype.com/artifact/com.github.oshi/oshi-core/7.9.1)
  * FFM: [oshi-core-ffm-7.9.1](https://central.sonatype.com/artifact/com.github.oshi/oshi-core-ffm/7.9.1)
  * Common: [oshi-common-7.9.1](https://central.sonatype.com/artifact/com.github.oshi/oshi-common/7.9.1)

Snapshot builds of the next version are published to `https://central.sonatype.com/repository/maven-snapshots/`, which your build must be configured to use.

Legacy Versions
  * JDK7: [oshi-core-3.13.6](https://central.sonatype.com/artifact/com.github.oshi/oshi-core/3.13.6)
  * JDK6: [oshi-core-3.14.0](https://central.sonatype.com/artifact/com.github.oshi/oshi-core/3.14.0)

Usage
-----
1. Include OSHI and its dependencies on your classpath.
   - We strongly recommend you add `oshi-core` (and/or `oshi-core-ffm`) as a dependency to your project dependency manager such as Maven or Gradle. Transitive dependencies (including `oshi-common` and JNA) are resolved automatically.
   - If you manage JAR files manually, download all needed JARs from the `oshi-dist` zip file attached to each [GitHub release](https://github.com/oshi/oshi/releases). It contains `oshi-common`, `oshi-core`, and `oshi-core-ffm` plus their runtime dependencies; the `oshi-demo` examples and their dependencies are not included. See [UPGRADING.md](https://github.com/oshi/oshi/blob/master/UPGRADING.md#project-dependencies) for details.
   - For Windows sensor information, run [LibreHardwareMonitor](https://github.com/LibreHardwareMonitor/LibreHardwareMonitor) as Administrator. OSHI reads versions 0.9.5 and later through their web server once `oshi.os.windows.lhm.url` names it, and earlier versions and OpenHardwareMonitor through WMI. See the [FAQ](https://github.com/oshi/oshi/blob/master/FAQ.md#how-can-i-get-reliable-sensor-information-on-windows).
   - For Android, you'll need to add the [AAR artifact for JNA](https://github.com/java-native-access/jna/blob/master/www/FrequentlyAskedQuestions.md#jna-on-android) and exclude OSHI's transitive (JAR) dependency.
   - See the [FAQ](https://github.com/oshi/oshi/blob/master/FAQ.md#how-do-i-resolve-jna-noclassdeffounderror-or-nosuchmethoderror-issues) if you encounter `NoClassDefFoundError` or `NoSuchMethodError` problems.

2. Create a new instance of `SystemInfo` (implementing `SystemInfoProvider`):

   ```java
   // Automatically selects the best available implementation based on your classpath and runtime.
   SystemInfoProvider si = SystemInfoFactory.create();
   ```

   | Classpath | JDK | Selected implementation |
   |-----------|-----|------------------------|
   | `oshi-core` only | 8+ | JNA (`oshi.SystemInfo`) |
   | `oshi-core-ffm` only | 25+ | FFM (`oshi.ffm.SystemInfo`) |
   | Both `oshi-core` and `oshi-core-ffm` | 8+ | FFM (JDK 25+), otherwise JNA |
   | `oshi-common` only | 8+ | No `--enable-native-access` required — Linux and NetBSD only (`oshi.nativefree.SystemInfo`) |

   You can also instantiate directly:

   ```java
   SystemInfoProvider si = new oshi.SystemInfo();            // JNA (oshi-core)
   SystemInfoProvider si = new oshi.ffm.SystemInfo();        // FFM (oshi-core-ffm, JDK 25+)
   SystemInfoProvider si = new oshi.nativefree.SystemInfo(); // no native access (oshi-common)
   ```

3. Use the getters from `SystemInfo` to access hardware or operating system components, such as:

   ```java
   HardwareAbstractionLayer hal = si.getHardware();
   CentralProcessor cpu = hal.getProcessor();
   OperatingSystem os = si.getOperatingSystem();
   ```

Some settings are configurable in the [`oshi.properties`](https://github.com/oshi/oshi/blob/master/oshi-common/src/main/resources/oshi.properties) file, which may also be manipulated using the [`GlobalConfig`](https://www.oshi.ooo/oshi-core/apidocs/com.github.oshi.common/oshi/util/GlobalConfig.html) class or using Java System Properties. This should be done at startup, as configuration is not thread-safe and OSHI does not guarantee re-reading the configuration during operation.

Sample Output for Your System
-----------------------------
To print a full report of your own system with [jbang](https://www.jbang.dev/) and JDK 17+, no clone or build required:

```sh
jbang report@oshi/oshi
```

Or clone the repository and run the `SystemInfoTest` main method. Both native implementations provide one:

```sh
git clone https://github.com/oshi/oshi.git && cd oshi

# Build and install the modules first, so the shared oshi-common classes resolve
./mvnw install -DskipTests

# JNA (oshi-core), JDK 8+
./mvnw exec:java -pl oshi-core \
  -Dexec.mainClass="oshi.SystemInfoTest" \
  -Dexec.classpathScope="test"

# FFM (oshi-core-ffm), JDK 25+
./mvnw exec:java -pl oshi-core-ffm \
  -Dexec.mainClass="oshi.ffm.SystemInfoTest" \
  -Dexec.classpathScope="test"
```

See [SystemInfoTest.java](https://github.com/oshi/oshi/blob/master/oshi-core/src/test/java/oshi/SystemInfoTest.java) for the source, or the pre-generated [Sample Output](SampleOutput.html) for an example report.

Documentation
-------------
* Javadocs — [JNA](https://oshi.github.io/oshi/oshi-core/apidocs/) \| [FFM](https://oshi.github.io/oshi/oshi-core-ffm/apidocs/)
* [FAQ](https://github.com/oshi/oshi/blob/master/FAQ.md)
* [Change Log](https://github.com/oshi/oshi/blob/master/CHANGELOG.md)
* [Performance Considerations](https://github.com/oshi/oshi/blob/master/PERFORMANCE.md)
* [Major Version Breaking Changes](https://github.com/oshi/oshi/blob/master/UPGRADING.md)
* [Sample Output](SampleOutput.html)
* [Applications and Projects using OSHI](Projects.html)

Additional Modules
------------------

### [`oshi-demo`](https://github.com/oshi/oshi/blob/master/oshi-demo/) — Examples and Demos

Proof-of-concept examples including a Swing GUI, JSON output, JMX integration, and more. Requires JDK 17+. Try instantly with [jbang](https://www.jbang.dev/):

```sh
jbang report@oshi/oshi  # Full report of this system
jbang json@oshi/oshi    # JSON dump of system info
jbang gui@oshi/oshi     # Swing GUI dashboard

jbang alias list oshi/oshi    # every demo available this way, with a description
```

See the [oshi-demo README](https://github.com/oshi/oshi/blob/master/oshi-demo/) for all available demos and usage instructions.

### [`oshi-metrics`](https://github.com/oshi/oshi/blob/master/oshi-metrics/) — Micrometer Metrics

First-party [Micrometer](https://micrometer.io/) integration providing system, process, and container metrics following [OpenTelemetry semantic conventions](https://opentelemetry.io/docs/specs/semconv/system/system-metrics/). Works with Prometheus, Grafana, Datadog, and any Micrometer-compatible backend.

```java
OshiMetrics.bindTo(registry, SystemInfoFactory.create());
```

See the [oshi-metrics README](https://github.com/oshi/oshi/blob/master/oshi-metrics/) for full setup, selective registration, and the complete list of metrics.

### [`oshi-benchmark`](https://github.com/oshi/oshi/blob/master/oshi-benchmark/) — JMH Benchmarks

JMH benchmarks comparing JNA and FFM implementations side by side. Requires JDK 25+. The published jar runs on its own; on NetBSD, JNA's native library comes from pkgsrc's `java-jna` package:

```sh
VERSION=7.9.1
curl -LO https://repo1.maven.org/maven2/com/github/oshi/oshi-benchmark/$VERSION/oshi-benchmark-$VERSION.jar
java -jar oshi-benchmark-$VERSION.jar
```

The licenses of the libraries bundled in the jar are listed in its `META-INF/BUNDLED-LICENSES.txt`.

From a clone, `./oshi-benchmark/scripts/run-benchmarks.sh` builds and runs the current source.

See the [oshi-benchmark README](https://github.com/oshi/oshi/blob/master/oshi-benchmark/) for running specific benchmarks and custom JMH options.

Support
-------
Please see [SUPPORT.md](https://github.com/oshi/oshi/blob/master/.github/SUPPORT.md).

OSHI for Enterprise
-------------------
OSHI is maintained by volunteers. If your organization depends on OSHI, please consider sponsoring [@dbwiddis](https://github.com/sponsors/dbwiddis) and [@dblock](https://github.com/sponsors/dblock) on GitHub.

Security Contact Information
----------------------------
Please see [SECURITY.md](https://github.com/oshi/oshi/blob/master/.github/SECURITY.md).

Continuous Integration Test Status
----------------------------------
[![AppVeyor Build Status](https://img.shields.io/appveyor/ci/dbwiddis/oshi/master.svg?logo=appveyor&amp;logoColor=white)](https://ci.appveyor.com/project/dbwiddis/oshi)
[![Windows CI](https://github.com/oshi/oshi/workflows/Windows%20CI/badge.svg)](https://github.com/oshi/oshi/actions?query=workflow%3A%22Windows+CI%22)
[![macOS CI](https://github.com/oshi/oshi/workflows/macOS%20CI/badge.svg)](https://github.com/oshi/oshi/actions?query=workflow%3A%22macOS+CI%22)
[![Linux CI](https://github.com/oshi/oshi/workflows/Linux%20CI/badge.svg)](https://github.com/oshi/oshi/actions?query=workflow%3A%22Linux+CI%22)
[![Unix CI](https://github.com/oshi/oshi/workflows/Unix%20CI/badge.svg)](https://github.com/oshi/oshi/actions?query=workflow%3A%22Unix+CI%22)
[![Cfarm CI](https://github.com/oshi/oshi/workflows/Cfarm%20CI/badge.svg)](https://github.com/oshi/oshi/actions?query=workflow%3A%22Cfarm+CI%22)
[![VM CI](https://github.com/oshi/oshi/workflows/VM%20CI/badge.svg)](https://github.com/oshi/oshi/actions?query=workflow%3A%22VM+CI%22)
[![SonarQube Bugs](https://sonarcloud.io/api/project_badges/measure?project=oshi_oshi&amp;metric=bugs)](https://sonarcloud.io/dashboard?id=oshi_oshi)
[![SonarQube Vulnerabilities](https://sonarcloud.io/api/project_badges/measure?project=oshi_oshi&amp;metric=vulnerabilities)](https://sonarcloud.io/dashboard?id=oshi_oshi)
[![SonarQube Maintainability](https://sonarcloud.io/api/project_badges/measure?project=oshi_oshi&amp;metric=sqale_rating)](https://sonarcloud.io/dashboard?id=oshi_oshi)
[![SonarQube Reliability](https://sonarcloud.io/api/project_badges/measure?project=oshi_oshi&amp;metric=reliability_rating)](https://sonarcloud.io/dashboard?id=oshi_oshi)
[![SonarQube Security](https://sonarcloud.io/api/project_badges/measure?project=oshi_oshi&amp;metric=security_rating)](https://sonarcloud.io/dashboard?id=oshi_oshi)
[![Coverity Scan Build Status](https://img.shields.io/coverity/scan/28367.svg)](https://scan.coverity.com/projects/oshi-oshi)
[![Codacy Badge](https://app.codacy.com/project/badge/Grade/4002c92342814fe1989a7841d9f427f1)](https://app.codacy.com/gh/oshi/oshi/dashboard?utm_source=gh&amp;utm_medium=referral&amp;utm_content=&amp;utm_campaign=Badge_grade)
[![CodeQL](https://github.com/oshi/oshi/workflows/CodeQL/badge.svg)](https://github.com/oshi/oshi/security/code-scanning)
[![Coverage Status](https://codecov.io/github/oshi/oshi/graph/badge.svg?token=XpNPRyv8TJ)](https://codecov.io/github/oshi/oshi)

How Can I Help?
---------------
[OSHI originated](https://code.dblock.org/2010/06/23/introducing-oshi-operating-system-and-hardware-information-java.html)
as a platform-independent library that did not require additional software and had a license compatible with
both open source and commercial products. We have developed a strong core of features on major Operating Systems,
but we would love for *you* to help by:
* Testing on real hardware!  Our CI covers every desktop and server operating system OSHI supports, on a range of architectures, but almost entirely on virtual machines and servers, which lack much of the hardware OSHI reports on.  Download OSHI, run it on your own machine, and let us know if anything is missing or wrong. Specific high priority testing needs include:
  * Displays, particularly multiple monitors and different connection types
  * Laptop batteries and other power sources
  * Graphics cards from different vendors
  * Temperature, fan, and voltage sensors
  * Sound cards, printers, and USB devices
  * Raspberry Pi
  * Windows systems with over 64 logical processors
  * Less common Linux distributions
* Contributing code.  See something that's not working right or could work better?  Help us fix it!  New contributors are welcome.
* Documenting implementation.  Our Wiki is sparse and the `oshi-demo` artifact is a place to host proof-of-concept ideas.  Want to help new users follow in your footsteps?
* Suggesting new features.  Do you need OSHI to do something it doesn't currently do?  Let us know.

Contributing to OSHI
--------------------
* [How to Contribute](https://github.com/oshi/oshi/blob/master/.github/CONTRIBUTING.md)
* [How to Release](https://github.com/oshi/oshi/blob/master/RELEASING.md)

Acknowledgments
---------------
Many thanks to the following companies for providing free support of Open Source projects including OSHI:
* [SonarCloud](https://sonarcloud.io/about) for a range of code quality tools
* [GitHub Actions](https://github.com/features/actions) and [AppVeyor](https://www.appveyor.com/) for continuous integration testing
* [CodeRabbit](https://www.coderabbit.ai/) for automated AI code review
* The [Claude for Open Source](https://claude.com/contact-sales/claude-for-oss) program for AI assistance used to broaden operating system coverage, accelerate the Foreign Function & Memory implementation, and audit the codebase for bugs that had gone unnoticed for over a decade
* The [jProfiler Java Profiler](https://www.ej-technologies.com/products/jprofiler/overview.html) used to eliminate CPU bottlenecks

License
-------
This project is licensed under the [MIT License](https://opensource.org/licenses/MIT).
