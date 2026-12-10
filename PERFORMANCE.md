# OSHI Performance Considerations


## FFM vs. JNA

OSHI provides two native access implementations:

- **JNA** (`oshi-core`): Supports JDK 8+ and all platforms OSHI targets. JNA uses reflection-based marshalling for native calls, which adds overhead per invocation.
- **FFM** (`oshi-core-ffm`): Requires JDK 25+ and supports the same platforms as the JNA implementation. FFM (Foreign Function & Memory API) uses compiler-optimized stubs for native calls, reducing per-call overhead.

The tables below show approximate average times from JMH benchmarks of the published `oshi-benchmark` jar, run on GitHub Actions runners, in nested VMs, and on a shared AIX host. The 7.9.0 figures use 5 warmup iterations, 10 measurement iterations and 2 forks on every platform, each fork running one benchmark for 2 seconds per iteration. For AIX they come from the manually-triggered `Benchmarks (manual)` workflow (`.github/workflows/benchmarks.yaml`), which measures one version per run. For the other platforms they come from a one-off job that ran 7.8.1 and 7.9.0 on the same machine, alternating between them, because separate workflow runs landed on runners whose speed differed by up to 40%; that comparison is in [#3935](https://github.com/oshi/oshi/issues/3935#issuecomment-7579685332). Re-running the workflow captures one version at a time, so its absolute figures are best compared within a single run. The workflow is `workflow_dispatch`-only so it doesn't burn CI time on every push/PR; re-run it when adding a platform or making a perf-relevant change. See [Running benchmarks yourself](#running-benchmarks-yourself) to measure your own hardware.

### macOS

| Benchmark  | FFM     | JNA     |
|------------|---------|---------|
| CpuTicks   | ~5.5 µs | ~8.5 µs |
| FileStore  | ~49 µs  | ~110 µs |
| Memory     | ~3.9 µs | ~9.2 µs |
| NetworkIF  | ~6.1 µs | ~10 µs  |
| Processes  | ~1.4 ms | ~5.2 ms |

macOS shows a consistent FFM advantage because most system information requires native syscalls (`sysctl`, `proc_pidinfo`, etc.) where FFM's lower per-call overhead compounds across many invocations. `NetworkIF` reads one interface's own MIB row per update, so it costs microseconds on either backend ([#3936](https://github.com/oshi/oshi/pull/3936)).

### Windows

| Benchmark  | FFM     | JNA     |
|------------|---------|---------|
| CpuTicks   | ~98 µs  | ~301 µs |
| FileStore  | ~22 µs  | ~90 µs  |
| Memory     | ~40 µs  | ~61 µs  |
| NetworkIF  | ~206 µs | ~388 µs |
| Processes  | ~938 µs | ~2.7 ms |

Windows benefits from FFM across every benchmark, by 1.5x to 4x.

### Linux

| Benchmark  | FFM     | JNA     |
|------------|---------|---------|
| CpuTicks   | ~13 µs  | ~13 µs  |
| FileStore  | ~1.4 µs | ~24 µs  |
| Memory     | ~31 µs  | ~31 µs  |
| NetworkIF  | ~117 µs | ~117 µs |
| Processes  | ~5.7 ms | ~5.8 ms |

Linux shows minimal difference between FFM and JNA for most benchmarks. This is because Linux exposes most system information through the `/proc` and `/sys` pseudo-filesystems, which OSHI reads as plain files without native calls. The FileStore benchmark is the exception, where FFM's direct `statvfs` call avoids JNA marshalling overhead.

### FreeBSD

| Benchmark  | FFM     | JNA     |
|------------|---------|---------|
| CpuTicks   | ~3 µs   | ~7 µs   |
| FileStore  | ~12 ms  | ~12 ms  |
| Memory     | ~4 µs   | ~17 µs  |
| NetworkIF  | ~4.6 ms | ~4.7 ms |
| Processes  | ~3.1 ms | ~3.2 ms |

FreeBSD, NetBSD, OpenBSD and Solaris all run inside a nested QEMU VM on an Ubuntu runner, so absolute numbers are noisier than the native-runner platforms above; only the relative JNA-vs-FFM comparison within a single run is meaningful. FreeBSD shows FFM's advantage only where the work is native calls: `CpuTicks`, and `Memory`, which reads swap use from the `vm.swap_info` sysctl rather than running `swapinfo` ([#3975](https://github.com/oshi/oshi/pull/3975)). The other benchmarks spend their time in command output; `NetworkIF` reads interface status from `ifconfig` and `netstat`.

### NetBSD

| Benchmark  | FFM     | JNA     |
|------------|---------|---------|
| CpuTicks   | ~3 µs   | ~10 µs  |
| FileStore  | ~8 ms   | ~7.9 ms |
| Memory     | ~2.4 ms | ~2.4 ms |
| NetworkIF  | ~8.8 ms | ~8.7 ms |
| Processes  | ~6.3 ms | ~6.2 ms |

NetBSD's JNA column requires pkgsrc's `java-jna` for the native `libjnidispatch`; without it, OSHI's JNA implementation falls back to the command-line path the native-free provider uses. Only `CpuTicks`, one `kern.cp_time` sysctl per processor, is dominated by the native calls, and FFM's lower per-call overhead shows there. The other benchmarks spend their time outside the binding, so the two implementations are indistinguishable. Same nested-VM caveat as FreeBSD.

### OpenBSD

| Benchmark  | FFM     | JNA     |
|------------|---------|---------|
| CpuTicks   | ~9 µs   | ~17 µs  |
| FileStore  | ~118 ms | ~117 ms |
| Memory     | ~35 ms  | ~35 ms  |
| NetworkIF  | ~23 ms  | ~22 ms  |
| Processes  | ~30 ms  | ~30 ms  |

Most OpenBSD figures are dominated by command output (`vmstat`, `df`, `netstat`, `ps`), so the two implementations are indistinguishable outside `CpuTicks`. `Processes` fell from ~320 ms in 7.8.1 to ~30 ms, once a listing stopped running a command for each process ([#3934](https://github.com/oshi/oshi/pull/3934)) and a third `ps` to count threads ([#3970](https://github.com/oshi/oshi/pull/3970)); NetBSD's fell from ~27 ms to ~6 ms with the first of those. Same nested-VM caveat as FreeBSD.

### Solaris (illumos)

| Benchmark  | FFM     | JNA     |
|------------|---------|---------|
| CpuTicks   | ~12 µs  | ~137 µs |
| FileStore  | ~61 ms  | ~59 ms  |
| Memory     | ~7 ms   | ~7 ms   |
| NetworkIF  | ~298 µs | ~363 µs |
| Processes  | ~1 ms   | ~1.1 ms |

Solaris (illumos) shows the largest FFM advantage on `CpuTicks` (~10x faster) because every CPU-tick read crosses a `libkstat`/`kstat2` boundary, and JNA's per-call marshalling cost dominates the workload. The gap was ~100x until 7.9.0, when the JNA backend began walking the kstat chain by pointer instead of building a structure for every entry ([#3977](https://github.com/oshi/oshi/pull/3977)). `Processes` fell from ~200–300 ms to ~1 ms in 7.8.0, when `getProcesses()` stopped launching a `getent` process for every process's user and group name already in `/etc/passwd` and `/etc/group` ([#3890](https://github.com/oshi/oshi/pull/3890)); Linux and AIX shared the fix. Same nested-VM caveat as FreeBSD.

### AIX

| Benchmark  | FFM     | JNA     |
|------------|---------|---------|
| CpuTicks   | ~63 µs  | ~58 µs  |
| FileStore  | ~144 ms | ~144 ms |
| Memory     | ~116 µs | ~185 µs |
| NetworkIF  | ~68 µs  | ~65 µs  |
| Processes  | ~10 ms  | ~11 ms  |

AIX shows no FFM advantage on `CpuTicks` since 7.9.0. Every read is a `libperfstat` call, and the JNA backend had marshalled every field of every processor's structure, which made it about 100 times slower than FFM until it began reading only the fields OSHI uses ([#3979](https://github.com/oshi/oshi/pull/3979)). `FileStore` is bottlenecked on filesystem stat() calls and is insensitive to native-binding overhead. `NetworkIF` reads its counters from `libperfstat` and each interface's status from its flags; 7.8.1 ran `ifconfig` for the status instead, which took ~14 ms ([#3932](https://github.com/oshi/oshi/pull/3932)). AIX runs on cfarm119 (shared real hardware via SSH, OpenJ9 JDK 25), so numbers are more stable than the nested-VM platforms above but noisier than the dedicated GitHub Actions runners.

### Running benchmarks yourself

The numbers above were collected on CI runners, which may differ significantly from your hardware and workload (e.g., number of running processes, mounted file stores, or network interfaces). Each release from 7.8.1 on publishes the benchmarks as a runnable jar, on Maven Central as `com.github.oshi:oshi-benchmark` and attached to the [GitHub release](https://github.com/oshi/oshi/releases), so measuring your own system needs only JDK 25+ and no build:

```sh
VERSION=7.8.1
curl -LO https://repo1.maven.org/maven2/com/github/oshi/oshi-benchmark/$VERSION/oshi-benchmark-$VERSION.jar
java -jar oshi-benchmark-$VERSION.jar -wi 5 -i 10 -f 3
```

The [oshi-benchmark README](oshi-benchmark/README.md) covers running individual benchmarks, JMH options, the memory footprint report, NetBSD's JNA setup, the CI workflow's inputs, and building the jar from source.

## CPU/memory trade-offs

OSHI avoids caching large amount of information, leaving caching to the user.  Limited use of caching is employed in many classes using Memoized suppliers in instance fields, thus avoiding repeated operating system calls.

Users with memory constraints can ensure the existing cached information is disposed of by using a new instance of `SystemInfo` and the subordinate classes when collecting data.

### Reusing vs. recreating `SystemInfo` when polling

A monitoring agent that samples the same metrics repeatedly should **hold a single `SystemInfo` and its subordinate objects** rather than constructing a new `SystemInfo` for each poll. Realistic poll intervals are far longer than the sub-second memoizer TTL, so the memoizer does not help *across* polls; the trade-off is the CPU to reconstruct the object graph each poll versus the memory retained by holding it.

The dominant reconstruction cost is the `CentralProcessor` (CPU topology and identifier queries). Reading CPU load ticks once per poll, measured by `ReuseVsRecreateBenchmark` with memoization disabled:

| Platform | Recreate per poll | Reuse (held) per poll | Retained if held |
|----------|------------------:|----------------------:|-----------------:|
| Windows  | 6.5 ms  | 255 µs  | 4.1 KB |
| macOS    | 7.4 ms  | 2.8 µs  | 8.6 KB |
| Linux    | 2.4 ms  | 16.9 µs | 5.4 KB |

Reconstructing costs milliseconds per poll (6–7 ms on Windows, where CPU identity comes from WMI/registry, and on macOS) for a few KB of retained memory saved — a strongly favorable trade for CPU-derived metrics. Two caveats:

- **Available memory does not benefit:** recreate ≈ reuse on all platforms (`GlobalMemory` is cheap to construct), so the win is specific to the `CentralProcessor`.
- **The process list does not benefit:** `getProcesses()` is a live full query (5–17 ms and 1–16 MB allocated per poll on these platforms, reused or not). To track specific processes, hold the individual `OSProcess` objects and call `updateAttributes()` rather than re-querying the whole list (see below).

Holding a `SystemInfo` and one snapshot of *every* subsystem it returns (measured by `MonitoringFootprintReport`) retains roughly **150–400 KB** on the CI runners (149 KB on Linux, 247 KB on Windows, 387 KB on macOS), much of it the process-list snapshot, which grows with the number of processes; the persistent hardware/OS caches alone are under ~160 KB. Applications with tight memory constraints can release even that by discarding the `SystemInfo` between collections, paying the reconstruction cost above.

## Updating statistics on objects in a list

Many of the individual objects returned by lists, such as `OSProcess`, `NetworkIF`, `OSFileStore`, and others, have an `updateAttributes()` method that operates only on that object. These are intended for use primarily if that individual process is the only one being monitored/updated.  In many cases, the entire list must be queried to provide the information, so users updating multiple objects in a list should simply re-query the entire list once and then correlate the new set of results to the old ones in their own application.

## Connections and their owning processes

`InternetProtocolStats.getConnections()` reports the process that owns each connection. On Linux and macOS, finding it means examining every open descriptor of every process, which costs far more than listing the connections themselves, and grows with the number of processes. A caller that does not use `IPConnection.getowningProcessId()`, such as one counting connections by state, should call `getConnections(false)`. On Linux that skips the descriptor scan; on macOS it reads the kernel's connection tables instead, and also lists connections of processes the caller cannot inspect. On an M2 Max with about 1,050 processes and 270 connections (median of 30 calls), `getConnections()` took 92.5 ms with JNA and 5.4 ms with FFM, and `getConnections(false)` about 0.4 ms with either. Windows reports the owner with the connection list, so the flag makes no difference there.

## Windows performance counters

OSHI attempts to read process and thread information from the registry base key HKEY_PERFORMANCE_DATA in preference to performance counters for performance reasons. This approach may cause problems with localization and can be disabled in the configuration file, or by calling `GlobalConfig.set(GlobalConfig.OSHI_OS_WINDOWS_HKEYPERFDATA, false);` shortly after startup (at least before querying process lists).

Some users may choose to disable performance counters in their registry for performance reasons (e.g., gaming). Log warnings when detecting these disabled counters can be confusing. If your application does not use any information from these classes of performance counters, you can suppress these log warnings by calling `GlobalConfig.set(GlobalConfig.OSHI_OS_WINDOWS_PERFOS_DISABLED, true);`, `GlobalConfig.set(GlobalConfig.OSHI_OS_WINDOWS_PERFPROC_DISABLED, true);`, and/or `GlobalConfig.set(GlobalConfig.OSHI_OS_WINDOWS_PERFDISK_DISABLED, true);`.

## Windows process command lines

On Windows, process command lines are only available in WMI and require a significant WMI overhead unless OSHI is running with elevated
permissions or the process is owned by the same user.

By default, command lines are not pre-fetched in `OSProcess` objects, and are populated by a single query for each process, assuming command line queries will be done ad-hoc by a user.

If your application requires updating more than a few command lines owned by other users, CPU performance can be significantly improved by fetching and caching the entire list of command line results. This must be enabled in the configuration file, or by calling `GlobalConfig.set(GlobalConfig.OSHI_OS_WINDOWS_COMMANDLINE_BATCH, true);` shortly after startup (at least before the first command line query).

## Windows suspended processes

On Windows, determining if a process is suspended requires querying the state of its threads.

By default, all Windows processes are presented as "Running". If your application requires knowing which processes are suspended, collecting the thread details works best for ad hoc requests. To query all processes, it is more efficient (but still slow) to query thread performance counters. This must be enabled in the configuration file, or by calling `GlobalConfig.set(GlobalConfig.OSHI_OS_WINDOWS_PROCSTATE_SUSPENDED, true);` shortly after startup (at least before the first instantiation of the Operating System class).

## Windows WMI query COM initialization

Because OSHI does not know whether COM has been initialized externally, each WMI query requires initializing and uninitializing COM.  Each WMI query's response time can be improved by about 3 to 5 milliseconds by having your application do the necessary COM initialization and extending OSHI's `WmiQueryHandler` with a version that omits that overhead.  The `UserComInit` and `WmiNoComInitQueryHandler` classes in the `oshi-demo` artifact demonstrate this capability, and can be further customized.

## Physical device latency

Updates of statistics on disks, filestores, USB devices, and some network information may incur physical device or network latency and respond more slowly than other native calls.  Periodic polling for updates should generally be less frequent than OS-kernel based statistics such as CPU and memory. Also see the discussion above regarding disk performance counters; if only unchanging disk statistics are required then disabling the querying of PerfDisk counters will slightly improve performance.

On Linux, `getFileStores()` calls `statvfs()` for each mount, which can block indefinitely on a `hard`-mounted NFS filesystem whose server is unreachable (the default mount option has no timeout). To avoid this, OSHI probes each NFS server's reachability (TCP port 2049, 2-second timeout) in parallel before calling `statvfs()`, and returns a zero-valued file store for unreachable mounts rather than hanging. This adds a single, short TCP connect for reachable NFS mounts and does not affect local filesystems or `localOnly` queries. The probe can be disabled with `GlobalConfig.set(GlobalConfig.OSHI_OS_LINUX_FILESYSTEM_CHECKNFS, false);` (or the equivalent property) if you handle NFS timeouts externally.
