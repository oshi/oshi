# 7.9.2 (in progress)

##### Bug Fixes and Improvements

* [#4079](https://github.com/oshi/oshi/pull/4079): Fixed `FormatUtil.formatBytes()` and `formatValue()` printing a whole unit in the lower unit for values just below the next one, such as "1024.0 KiB" for 1048575 bytes and "1000.0 KHz" for 999950 Hz; these now read "1.0 MiB" and "1.0 MHz" - [@baimocn](https://github.com/baimocn).

* [#4061](https://github.com/oshi/oshi/pull/4061): Fixed the time zone offset in `ApplicationInfo.getTimestamp()` on macOS - [@naslouby-salahe](https://github.com/naslouby-salahe).
* [#4062](https://github.com/oshi/oshi/pull/4062),
  [#4063](https://github.com/oshi/oshi/pull/4063): Fixed RPM build times and fileset build weeks returned by `ApplicationInfo.getTimestamp()` on AIX - [@naslouby-salahe](https://github.com/naslouby-salahe).
* [#4064](https://github.com/oshi/oshi/pull/4064): Fixed `getInstalledApplications()` listing removed but not purged packages on dpkg systems - [@naslouby-salahe](https://github.com/naslouby-salahe).
* [#4066](https://github.com/oshi/oshi/pull/4066),
  [#4067](https://github.com/oshi/oshi/pull/4067): Fixed battery `getPowerUsageRate()` and `getAmperage()`: negative readings are kept on Linux, discharge is negative and the units are right on OpenBSD and Solaris, and an unknown rate reads 0 on Windows. OpenBSD and Solaris also report external power, charging and time remaining correctly - [@naslouby-salahe](https://github.com/naslouby-salahe), [@dbwiddis](https://github.com/dbwiddis).
* [#4071](https://github.com/oshi/oshi/pull/4071): Fixed `OSFileStore.getLabel()` on Linux for file systems mounted more than once, such as btrfs subvolumes - [@glime32](https://github.com/glime32).
* [#4074](https://github.com/oshi/oshi/pull/4074): Fixed `TcpStats` on macOS: `getConnectionsEstablished()` could read 0 on macOS 27, and `getInErrors()` could read about 4 billion without elevated permissions - [@mansur-akhmadi](https://github.com/mansur-akhmadi).
* [#4076](https://github.com/oshi/oshi/pull/4076): Fixed `SoundCard.getName()` on Linux returning another card's name when card IDs share a prefix - [@naslouby-salahe](https://github.com/naslouby-salahe).
* [#4080](https://github.com/oshi/oshi/pull/4080): Fixed `ParseUtil.parseDecimalMemorySizeToBinary()` for padded and blank inputs - [@xujiantop-crypto](https://github.com/xujiantop-crypto).
* [#4081](https://github.com/oshi/oshi/pull/4081): Fixed `EdidUtil.getSerialNo()` showing serial bytes other than ASCII letters and digits as Katakana or Hangul characters rather than as hex - [@naslouby-salahe](https://github.com/naslouby-salahe).
* [#4082](https://github.com/oshi/oshi/pull/4082): Fixed `OSProcess.getArguments()` on Linux and BSD, and `getCommandLine()` on Linux, for arguments that are empty or contain a line break - [@matrixlolz](https://github.com/matrixlolz).
* [#4086](https://github.com/oshi/oshi/pull/4086): Fixed `getSystemBootTime()` on Windows returning the time of a later power event instead of the boot - [@Noamcelermajer](https://github.com/Noamcelermajer).
* [#4089](https://github.com/oshi/oshi/pull/4089): Fixed `ParseUtil.parseHyphenatedIntList()` so malformed or placeholder range tokens no longer fabricate `0` or parse invalid bounds - [@xujiantop-crypto](https://github.com/xujiantop-crypto).
* [#4090](https://github.com/oshi/oshi/pull/4090): Fixed `ParseUtil.parseRouteDestination()` to normalize negative prefix lengths to `-1` - [@xujiantop-crypto](https://github.com/xujiantop-crypto).
* [#4096](https://github.com/oshi/oshi/pull/4096): Fixed `OSProcess.getPath()` and `getArguments()` on NetBSD sometimes being empty for the current process while it was starting a command - [@dbwiddis](https://github.com/dbwiddis).

# 7.9.0 (2026-12-13), 7.9.1 (2026-12-26)

##### New Features

* [#3962](https://github.com/oshi/oshi/pull/3962),
  [#3964](https://github.com/oshi/oshi/pull/3964): Added `OperatingSystem.getAvailableUpdates()`, listing the updates to installed applications that the package manager already knows about, and when it last checked, without refreshing anything or contacting a repository. Supported on Linux with apt, dnf, zypper, apk and pacman, on FreeBSD and DragonFly BSD with pkg, on NetBSD with pkgin, and on Solaris and illumos with IPS, with security updates identified for apt, dnf, pkg and pkgin - [@dbwiddis](https://github.com/dbwiddis).
* [#3966](https://github.com/oshi/oshi/pull/3966): Added `CentralProcessor.createStatsSession()`, returning a `CpuStats` session for polling load ticks, current frequencies, context switches and interrupts. On Windows the session keeps its performance counter queries open between reads instead of setting them up on every call - [@dbwiddis](https://github.com/dbwiddis).
* [#3967](https://github.com/oshi/oshi/pull/3967),
  [#3968](https://github.com/oshi/oshi/pull/3968): Added `InternetProtocolStats.getConnections(boolean includeOwningProcess)`. On Linux and macOS, passing `false` skips looking up each connection's owning process, which examines every open descriptor of every process; macOS reads the kernel's connection tables instead, which also list connections of processes the caller cannot inspect. Other platforms ignore the flag for now. `oshi-metrics` now counts connections this way - [@dbwiddis](https://github.com/dbwiddis).

##### Behavior Changes

* [#3965](https://github.com/oshi/oshi/pull/3965): On Windows 8 and later, `CentralProcessor.getCurrentFreq()` reads the processor performance counters instead of running a WMI query. It reports turbo frequencies above the maximum from the change since the previous call, so the first call, and a call more than 10 seconds after the previous one, report at most the maximum frequency - [@dbwiddis](https://github.com/dbwiddis).
* [#3983](https://github.com/oshi/oshi/pull/3983): `oshi-demo` uses Jackson 3 (`tools.jackson.core:jackson-databind`) and requires JDK 17+. Its JSON output lists properties alphabetically, and the HTTP server demo can serialize `Display.getCurrentMode()` - [@dbwiddis](https://github.com/dbwiddis).
* [#4048](https://github.com/oshi/oshi/pull/4048): `getSystemBootTime()` returns 0 when the boot time cannot be determined, rather than the current time, and always returns the value it first returned; where the operating system reports none, or one in the future or before 1970 as DragonFly BSD 6.4.2 can, it is derived from the uptime or the oldest running process. `getSystemUptime()` never decreases between calls, even if the clock is set back - [@dbwiddis](https://github.com/dbwiddis).
* [#4058](https://github.com/oshi/oshi/pull/4058): On macOS, `OSProcess.getEnvironmentVariables()` returns only the environment the process was given. The strings the kernel adds after it, such as `executable_file`, `dyld_file` and `ptr_munge`, are no longer in the map - [@DaniilPak](https://github.com/DaniilPak).

##### Bug Fixes and Improvements

* [#3965](https://github.com/oshi/oshi/pull/3965): On Windows, performance counter queries over many instances (processors, disks, processes, threads, GPU engines) read each counter for every instance in one call instead of adding a counter per instance - [@dbwiddis](https://github.com/dbwiddis).
* [#3969](https://github.com/oshi/oshi/pull/3969): Fixed `IPConnection.getTransmitQueue()` and `getReceiveQueue()` on macOS to report the bytes waiting to be sent and received, as `netstat` does, rather than the listen queue lengths. Linux `NetworkIF` counters other than `getInDrops()` are now read from `/proc/net/dev` - [@dbwiddis](https://github.com/dbwiddis).
* [#3970](https://github.com/oshi/oshi/pull/3970),
  [#3973](https://github.com/oshi/oshi/pull/3973),
  [#3974](https://github.com/oshi/oshi/pull/3974),
  [#3975](https://github.com/oshi/oshi/pull/3975): On FreeBSD, OpenBSD, NetBSD and DragonFly BSD, process listings, network interfaces, disks, memory, swap, processor, file descriptor and TCP/UDP statistics run far fewer commands, sharing one `ps`, `netstat`, `ifconfig`, `iostat`, `vmstat -s` or `sysctl` run among the values read together, or memoizing them for the default expiration. Fixed `OSProcess.getKernelTime()` plus `getUserTime()` decreasing on NetBSD, OpenBSD and DragonFly BSD when an update first splits `ps`'s total - [@dbwiddis](https://github.com/dbwiddis).
* [#3971](https://github.com/oshi/oshi/pull/3971),
  [#3972](https://github.com/oshi/oshi/pull/3972),
  [#3976](https://github.com/oshi/oshi/pull/3976),
  [#3977](https://github.com/oshi/oshi/pull/3977),
  [#3979](https://github.com/oshi/oshi/pull/3979),
  [#3980](https://github.com/oshi/oshi/pull/3980): Solaris, illumos and AIX run far fewer commands. On Solaris and illumos, the FFM backend reads process arguments and environment from the process's address space instead of running `pargs`, `getBitness()`, the open-file limits and `getAffinityMask()` no longer run `pflags`, a second `plimit` or `psrinfo` for each process, and context switches, interrupts, swap pages and thread counts read kstat and `psinfo`. On AIX, `getProcess(pid)` queries only that process, `getProcessCount()` no longer reads every process's statistics, and the JNA backend reads only the `libperfstat` fields it uses, making `getProcessorCpuLoadTicks()` about 100 times faster. On both, `getDiskStores()` reads each disk's model, serial number and partitions only when the set of disks changes. Fixed Solaris `getTCPv4Stats().getInErrors()` reporting 0, and `getCurrentFreq()` and `getMaxFreq()` returning -1 on the FFM backend and on illumos when processor IDs do not start at 0 - [@dbwiddis](https://github.com/dbwiddis).
* [#3988](https://github.com/oshi/oshi/pull/3988): A command stopped at the `oshi.util.command.timeout` no longer holds its caller for as long as a child it left behind keeps its output open, which on AIX meant a shell's background child could hold a call open long past the timeout - [@dbwiddis](https://github.com/dbwiddis).
* [#3990](https://github.com/oshi/oshi/pull/3990),
  [#3992](https://github.com/oshi/oshi/pull/3992): Windows process and thread performance data reads English counter names through `HKEY_PERFORMANCE_TEXT`, and the FFM backend's predefined registry handles match the Win32 SDK - [@eastmadc](https://github.com/eastmadc).
* [#3991](https://github.com/oshi/oshi/pull/3991): `ParseUtil.getTextBetweenStrings()` returns an empty string instead of throwing when the after marker is present in the text only at or before the before marker - [@amalsaidov](https://github.com/amalsaidov).
* [#3993](https://github.com/oshi/oshi/pull/3993): On Windows, the FFM backend reads a `REG_MULTI_SZ` registry value whose last string lacks its terminator instead of returning nothing - [@eastmadc](https://github.com/eastmadc).
* [#3998](https://github.com/oshi/oshi/pull/3998): Added the `SystemReport` demo to `oshi-demo`, run with `jbang report@oshi/oshi`, printing the same full system report as the `SystemInfoTest` classes, and descriptions for the jbang aliases listed by `jbang alias list oshi/oshi` - [@dbwiddis](https://github.com/dbwiddis).
* [#4006](https://github.com/oshi/oshi/pull/4006): Fixed `getPowerSources()` on OpenBSD reporting one battery's readings on another whose device name is a prefix of it, such as `acpibat1` and `acpibat10` ([#4002](https://github.com/oshi/oshi/issues/4002)) - [@MarioZhang420](https://github.com/MarioZhang420).
* [#4007](https://github.com/oshi/oshi/pull/4007): Fixed `getInstalledApplications()` on macOS decoding an escaped entity such as `&amp;lt;` to `<` instead of `&lt;`, and letting a nested `<dict>` in an application's entry overwrite its fields or split it into extra entries ([#3999](https://github.com/oshi/oshi/issues/3999)) - [@PohpeDJH](https://github.com/PohpeDJH).
* [#4008](https://github.com/oshi/oshi/pull/4008): Fixed `getGraphicsCards()` on Linux attributing another card's driver and metrics to a GPU when the host has more than one PCI domain ([#4000](https://github.com/oshi/oshi/issues/4000)) - [@ifaizk5](https://github.com/ifaizk5).
* [#4011](https://github.com/oshi/oshi/pull/4011): Fixed `getPhysicalMemory()` on AIX dropping a DIMM block that lacks a `Physical Location:` line ([#4001](https://github.com/oshi/oshi/issues/4001)) - [@jimi-21](https://github.com/jimi-21).
* [#4013](https://github.com/oshi/oshi/pull/4013): Fixed `getDnsServers()` reading a `resolv.conf` line such as `nameserverfoo 1.2.3.4` as a name server; the keyword must be followed by a space or tab - [@ifaizk5](https://github.com/ifaizk5).
* [#4016](https://github.com/oshi/oshi/pull/4016): Fixed `CgroupInfo.isContainerized()` on Linux reporting a host process as containerized when its systemd unit name starts with `docker-`, such as `docker-registry.service` - [@ifaizk5](https://github.com/ifaizk5).
* [#4017](https://github.com/oshi/oshi/pull/4017): Fixed `ParseUtil.parseStringToLongArray()` returning a negative number for a value at or above 2^63, such as an unsigned 64-bit counter read from `/proc`, instead of saturating at `Long.MAX_VALUE` ([#4005](https://github.com/oshi/oshi/issues/4005)) - [@AbsSadhu](https://github.com/AbsSadhu).
* [#4018](https://github.com/oshi/oshi/pull/4018): `SystemInfoHelper.printProcessor()` prints a per-core cache as `(per core)` rather than labelling it the P-core's or the E-core's, which was backwards for the L1 instruction and L2 caches of a hybrid Intel CPU ([#4004](https://github.com/oshi/oshi/issues/4004)) - [@dbwiddis](https://github.com/dbwiddis).
* [#4021](https://github.com/oshi/oshi/pull/4021): On Linux, fixed every logical processor getting the same number when `oshi.util.sys.path` contains a digit, and `getCurrentFreq()` on s390 reporting one processor's rated frequency as the next one's current frequency - [@ifaizk5](https://github.com/ifaizk5).
* [#4026](https://github.com/oshi/oshi/pull/4026): Fixed `getAvailableUpdates()` on Linux dropping a dnf update that follows a wrapped package name whose continuation line is missing, such as the next ordinary entry or the next wrapped entry ([#4004](https://github.com/oshi/oshi/issues/4004)) - [@baimocn](https://github.com/baimocn).
* [#4028](https://github.com/oshi/oshi/pull/4028): Fixed `OSProcess.getPath()` on Linux cutting a path short when a directory or file name in it contains ` (deleted)` - [@ifaizk5](https://github.com/ifaizk5).
* [#4031](https://github.com/oshi/oshi/pull/4031): On Linux, fixed `getFanSpeeds()` returning no fans when the driver leaves out the first fan's file, `getCpuVoltage()` returning 0 on chips that report Vcore on `in0` rather than `in1`, and `getCpuTemperature()` returning 0 when the preferred thermal zone has no reading but another zone does ([#4004](https://github.com/oshi/oshi/issues/4004)) - [@emreekiziltoprak](https://github.com/emreekiziltoprak).
* [#4034](https://github.com/oshi/oshi/pull/4034): On Linux distributions without `os-release` or `lsb-release`, `getFamily()` reads `centos-release` and names the family for SUSE, SME Server, Mandrake and several more release files correctly ([#4004](https://github.com/oshi/oshi/issues/4004)) - [@dbwiddis](https://github.com/dbwiddis).
* [#4038](https://github.com/oshi/oshi/pull/4038): Fixed `ParseUtil.byteArrayToFloat()` returning a wrong sign or magnitude when `fpBits` is 31 or more - [@vutientrinh](https://github.com/vutientrinh).
* [#4039](https://github.com/oshi/oshi/pull/4039): Fixed `ParseUtil.parseHertz()` and `parseMultipliedToLongs()` returning one less than the exact value for some decimals, such as 4099999999 for a processor named `@ 4.10GHz` - [@ItsDeadlyProgrammer](https://github.com/ItsDeadlyProgrammer).
* [#4041](https://github.com/oshi/oshi/pull/4041),
  [#4044](https://github.com/oshi/oshi/pull/4044): Fixed `EdidUtil.getTimingDescriptor()` and `EdidUtil.getDescriptorRangeLimits()` reporting negative values, such as `-61MHz` for a 594 MHz pixel clock and `-112` for a 144 Hz maximum vertical rate, because unsigned EDID fields were read as signed, and ignoring the EDID 1.4 offset flags, so a 360 Hz monitor was reported with a maximum vertical rate of 105 Hz; the range limits now give the horizontal rates in kHz - [@vutientrinh](https://github.com/vutientrinh).
* [#4043](https://github.com/oshi/oshi/pull/4043): Fixed `OSProcess.getEnvironmentVariables()` on Linux, FreeBSD and Windows returning a `null` key for an environment string without `=`, and on Linux and FreeBSD an empty key for one that starts with `=` - [@sharanggupta](https://github.com/sharanggupta).
* [#4045](https://github.com/oshi/oshi/pull/4045): Fixed `getInstalledApplications()` on macOS showing XML escapes such as `&amp;` in an application's Get Info String, and joining its lines without a break - [@dbwiddis](https://github.com/dbwiddis).
* [#4046](https://github.com/oshi/oshi/pull/4046): On Windows, a WMI query that fails with an unexpected COM error is logged as a one-line warning giving the error code and message, without a stack trace, and the FFM implementation no longer logs a warning with a stack trace when a registry string array cannot be read - [@dbwiddis](https://github.com/dbwiddis).
* [#4047](https://github.com/oshi/oshi/pull/4047): Fixed `getSystemBootTime()` on Windows with the FFM implementation ignoring the event log service's start event, so with Fast Startup it could report an earlier boot than the JNA implementation - [@dbwiddis](https://github.com/dbwiddis).
* [#4049](https://github.com/oshi/oshi/pull/4049): Fixed battery capacity from `getPowerSources()` on OpenBSD, and `HWDiskStore.getTransferTime()` on FreeBSD, OpenBSD and NetBSD, reading one low for some decimals; FreeBSD and NetBSD disk byte counts are now rounded rather than truncated ([#4042](https://github.com/oshi/oshi/issues/4042)) - [@enezmeric](https://github.com/enezmeric).
* [#4051](https://github.com/oshi/oshi/pull/4051): Fixed NetBSD swap page counters returning zero above `Integer.MAX_VALUE` ([#4042](https://github.com/oshi/oshi/issues/4042)) - [@ayush12102004](https://github.com/ayush12102004).
* [#4052](https://github.com/oshi/oshi/pull/4052): Fixed `getCpuTemperature()` on Linux reporting a below-zero Raspberry Pi firmware temperature, such as `-5.2` from `temp=-5.2'C`, as positive, and `getCpuVoltage()` returning 0 when that temperature is exactly 0 ([#4042](https://github.com/oshi/oshi/issues/4042)) - [@abhilashp44](https://github.com/abhilashp44).
* [#4053](https://github.com/oshi/oshi/pull/4053): Fixed `getGraphicsCards()` and `getSoundCards()` on Windows throwing an exception when a device's registry entry cannot be read; that device is now skipped and the rest are returned ([#4042](https://github.com/oshi/oshi/issues/4042)) - [@abhilashp44](https://github.com/abhilashp44).
* [#4054](https://github.com/oshi/oshi/pull/4054): Fixed `ParseUtil.parseByteArrayToStringMap()` and `parseCharArrayToStringMap()` keeping a final entry that has no terminating null and may be cut short, such as a truncated environment variable; `getEnvironmentVariables()` now drops it as macOS already did ([#4042](https://github.com/oshi/oshi/issues/4042)) - [@enezmeric](https://github.com/enezmeric).

# 7.8.0 (2026-11-15), 7.8.1 (2026-11-27), 7.8.2 (2026-12-05)

OSHI no longer supports the optional `jLibreHardwareMonitor` dependency for Windows sensors. Recommending it was a mistake. With it on the class path, a JVM does not exit after `main` returns. The DLL it bundles uses a kernel driver that Microsoft Defender flags as a hacking tool. On some hosts it returns no data ([#3707](https://github.com/oshi/oshi/issues/3707)). Its maintainer has not responded to any of these reports. Remove it from your build and run [LibreHardwareMonitor](https://github.com/LibreHardwareMonitor/LibreHardwareMonitor) with its web server on instead; see the [FAQ](FAQ.md#reading-librehardwaremonitor-095-and-later).

`oshi-benchmark` is published to Maven Central again, as a runnable jar: `java -jar oshi-benchmark-7.8.1.jar` runs the JNA and FFM benchmarks on JDK 25 or later, with nothing to build.

##### New Features

* [#3855](https://github.com/oshi/oshi/pull/3855),
  [#3856](https://github.com/oshi/oshi/pull/3856),
  [#3858](https://github.com/oshi/oshi/pull/3858),
  [#3859](https://github.com/oshi/oshi/pull/3859): `HWDiskStore.getBackingStores()` lists the disks, partitions or file stores a layered disk is built on, so a caller can tell which entries in `getDiskStores()` duplicate the capacity and I/O of others. Reported on Linux, macOS and Windows - [@dbwiddis](https://github.com/dbwiddis).
* [#3880](https://github.com/oshi/oshi/pull/3880),
  [#3895](https://github.com/oshi/oshi/pull/3895): `OperatingSystem.getInstalledApplications()` now lists installed packages on Alpine and Arch Linux, FreeBSD, DragonFly BSD, OpenBSD, NetBSD, Solaris and illumos - [@dbwiddis](https://github.com/dbwiddis).

##### Behavior Changes

* [#3856](https://github.com/oshi/oshi/pull/3856),
  [#3861](https://github.com/oshi/oshi/pull/3861): On native-free Linux, `getDiskStores()` matches the JNA and FFM implementations: it lists device-mapper (LVM, LUKS, multipath), md RAID and other virtual block devices, a partition's identification is its device path such as `/dev/sda1`, and a model or serial that sysfs does not provide is `unknown` - [@dbwiddis](https://github.com/dbwiddis).
* [#3858](https://github.com/oshi/oshi/pull/3858): On macOS, `HWDiskStore.getDiskType()` reports `Virtual` for an APFS container and a disk image, which previously reported `Unknown` and `Removable` - [@dbwiddis](https://github.com/dbwiddis).
* [#3885](https://github.com/oshi/oshi/pull/3885),
  [#3890](https://github.com/oshi/oshi/pull/3890): `OperatingSystem.getServices()` lists launchd jobs by label on macOS, including those in `/Library` and `~/Library/LaunchAgents`, instead of every child process of launchd; and on Solaris reports each online SMF service as running with the process ID of its first process, instead of as stopped alongside an entry for each process - [@dbwiddis](https://github.com/dbwiddis).
* [#3896](https://github.com/oshi/oshi/pull/3896): On Windows, `HWDiskStore.getPartitions()` includes partitions without a drive letter, such as the EFI system and recovery partitions, with an empty mount point - [@dbwiddis](https://github.com/dbwiddis).
* [#3898](https://github.com/oshi/oshi/pull/3898): `OperatingSystem.getInstalledApplications()` returns an unmodifiable list on every platform, as it already did on macOS - [@dbwiddis](https://github.com/dbwiddis).
* [#3905](https://github.com/oshi/oshi/pull/3905): Windows `Sensors` reads LibreHardwareMonitor 0.9.5 and later through the application's web server when `oshi.os.windows.lhm.url` is set, since those versions no longer publish to WMI, and no longer reads the `jLibreHardwareMonitor` dependency - [@dbwiddis](https://github.com/dbwiddis).
* [#3925](https://github.com/oshi/oshi/pull/3925): On Linux ARM without a `model name` in `/proc/cpuinfo`, `ProcessorIdentifier.getName()` names the core from its implementer and part, such as `Cortex-A72`, as `lscpu` does, instead of the board from the device tree, which remains the fallback for a core not in that table; the board is still reported by `ComputerSystem` and `Baseboard` - [@huber-and](https://github.com/huber-and).
* [#3956](https://github.com/oshi/oshi/pull/3956): On macOS, `HWDiskStore.updateAttributes()` no longer rebuilds the disk's partition list, so a volume mounted since the listing is picked up by `getDiskStores()` rather than by an update, as on Linux and Windows - [@dbwiddis](https://github.com/dbwiddis).

##### Bug Fixes and Improvements

* [#3873](https://github.com/oshi/oshi/pull/3873),
  [#3874](https://github.com/oshi/oshi/pull/3874),
  [#3876](https://github.com/oshi/oshi/pull/3876),
  [#3880](https://github.com/oshi/oshi/pull/3880),
  [#3896](https://github.com/oshi/oshi/pull/3896),
  [#3899](https://github.com/oshi/oshi/pull/3899): Fixed disk, partition and volume group reporting: Linux with a custom `oshi.util.dev.path`, mount points containing spaces or bind mounts, and disks, USB devices and volume groups without libudev (Alpine, distroless); disklabel partition mount points on NetBSD and OpenBSD; `getDiskType()` on FreeBSD; and `getLogicalVolumeGroups()` on AIX, which reported none - [@dbwiddis](https://github.com/dbwiddis).
* [#3862](https://github.com/oshi/oshi/pull/3862),
  [#3863](https://github.com/oshi/oshi/pull/3863),
  [#3879](https://github.com/oshi/oshi/pull/3879),
  [#3881](https://github.com/oshi/oshi/pull/3881),
  [#3890](https://github.com/oshi/oshi/pull/3890),
  [#3892](https://github.com/oshi/oshi/pull/3892),
  [#3902](https://github.com/oshi/oshi/pull/3902): Improved `CentralProcessor`: identification and caches on IBM Z (s390x), processor caches on Solaris and illumos, 64-bit detection on ARM, RISC-V and POWER, P-core and E-core efficiency on Intel hybrid processors, IRQ, SoftIRQ and Steal ticks on AIX, NUMA nodes on FreeBSD and NetBSD, feature flags on Solaris without `dmesg`, and stepping and processor ID on ARM64 Windows - [@dbwiddis](https://github.com/dbwiddis).
* [#3881](https://github.com/oshi/oshi/pull/3881),
  [#3884](https://github.com/oshi/oshi/pull/3884),
  [#3886](https://github.com/oshi/oshi/pull/3886),
  [#3887](https://github.com/oshi/oshi/pull/3887),
  [#3891](https://github.com/oshi/oshi/pull/3891): Fixed `getPowerSources()` and `Sensors`: external power and battery time remaining on Linux, battery capacity in mAh on Apple Silicon, Windows desktops reporting a placeholder battery and multi-battery systems only the first, Windows CPU temperature and fan speeds from Open or Libre Hardware Monitor, Raspberry Pi fans, and NetBSD, which reported nothing - [@dbwiddis](https://github.com/dbwiddis).
* [#3857](https://github.com/oshi/oshi/pull/3857),
  [#3881](https://github.com/oshi/oshi/pull/3881),
  [#3884](https://github.com/oshi/oshi/pull/3884),
  [#3885](https://github.com/oshi/oshi/pull/3885),
  [#3891](https://github.com/oshi/oshi/pull/3891),
  [#3894](https://github.com/oshi/oshi/pull/3894),
  [#3899](https://github.com/oshi/oshi/pull/3899): Improved hardware identification: Amazon EC2 Nitro virtual machines; board identity and graphics cards on Linux from the devicetree and DRM; firmware, baseboard, disk serial numbers and sound cards on Apple Silicon; Metal support in macOS `GraphicsCard.getVersionInfo()`; graphics cards on NetBSD; sound cards on FreeBSD and DragonFly BSD; and memory modules on Solaris and illumos x86 without `dmidecode` - [@dbwiddis](https://github.com/dbwiddis).
* [#3885](https://github.com/oshi/oshi/pull/3885),
  [#3886](https://github.com/oshi/oshi/pull/3886),
  [#3893](https://github.com/oshi/oshi/pull/3893): Improved `NetworkIF` and `NetworkParams`: link state from `getIfOperStatus()` on macOS and the BSDs, the interface description from `getIfAlias()` on the BSDs, the interface type on AIX, and on Windows packet counts that include multicast and broadcast, IPv6 DNS servers, and the full DNS host name - [@dbwiddis](https://github.com/dbwiddis).
* [#3880](https://github.com/oshi/oshi/pull/3880),
  [#3884](https://github.com/oshi/oshi/pull/3884),
  [#3888](https://github.com/oshi/oshi/pull/3888),
  [#3890](https://github.com/oshi/oshi/pull/3890),
  [#3897](https://github.com/oshi/oshi/pull/3897): Fixed processes and threads: `getProcessCount()` on macOS, affinity on Linux without native access and on OpenBSD, bitness on AIX, the working directory on Solaris, the group on DragonFly BSD, thread CPU times, context switches and page faults on Solaris, and NetBSD threads, which reported their process's totals. OpenBSD `getSwapPagesIn()` and `getSwapPagesOut()` count pages rather than bytes - [@dbwiddis](https://github.com/dbwiddis).
* [#3880](https://github.com/oshi/oshi/pull/3880): Linux lists OpenRC services, and native-free Linux reads udev properties for disks, partitions and network adapters - [@dbwiddis](https://github.com/dbwiddis).
* [#3919](https://github.com/oshi/oshi/pull/3919),
  [#3921](https://github.com/oshi/oshi/pull/3921),
  [#3922](https://github.com/oshi/oshi/pull/3922),
  [#3923](https://github.com/oshi/oshi/pull/3923),
  [#3927](https://github.com/oshi/oshi/pull/3927),
  [#3928](https://github.com/oshi/oshi/pull/3928),
  [#3929](https://github.com/oshi/oshi/pull/3929): Fixed `OSProcess` values: `getKernelTime()` on NetBSD, DragonFly BSD and OpenBSD, which was 0 with all CPU time in `getUserTime()`; CPU time, page faults and context switches on NetBSD for a process starting a command; `getContextSwitches()` on Windows and `getOpenFiles()` on AIX, which were always 0; `getArguments()`, `getCommandLine()`, `getVirtualSize()` and `getResidentMemory()` on DragonFly BSD for long command lines and processes over 1 GB; and `getProcess(pid)`, `getCurrentProcess()`, `updateAttributes()` and `getThreadDetails()` on FreeBSD 15 and later, which read every thread on the system. On Linux, `getThreadDetails()` includes the main thread - [@dbwiddis](https://github.com/dbwiddis).
* [#3920](https://github.com/oshi/oshi/pull/3920): Commands OSHI runs are found in the `sbin` directories when the `PATH` it inherits leaves them out, as NetBSD's `sshd` and many cron jobs do; on NetBSD most values were empty there - [@dbwiddis](https://github.com/dbwiddis).
* [#3921](https://github.com/oshi/oshi/pull/3921): Fixed `getPowerSources()` on Solaris, which reported a battery on machines without one - [@dbwiddis](https://github.com/dbwiddis).
* [#3922](https://github.com/oshi/oshi/pull/3922),
  [#3923](https://github.com/oshi/oshi/pull/3923),
  [#3925](https://github.com/oshi/oshi/pull/3925): On Linux ARM, `getModel()` and `getMicroarchitecture()` report the core on a Raspberry Pi instead of the board name the kernel appends to `/proc/cpuinfo`, which also corrects the part number in `getProcessorID()` where neither `dmidecode` nor `cpuid` is available, and `getVendorFreq()` falls back to the cpufreq hardware maximum when cpuinfo and `lshw` state none. `getVendorFreq()` and `getMaxFreq()` report the rated frequency on IBM Z (s390x), a Linux processor with no model name is `unknown` rather than `-`, and `getMicroarchitecture()` identifies Windows ARM64 cores such as Azure Cobalt 100's Neoverse N2 - [@dbwiddis](https://github.com/dbwiddis), [@huber-and](https://github.com/huber-and).
* [#3923](https://github.com/oshi/oshi/pull/3923): `OSFileStore.getOptions()` on Windows lists flags in the same order on both backends - [@dbwiddis](https://github.com/dbwiddis).
* [#3926](https://github.com/oshi/oshi/pull/3926): On AIX, `NetworkIF.getIfOperStatus()` reports whether an interface is up instead of always `UNKNOWN`, and `FileSystem.getMaxFileDescriptorsPerProcess()` reports the kernel's per-process ceiling, `OPEN_MAX`, instead of `Long.MAX_VALUE` when `/etc/security/limits` is unreadable - [@dbwiddis](https://github.com/dbwiddis).
* [#3932](https://github.com/oshi/oshi/pull/3932),
  [#3934](https://github.com/oshi/oshi/pull/3934),
  [#3937](https://github.com/oshi/oshi/pull/3937),
  [#3938](https://github.com/oshi/oshi/pull/3938),
  [#3939](https://github.com/oshi/oshi/pull/3939),
  [#3940](https://github.com/oshi/oshi/pull/3940),
  [#3941](https://github.com/oshi/oshi/pull/3941),
  [#3943](https://github.com/oshi/oshi/pull/3943),
  [#3956](https://github.com/oshi/oshi/pull/3956): Reduced the cost of polling processes, threads, disks, memory, processors and network interfaces ([#3935](https://github.com/oshi/oshi/issues/3935)). On Linux, macOS, Windows, AIX, NetBSD and OpenBSD, updating one object reads only that object, or shares one briefly cached read with the objects updated alongside it, instead of reading every process, thread, disk or interface on the system, and commands run once per object are replaced by native calls or a single command. A value from a shared read can be up to one cache period old. A process's path and bitness on Windows, and its user, group and working directory on macOS, are read when first requested, so they may be unavailable for a process that has since exited. On macOS, `OSProcess.getThreadDetails()` reports CPU times to the millisecond, and `getCurrentThread()` and `getThreadId()` return the main thread, which the coarser times sometimes made another thread - [@dbwiddis](https://github.com/dbwiddis).
* [#3933](https://github.com/oshi/oshi/pull/3933): Fixed `ComputerSystem.getHardwareUUID()` on Linux returning dmidecode's `Not Settable` placeholder, `CentralProcessor.getFeatureFlags()` being empty on RISC-V Linux, and the FFM implementation's systemd sessions, CUPS printers and NVIDIA GPU statistics on Linux systems without those libraries' development packages - [@dbwiddis](https://github.com/dbwiddis).
* [#3936](https://github.com/oshi/oshi/pull/3936): Fixed `NetworkIF` byte counters on macOS wrapping at 4 GiB, and `NetworkIF.updateAttributes()` there now reads its own interface rather than every interface - [@dbwiddis](https://github.com/dbwiddis).
* [#3944](https://github.com/oshi/oshi/pull/3944),
  [#3950](https://github.com/oshi/oshi/pull/3950): Fixed `OperatingSystem.getProcesses()` on NetBSD without native access stalling on a host whose name service does not answer, and bounded the wait of `NetworkParams.getHostName()` and `getDomainName()` for it on every platform, configurable with `oshi.os.hostname.lookup.timeout` - [@dbwiddis](https://github.com/dbwiddis).
* [#3951](https://github.com/oshi/oshi/pull/3951): Fixed `OSProcess.getCurrentWorkingDirectory()` on Linux, AIX and Solaris blocking when the process's working directory is on a network file system that does not answer - [@dbwiddis](https://github.com/dbwiddis).
* [#3952](https://github.com/oshi/oshi/pull/3952): Commands OSHI runs are stopped after `oshi.util.command.timeout` (60 seconds by default) instead of blocking the caller indefinitely, and no longer stall when they write a lot of error output - [@dbwiddis](https://github.com/dbwiddis).
* [#3953](https://github.com/oshi/oshi/pull/3953): Fixed `CentralProcessor.getMaxFreq()` on Windows with the JNA backend reporting the vendor frequency instead of the maximum frequency Windows reports for each processor, which also affected `getCurrentFreq()` when the performance counters are unavailable - [@dbwiddis](https://github.com/dbwiddis).
* [#3955](https://github.com/oshi/oshi/pull/3955): Fixed `CentralProcessor.getInterrupts()` on Solaris and illumos counting interrupt threads and blocks alongside interrupts, and `VirtualMemory.getSwapTotal()` and `getSwapUsed()` there reporting only the first swap area on a host with more than one - [@dbwiddis](https://github.com/dbwiddis).
* [#3958](https://github.com/oshi/oshi/pull/3958),
  [#3961](https://github.com/oshi/oshi/pull/3961): A `GpuStats` session keeps NVML initialized on Linux and Windows, and holds one ADL context on Windows, until it is closed, rather than setting up and tearing down the vendor library for every metric read - [@dbwiddis](https://github.com/dbwiddis).
* [#3959](https://github.com/oshi/oshi/pull/3959): Fixed `OperatingSystem.getThreadCount()` on macOS omitting the threads of other users' processes when not running as root - [@dbwiddis](https://github.com/dbwiddis).

# 7.7.0 (2026-09-29), 7.7.1 (2026-10-10), 7.7.2 (2026-10-20), 7.7.3 (2026-10-31)

##### New Features

* [#3745](https://github.com/oshi/oshi/pull/3745): The FFM implementation now reads NetBSD natively, through `sysctl`, `getloadavg`, `_lwp_self` and `getrlimit`, where it previously ran commands and parsed their output - [@dbwiddis](https://github.com/dbwiddis).
* [#3709](https://github.com/oshi/oshi/pull/3709),
  [#3757](https://github.com/oshi/oshi/pull/3757): `Display.getCurrentMode()` returns the mode a display is driven in: its logical and pixel resolution, refresh rate, rotation, and position on the desktop. `Display.isBuiltIn()` reports whether it is a built-in panel, and `Display.isPrimary()` whether it is the primary display. All three are available on Windows, macOS, and on Linux and the other UNIX platforms through X11 - [@ayonization](https://github.com/ayonization), [@dbwiddis](https://github.com/dbwiddis).

##### Bug Fixes and Improvements

* [#3723](https://github.com/oshi/oshi/pull/3723): Windows `Sensors` now reads CPU temperature, fan speed and voltage from the `ROOT\LibreHardwareMonitor` WMI namespace when the LibreHardwareMonitor application is running, in addition to the `ROOT\OpenHardwareMonitor` namespace it already read. Users running the maintained LibreHardwareMonitor previously got its GPU metrics but no CPU sensor data - [@dbwiddis](https://github.com/dbwiddis).
* [#3727](https://github.com/oshi/oshi/pull/3727): The `oshi.os.windows.ohm.disabled` and `oshi.os.windows.lhm.disabled` configuration properties now skip the Open Hardware Monitor and Libre Hardware Monitor WMI namespaces, which OSHI otherwise queries on each sensor read until one returns data. The latter also covers GPU metrics - [@dbwiddis](https://github.com/dbwiddis).
* [#3730](https://github.com/oshi/oshi/pull/3730): Fixed `Sensors.getCpuVoltage()` on Windows when using the voltage published by Open Hardware Monitor or LibreHardwareMonitor - [@dbwiddis](https://github.com/dbwiddis).
* [#3742](https://github.com/oshi/oshi/pull/3742): `NetworkParams.getRoutes()` on NetBSD now reads the routing table from the kernel where the JNA native library is available - [@dbwiddis](https://github.com/dbwiddis).
* [#3743](https://github.com/oshi/oshi/pull/3743): Fixed three `HWDiskStore` faults on NetBSD: read and write byte totals that could decrease between readings, a doubled `getTransferTime()`, and a 1-byte disk or 512-byte partition size where the size is unknown, which also affected OpenBSD - [@dbwiddis](https://github.com/dbwiddis).
* [#3744](https://github.com/oshi/oshi/pull/3744): Fixed `OSProcess` naming on NetBSD: `getPath()` and `getName()` were truncated to seven characters, and where the kernel withholds a process's arguments, `getCommandLine()` returned `ps`'s `(command)` placeholder and `getName()` kept its parentheses - [@dbwiddis](https://github.com/dbwiddis).
* [#3754](https://github.com/oshi/oshi/pull/3754): `OperatingSystem.getProcessId()` and `getThreadId()` return 0 when the ID is unknown on every platform. On NetBSD without JNA, `getThreadId()` returned a Java thread ID, and on failure some implementations returned -1, which led `getCurrentProcess()` to return an arbitrary process on the BSDs, Solaris and AIX. `getProcess()` with a negative PID now returns null on Solaris and AIX - [@dbwiddis](https://github.com/dbwiddis).
* [#3763](https://github.com/oshi/oshi/pull/3763): Standardizes connection reporting from `InternetProtocolStats.getConnections()` on the UNIX platforms. It now includes listening and unconnected sockets, as on Linux, and returns connections on Solaris, where it returned none. A `tcp6` or `udp6` connection to an IPv4 peer now has a 16-byte IPv4-mapped address rather than a 4-byte one - [@dbwiddis](https://github.com/dbwiddis).
* [#3771](https://github.com/oshi/oshi/pull/3771): Fixed `Firmware.getManufacturer()` on Linux, which never read the BIOS vendor from sysfs - [@dbwiddis](https://github.com/dbwiddis).
* [#3774](https://github.com/oshi/oshi/pull/3774): `LogicalVolumeGroup.getPhysicalVolumes()` on Linux now runs `pvs` through the `oshi.os.linux.privileged.prefix` when `pvs` is in `oshi.os.linux.privileged.allowlist`, so physical volumes that hold no logical volume can be listed without running the application as root - [@dbwiddis](https://github.com/dbwiddis).
* [#3777](https://github.com/oshi/oshi/pull/3777): Fixed the heap corruption behind intermittent JVM crashes on Solaris and illumos - [@dbwiddis](https://github.com/dbwiddis).
* [#3781](https://github.com/oshi/oshi/pull/3781): `Sensors.getCpuTemperature()` now returns a 0.0 sentinel on all platforms when the temperature is unavailable. FreeBSD previously returned `NaN` - [@dbwiddis](https://github.com/dbwiddis).
* [#3776](https://github.com/oshi/oshi/pull/3776),
  [#3782](https://github.com/oshi/oshi/pull/3782): Fixed intermittent JVM crashes on Solaris (illumos), OpenBSD and DragonFly BSD when `libcups` is not installed - [@dbwiddis](https://github.com/dbwiddis).
* [#3785](https://github.com/oshi/oshi/pull/3785): Fixed DragonFly BSD reporting 0 total swap, and the FFM implementation failing every `sysctl` read there - [@dbwiddis](https://github.com/dbwiddis).
* [#3785](https://github.com/oshi/oshi/pull/3785),
  [#3795](https://github.com/oshi/oshi/pull/3795),
  [#3800](https://github.com/oshi/oshi/pull/3800),
  [#3801](https://github.com/oshi/oshi/pull/3801),
  [#3803](https://github.com/oshi/oshi/pull/3803),
  [#3822](https://github.com/oshi/oshi/pull/3822),
  [#3831](https://github.com/oshi/oshi/pull/3831): Fixed the TCP and UDP statistics from `InternetProtocolStats` on Linux, macOS, AIX, FreeBSD, OpenBSD, NetBSD and DragonFly BSD, where many counters were read from the wrong field or at the wrong width. Counters a platform does not keep now report 0, including IPv6 UDP on FreeBSD and macOS, and connection failures and UDP receive errors on AIX - [@dbwiddis](https://github.com/dbwiddis).
* [#3787](https://github.com/oshi/oshi/pull/3787),
  [#3816](https://github.com/oshi/oshi/pull/3816): `ComputerSystem`, `Firmware` and `Baseboard` now report SMBIOS values without root on FreeBSD and DragonFly BSD, and at all on NetBSD, where every value was unknown; NetBSD's serial numbers and UUID still need root. `Firmware.getReleaseDate()` is no longer garbled on any platform when the firmware does not write the date as MM/DD/YYYY - [@dbwiddis](https://github.com/dbwiddis).
* [#3788](https://github.com/oshi/oshi/pull/3788),
  [#3807](https://github.com/oshi/oshi/pull/3807),
  [#3814](https://github.com/oshi/oshi/pull/3814),
  [#3824](https://github.com/oshi/oshi/pull/3824): Fixed `NetworkIF` on the BSDs: traffic statistics were 0 on OpenBSD and DragonFly BSD, and on NetBSD for interfaces without a link-level address, and `getSpeed()` was always 0 on FreeBSD, OpenBSD and NetBSD. `NetworkParams` now reports DragonFly BSD's default gateways and reads NetBSD's routing table from the kernel - [@dbwiddis](https://github.com/dbwiddis).
* [#3789](https://github.com/oshi/oshi/pull/3789),
  [#3792](https://github.com/oshi/oshi/pull/3792),
  [#3799](https://github.com/oshi/oshi/pull/3799),
  [#3812](https://github.com/oshi/oshi/pull/3812),
  [#3818](https://github.com/oshi/oshi/pull/3818): Fixed `CentralProcessor` on FreeBSD, NetBSD and DragonFly BSD, which miscounted cores, packages or logical processors and left identification and caches unknown, and on NetBSD ARM threw a `StackOverflowError`. AMD processors of family 16 and later now get the right family on OpenBSD and the right `ProcessorID` where OSHI builds one. FreeBSD context switch and interrupt counts no longer wrap at 2^32 - [@dbwiddis](https://github.com/dbwiddis).
* [#3791](https://github.com/oshi/oshi/pull/3791),
  [#3798](https://github.com/oshi/oshi/pull/3798),
  [#3819](https://github.com/oshi/oshi/pull/3819),
  [#3833](https://github.com/oshi/oshi/pull/3833): Fixed `getDiskStores()` on the BSDs: DragonFly BSD returned no disks, FreeBSD listed each disk as a partition of the next, and NetBSD listed each wedge as a separate disk. Partitions now sit under their disk with their mount points, and on OpenBSD and NetBSD without root they no longer include another disk's or misread their size when `BLOCKSIZE` is set - [@dbwiddis](https://github.com/dbwiddis).
* [#3793](https://github.com/oshi/oshi/pull/3793),
  [#3810](https://github.com/oshi/oshi/pull/3810),
  [#3817](https://github.com/oshi/oshi/pull/3817),
  [#3821](https://github.com/oshi/oshi/pull/3821),
  [#3827](https://github.com/oshi/oshi/pull/3827),
  [#3829](https://github.com/oshi/oshi/pull/3829),
  [#3832](https://github.com/oshi/oshi/pull/3832): Fixed `OSProcess` on the BSDs. `getPath()` now returns the executable's full path from the kernel on FreeBSD and NetBSD, as does `getCurrentWorkingDirectory()` on NetBSD. DragonFly BSD now reports bitness and affinity, FreeBSD other processes' open-file limits, and NetBSD every thread of a process and only real descriptors in `getOpenFiles()`. `getServices()` skips rcorder placeholders - [@dbwiddis](https://github.com/dbwiddis).
* [#3797](https://github.com/oshi/oshi/pull/3797),
  [#3805](https://github.com/oshi/oshi/pull/3805),
  [#3826](https://github.com/oshi/oshi/pull/3826): Fixed `getPowerSources()` on FreeBSD and DragonFly BSD, which reported a battery on machines with none and only one of several, with units and signs now matching other platforms; `getGraphicsCards()` on current FreeBSD, which reported the wrong vendor and no device ID; and `getUsbDevices()` on FreeBSD, which was empty - [@dbwiddis](https://github.com/dbwiddis).
* [#3808](https://github.com/oshi/oshi/pull/3808),
  [#3820](https://github.com/oshi/oshi/pull/3820),
  [#3823](https://github.com/oshi/oshi/pull/3823),
  [#3825](https://github.com/oshi/oshi/pull/3825): Fixed `FileSystem` and `OSFileStore` on the BSDs. `getMaxFileDescriptorsPerProcess()` returns the per-process limit, NetBSD's `getOpenFileDescriptors()` is no longer 0, FreeBSD's `getUUID()` is found for every volume, and mount points with spaces and NetBSD and OpenBSD inode counts are read correctly - [@dbwiddis](https://github.com/dbwiddis).
* [#3837](https://github.com/oshi/oshi/pull/3837): Reject IPv6 address text with a dotted IPv4 component before compressed zero groups - [@PHJ2000](https://github.com/PHJ2000).
* [#3843](https://github.com/oshi/oshi/pull/3843): `HWDiskStore.getDiskType()` on Windows now reports `SSD`, `HDD`, `Removable` or `Virtual`, read from the storage driver and falling back to `MSFT_PhysicalDisk` - [@dbwiddis](https://github.com/dbwiddis).
* [#3848](https://github.com/oshi/oshi/pull/3848): Fixed listing processes on DragonFly BSD, which could panic the kernel since 7.7.2. `OSProcess.getPath()` there now reads the full path from the kernel for the current process only, and `argv[0]` or the command name for others - [@dbwiddis](https://github.com/dbwiddis).
* [#3852](https://github.com/oshi/oshi/pull/3852): Fixed IPv4 and IPv6 addresses reported byte-reversed on big-endian Linux, such as s390x, in `NetworkParams.getRoutes()` and `InternetProtocolStats.getConnections()` - [@dbwiddis](https://github.com/dbwiddis).
* [#3853](https://github.com/oshi/oshi/pull/3853): `NetworkParams.getIpv4DefaultGateway()` and `getIpv6DefaultGateway()` on Linux now read the kernel routing table, so they no longer return an empty string when the `route` command is missing or not on the `PATH` - [@dbwiddis](https://github.com/dbwiddis).

# 7.6.0 (2026-08-23), 7.6.1 (2026-09-01)

The `oshi-dist` zip is no longer published to Maven Central; download it from the [GitHub release](https://github.com/oshi/oshi/releases) instead.

##### New Features

* [#3652](https://github.com/oshi/oshi/pull/3652): `oshi-metrics` reports the OpenTelemetry `reserved` state for `system.filesystem.usage` and `system.filesystem.utilization`, alongside the existing `used` and `free`. The three states partition the filesystem, so the `usage` gauges sum to `system.filesystem.limit` and the `utilization` gauges sum to 1.0 - [@dbwiddis](https://github.com/dbwiddis).
* [#3660](https://github.com/oshi/oshi/pull/3660),
  [#3678](https://github.com/oshi/oshi/pull/3678): `Display.getDevicePort()` reports the port a display is attached to, and on systems with X RandR, `Display.getOutputName()` gives the name `xrandr --output` accepts for it - [@ayonization](https://github.com/ayonization), [@dbwiddis](https://github.com/dbwiddis).

##### Behavior Changes

* [#3705](https://github.com/oshi/oshi/pull/3705): `OSDesktopWindow.getLocAndSize()` returns a copy of the window's `Rectangle` and the constructor copies the one it is given, so the class honors the immutability its documentation promises. `ApplicationInfo.getAdditionalInfo()` returns an unmodifiable map. Code that wrote through either return value silently mutated OSHI's own state; it now has no effect, or throws `UnsupportedOperationException` for the map - [@dbwiddis](https://github.com/dbwiddis).
* [#3705](https://github.com/oshi/oshi/pull/3705): `UsbDevice.compareTo()` breaks ties on the unique device ID, vendor ID, product ID and serial number after comparing names, and `AbstractUsbDevice` implements `equals()` and `hashCode()` over the same fields. Two distinct devices sharing a name previously compared equal, so a `TreeSet` or `SortedSet` of them kept only one. The ordering is now a default method on `UsbDevice`, so every implementation shares it - [@dbwiddis](https://github.com/dbwiddis).

##### Bug Fixes and Improvements

* [#3651](https://github.com/oshi/oshi/pull/3651): `OSFileStore` now guarantees `0 <= getUsableSpace() <= getFreeSpace() <= getTotalSpace()` on every platform. The three values are read by separate queries, so on a ZFS dataset or a swap-backed `tmpfs` they could previously contradict each other; they are now clamped downward to restore the ordering - [@dbwiddis](https://github.com/dbwiddis).
* [#3657](https://github.com/oshi/oshi/pull/3657): Fix the `TcpState` for the FFM implementation of `InternetProtocolStats.getConnections()` on macOS and set the process cap from the kernel - [@dbwiddis](https://github.com/dbwiddis).
* [#3661](https://github.com/oshi/oshi/pull/3661): Setting `oshi.os.windows.hkeyperfdata` to `false` now also skips the registry when fetching thread counters, matching its documented behavior and the existing handling for processes - [@dbwiddis](https://github.com/dbwiddis).
* [#3662](https://github.com/oshi/oshi/pull/3662): Reading the processor description from the registry no longer throws when a value is missing. `CentralProcessor.getFeatureFlags()` on Windows now reports every processor feature `IsProcessorFeaturePresent()` accepts, matching the `PF_` defines in `winnt.h` - [@dbwiddis](https://github.com/dbwiddis).
* [#3665](https://github.com/oshi/oshi/pull/3665): `NetworkParams.getRoutes()` reads the routing table from the kernel through a `NET_RT_DUMP` sysctl on macOS, FreeBSD, DragonFly BSD and OpenBSD, rather than by running `netstat` twice - [@dbwiddis](https://github.com/dbwiddis).
* [#3670](https://github.com/oshi/oshi/pull/3670): `NetworkParams.getHostName()` on Linux reads the kernel host name from `/proc/sys/kernel/hostname` in every backend, fixing the native-free implementation, which truncated a fully qualified name at the first dot and reported `localhost` when the name did not resolve - [@dbwiddis](https://github.com/dbwiddis).
* [#3671](https://github.com/oshi/oshi/pull/3671): `NetworkParams.getHostName()` and `getDomainName()` report the empty-string sentinel when the local host name does not resolve, rather than the loopback address's `localhost`. NetBSD is the most affected platform, having no native host name query of its own - [@dbwiddis](https://github.com/dbwiddis).
* [#3672](https://github.com/oshi/oshi/pull/3672),
  [#3674](https://github.com/oshi/oshi/pull/3674): `CentralProcessor` frequencies and `PhysicalProcessor.getEfficiency()` on Apple Silicon are correct regardless of call order and on the M4 and M5 generations. Frequencies previously fell back to a 2.4 GHz placeholder unless `getProcessorIdentifier()` happened to be called first, were reported a thousand times too low on the M4 and later, and a chip with more or fewer than two kinds of core was misclassified - [@dbwiddis](https://github.com/dbwiddis).
* [#3675](https://github.com/oshi/oshi/pull/3675): `CentralProcessor.getCurrentFreq()` on Apple Silicon can report the frequency the hardware actually ran at, rather than a nominal maximum that never changes. Set `oshi.os.mac.cpu.frequency.ioreport` to `true`; it is opt-in because it holds a subscription to a private framework for the lifetime of the process - [@dbwiddis](https://github.com/dbwiddis).
* [#3680](https://github.com/oshi/oshi/pull/3680): `oshi-metrics` reads a disk or network interface once per memoizer expiration window rather than once per meter, so a scrape makes one query where it previously made five or seven, and the meters of one device report the same reading. A rate computed across two of them, such as errors per packet, is now comparable - [@dbwiddis](https://github.com/dbwiddis).
* [#3681](https://github.com/oshi/oshi/pull/3681): `GpuStats.getGpuUtilization()` on Linux reads NVIDIA GPU utilization from NVML. It previously read only the amdgpu/i915/xe sysfs paths, none of which the NVIDIA driver exposes, so an NVIDIA card always returned the -1 sentinel - [@Krillsson](https://github.com/Krillsson).
* [#3686](https://github.com/oshi/oshi/pull/3686): `GpuStats.getGpuUtilization()` on Windows reads NVIDIA utilization from NVML and AMD utilization from ADL, matching the source order of every other metric on the class. It previously ran only LibreHardwareMonitor and a PDH engine-tick delta, which needs two samples, so the first call returned the -1 sentinel - [@dbwiddis](https://github.com/dbwiddis).
* [#3687](https://github.com/oshi/oshi/pull/3687): `GpuStats.getSharedMemoryUsed()` on Linux reports the amdgpu GTT memory in use rather than always returning -1, and `GraphicsCard.getVRam()` on an amdgpu card reports the driver's own figure rather than the memory BAR size parsed from `lspci` or `lshw`. Several `GpuStats` metrics on Linux also now return the -1 sentinel when the sysfs file behind them is absent; they previously reported 0, so a card whose hwmon directory omits `power1_average` read as drawing 0.0 W - [@dbwiddis](https://github.com/dbwiddis).
* [#3698](https://github.com/oshi/oshi/pull/3698): `OSProcess.getCurrentWorkingDirectory()` on macOS returns the directory rather than an empty string in the FFM implementation, and `NetworkParams.getDomainName()` on macOS and the BSDs returns the canonical name rather than an empty string in both implementations - [@dbwiddis](https://github.com/dbwiddis).
* [#3705](https://github.com/oshi/oshi/pull/3705): An AIX process or thread that exits between enumeration and the `/proc` read is now reported as invalid rather than as a live process owned by root - [@dbwiddis](https://github.com/dbwiddis).
* [#3705](https://github.com/oshi/oshi/pull/3705): A failure of `kstat_open()` on Solaris throws rather than releasing no lock and passing a null control structure to the kernel. The chain lock is static, so a failed open previously blocked every later kstat query on any thread - [@dbwiddis](https://github.com/dbwiddis).
* [#3710](https://github.com/oshi/oshi/pull/3710): Fix the bnd imports for `oshi-core` and `oshi-core-ffm` to make the JSpecify annotations optional, so both bundles resolve in an OSGi container without JSpecify - [@dbwiddis](https://github.com/dbwiddis).

# 7.5.0 (2026-08-16)

##### New Features

* [#3614](https://github.com/oshi/oshi/pull/3614),
  [#3615](https://github.com/oshi/oshi/pull/3615),
  [#3618](https://github.com/oshi/oshi/pull/3618),
  [#3619](https://github.com/oshi/oshi/pull/3619),
  [#3620](https://github.com/oshi/oshi/pull/3620),
  [#3621](https://github.com/oshi/oshi/pull/3621),
  [#3622](https://github.com/oshi/oshi/pull/3622),
  [#3623](https://github.com/oshi/oshi/pull/3623),
  [#3624](https://github.com/oshi/oshi/pull/3624),
  [#3625](https://github.com/oshi/oshi/pull/3625),
  [#3626](https://github.com/oshi/oshi/pull/3626),
  [#3627](https://github.com/oshi/oshi/pull/3627),
  [#3628](https://github.com/oshi/oshi/pull/3628),
  [#3629](https://github.com/oshi/oshi/pull/3629),
  [#3630](https://github.com/oshi/oshi/pull/3630),
  [#3631](https://github.com/oshi/oshi/pull/3631),
  [#3632](https://github.com/oshi/oshi/pull/3632),
  [#3633](https://github.com/oshi/oshi/pull/3633),
  [#3634](https://github.com/oshi/oshi/pull/3634),
  [#3635](https://github.com/oshi/oshi/pull/3635),
  [#3636](https://github.com/oshi/oshi/pull/3636): Adopt [JSpecify](https://jspecify.dev/) nullability annotations project-wide and enforce them in continuous integration with [NullAway](https://github.com/uber/NullAway), so every type in a signature is non-null unless it is annotated `@Nullable`. A method not annotated `@Nullable` is now a checked guarantee rather than an aspiration, and a null check against one is dead code you can delete. The public API packages and the `oshi.util` tree carry the marking in their `package-info.java`, where every consumer sees it, including on a Java 8 or classpath build; the implementation packages are marked on their module descriptors; the native mapping packages under `oshi.jna` and `oshi.ffm.platform` opt out, because nullability there is the operating system's to state rather than OSHI's. The `org.jspecify:jspecify` dependency is optional and compile-time only, so it does not reach your runtime classpath. See the [FAQ](FAQ.md#nullability-nullmarked-nullable) for what this does and does not promise - [@dbwiddis](https://github.com/dbwiddis).
* [#3615](https://github.com/oshi/oshi/pull/3615): Add `ParseUtil.getStringValueOrEmpty`, which normalizes a nullable string to `""`, alongside the existing `getStringValueOrUnknown` - [@dbwiddis](https://github.com/dbwiddis).
* [#3641](https://github.com/oshi/oshi/pull/3641): Add `HardwareAbstractionLayer.getVirtualization()`, which identifies the hypervisor, container runtime or cloud platform hosting the system, promoting the long-standing `DetectVM` demo into the library. It returns an `Optional<String>` naming the platform, or an empty `Optional` when no signature matched - which means undetermined, not confirmed bare metal. Detection reads the processor's CPUID vendor string, the computer system's manufacturer and model, and network interface MAC address OUIs, in that order. The signature tables ship as the `oshi.vm.properties` and `oshi.vmmacaddr.properties` resources; placing a file of either name earlier on the classpath replaces that table, so you can teach OSHI about a platform it does not know - [@dbwiddis](https://github.com/dbwiddis).
* [#3646](https://github.com/oshi/oshi/pull/3646),
  [#3647](https://github.com/oshi/oshi/pull/3647): Add `NetworkParams.getRoutes()`, which returns the operating system's routing table as a list of `IPRoute` objects covering both address families - [@dbwiddis](https://github.com/dbwiddis).

##### Behavior Changes

* [#3646](https://github.com/oshi/oshi/pull/3646): `NetworkParams.getIpv6DefaultGateway()` on OpenBSD returns the IPv6 gateway. It previously omitted the `-inet6` flag and returned the IPv4 gateway. `NetworkParams` default gateways on AIX return an empty string when no default route is configured, matching the documented contract. They previously returned `Constants.UNKNOWN`.
* [#3614](https://github.com/oshi/oshi/pull/3614) - [#3636](https://github.com/oshi/oshi/pull/3636): Stating each nullability contract explicitly during the JSpecify sweep surfaced implementations that did not honor it. Values that were documented as unreadable but returned `null` now return the sentinel the rest of the API uses. The following user-facing behavior changed:
  * `DisplayInfo`'s preferred resolution, model and product serial number return an empty string rather than `null`
    for a synthesized display such as the Apple Silicon built-in panel.
  * `SoundCard.getDriverVersion()` and `getCodec()` return `Constants.UNKNOWN` rather than `null` when the platform
    reports neither, and Linux reports an unreadable ALSA driver version as `Constants.UNKNOWN` rather than the
    string `not available`.
  * `UsbDevice.getVendor()` and `getUniqueDeviceId()` return an empty string rather than `null` on Windows.
  * `ComputerSystem`, `Baseboard` and `Firmware` fields return `Constants.UNKNOWN` rather than `null` on AIX,
    Windows and the BSDs.
  * An installed application's name, version and vendor return an empty string rather than `null` on every
    platform.
  * `NetworkParams.getDomainName()` returns an empty string rather than `null` on FreeBSD.
  * A macOS process whose passwd or group entry cannot be read reports its numeric user and group id through the
    FFM implementation, matching JNA.
* [#3616](https://github.com/oshi/oshi/pull/3616): Report a disk's model or serial number, and a macOS partition's UUID, as `Constants.UNKNOWN` when it reads as an empty string, matching every other unreadable value. Affects AIX disks whose `lscfg` serial field is blank, and the Linux device-mapper and macOS equivalents. Partition filesystem UUIDs and labels are unchanged.
* [#3641](https://github.com/oshi/oshi/pull/3641): `NetworkIF.isKnownVmMacAddr()` recognizes five more prefixes, so it now returns `true` for a VMware interface using the `00:1C:14` allocation and for Amazon Web Services and Google Cloud Platform instances. `oshi.demo.DetectVM.identifyVM()` is deprecated in favor of `HardwareAbstractionLayer.getVirtualization()`, and now returns curated product names rather than whichever raw signature happened to match.

##### Bug Fixes and Improvements

* [#3589](https://github.com/oshi/oshi/pull/3589): Ship `oshi-dist` as a single `.zip`, excluding `oshi-demo` and its `jfreechart` and `jackson` dependencies, and attach it to each GitHub release. Test-javadoc jars and `oshi-benchmark` are no longer published - [@dbwiddis](https://github.com/dbwiddis).
* [#3611](https://github.com/oshi/oshi/pull/3611), [#3612](https://github.com/oshi/oshi/pull/3612): Log exceptions with their stack trace and cause chain rather than substituting `getMessage()` into the log text, and attach the underlying failure as the cause of the `InstantiationException` from `AbstractNetworkIF` and the `UnsatisfiedLinkError` from `ForeignFunctions.dlopenWithFlags`. Two Windows logs that had been losing their argument now report it - [@dbwiddis](https://github.com/dbwiddis).
* [#3614](https://github.com/oshi/oshi/pull/3614) - [#3636](https://github.com/oshi/oshi/pull/3636): Harden reads of incomplete platform output, found while stating the nullability contracts above. An empty line in a `/proc` statistics file, an AIX logical volume missing its type or partition count, a BSD `ps` line missing its process state, and a Solaris system with no SMBIOS section of a given type no longer throw. Windows CPU ticks are no longer reported as all zero when an optional processor utility counter is unavailable - [@dbwiddis](https://github.com/dbwiddis).
* [#3639](https://github.com/oshi/oshi/pull/3639): Fix a race in the Windows GPU utilization calculation, which tested its cached previous tick sample for null and then dereferenced it in a second read, so a concurrent poll could throw a `NullPointerException`. That sample and the cached ADL adapter index are now `volatile`, as a `@ThreadSafe` class requires - [@dbwiddis](https://github.com/dbwiddis).
* [#3643](https://github.com/oshi/oshi/pull/3643): Harden `getSessions()` against a corrupt utmpx entry on Linux, macOS, FreeBSD and Solaris. A single unreadable record now skips that one session instead of abandoning the native read and re-querying everything through the `who` command. The utmpx table is not reentrant, so a session ending while OSHI iterates it can legitimately yield a partially written entry; the `who` fallback now applies only when the native read returns nothing at all - [@dbwiddis](https://github.com/dbwiddis).

# 7.4.0 (2026-07-08), 7.4.1 (2026-07-18), 7.4.2 (2026-07-24), 7.4.3 (2026-07-31), 7.4.4 (2026-08-06)

##### New Features

* [#3415](https://github.com/oshi/oshi/pull/3415): Add `Display.getDisplayInfo()` and a new `DisplayInfo` interface (exposing decoded attributes including `isEdidSynthetic()`), plus EDID-encoding methods in `EdidUtil`, allowing display attributes to be exposed without a raw EDID - [@dbwiddis](https://github.com/dbwiddis).
* [#3436](https://github.com/oshi/oshi/pull/3436): Detect the Apple Silicon built-in Retina display via `IOMobileFramebuffer` and synthesize a `DisplayInfo` from CoreGraphics and NSScreen properties (resolution, physical size, serial, model name) - [@dbwiddis](https://github.com/dbwiddis).

##### Bug Fixes and Improvements

* [#3424](https://github.com/oshi/oshi/pull/3424): Fix `WrongMethodTypeException` when freeing BSTR strings on the Windows FFM WMI path, caused by a void `invokeExact` in an expression lambda inferring an `Object` return - [@dbwiddis](https://github.com/dbwiddis).
* [#3425](https://github.com/oshi/oshi/pull/3425): Fix the Windows perf-counter process and thread maps occasionally mis-keying a real process/thread under ID 0, when PDH reports its "ID Process"/"ID Thread" sentinel for one that is starting or exiting - [@dbwiddis](https://github.com/dbwiddis).
* [#3432](https://github.com/oshi/oshi/pull/3432): Replace `Logger#atLevel`/`setCause`/`isEnabledForLevel` usage in `ExceptionUtil`, `PerfDataUtil`, and `ForeignFunctions` with level-switches to the classic SLF4J methods, so oshi no longer requires slf4j-api 2.x at runtime - [@wolfs](https://github.com/wolfs).
* [#3431](https://github.com/oshi/oshi/pull/3431): Declare the optional jlibrehardwaremonitor OSGi package imports as optional, so oshi-common resolves in OSGi environments that do not provide it - [@MrEasy](https://github.com/MrEasy).
* [#3433](https://github.com/oshi/oshi/pull/3433): Restore optional JNA native access for NetBSD, falling back to the command-line implementation when the JNA native library is not installed - [@dbwiddis](https://github.com/dbwiddis).
* [#3437](https://github.com/oshi/oshi/pull/3437): Add `ParseUtil.decodeIntOrDefault`/`decodeLongOrDefault` and forbid direct use of `Integer.decode`, `Long.decode`, `parseUnsignedInt`, and `parseUnsignedLong` - [@dbwiddis](https://github.com/dbwiddis).
* [#3438](https://github.com/oshi/oshi/pull/3438): Deprecate `Display.getEdid()` in favor of `Display.getDisplayInfo().getEdid()`, consolidating display data access under `DisplayInfo` - [@dbwiddis](https://github.com/dbwiddis).
* [#3441](https://github.com/oshi/oshi/pull/3441): Wrap AppKit/Cocoa display-name calls in an autorelease pool, extract `ObjCFunctions` FFM bindings, and use `ExceptionUtil` for consistent error handling - [@dbwiddis](https://github.com/dbwiddis).
* [#3442](https://github.com/oshi/oshi/pull/3442): Convert static memoized suppliers to instance fields, allowing cached data to be reclaimed when users create new `SystemInfo` instances - [@dbwiddis](https://github.com/dbwiddis).
* [#3443](https://github.com/oshi/oshi/pull/3443): Share memoized iostat supplier across disk instances; cache pluggable hardware lists (displays, USB, sound cards, graphics cards) in the HAL with a 3-second TTL - [@dbwiddis](https://github.com/dbwiddis).
* [#3444](https://github.com/oshi/oshi/pull/3444): Consolidate try/catch-log-return-default patterns to use `ExceptionUtil` - [@dbwiddis](https://github.com/dbwiddis).
* [#3459](https://github.com/oshi/oshi/pull/3459): Deduplicate the Windows `CentralProcessor` frequency queries into the shared base, and fix the JNA per-processor current-frequency numbering, which mis-assigned frequencies to logical processors on multi-processor-group/NUMA systems - [@dbwiddis](https://github.com/dbwiddis).
* [#3473](https://github.com/oshi/oshi/pull/3473): Fix several macOS bugs: correct Intel Mac sensor temperatures that were under-reported by the SP78 fractional byte, decode process working directories and login sessions as UTF-8, and add missing null/bounds guards on native results - [@dbwiddis](https://github.com/dbwiddis).
* [#3478](https://github.com/oshi/oshi/pull/3478): Fix several Windows bugs: stop reporting a UPS/non-system battery as the system battery, restore the WMI fallback (and avoid an NPE) when a PDH wildcard collection fails, drop phantom file stores for volumes that can't be queried, keep enumerating sound cards past an incomplete registry key, retain sessions without a client address, and include processors in NUMA nodes spanning more than 64 logical processors - [@dbwiddis](https://github.com/dbwiddis).
* [#3479](https://github.com/oshi/oshi/pull/3479): Fix several Windows bugs: return all configured DNS servers instead of an empty list when more than one is present, keep querying the OpenHardwareMonitor/LibreHardwareMonitor namespaces after an initial failure so late-started sensors still appear, and classify CD-ROM drives as non-local - [@dbwiddis](https://github.com/dbwiddis).
* [#3480](https://github.com/oshi/oshi/pull/3480): Align remaining JNA/FFM inconsistencies: report disk type (Removable/SSD/HDD/Unknown) on the native-free Linux backend, allocate a large enough buffer for long UTF-16 device names in the Windows JNA `DeviceTree`, fix WMI query when COM is already initialized in another apartment, returning zeroed TCP/UDP stats instead of null on a query failure, detecting x86 via `GetNativeSystemInfo` (correct under WOW64), and retrying the initial `PDH_NO_DATA` performance-counter sample - [@dbwiddis](https://github.com/dbwiddis).
* [#3481](https://github.com/oshi/oshi/pull/3481): Share one registry-value parser between the JNA and FFM Windows installed-applications backends, so an application is resolved identically regardless of backend even when a value is stored as `REG_DWORD` or `REG_BINARY` rather than a string - [@dbwiddis](https://github.com/dbwiddis).
* [#3482](https://github.com/oshi/oshi/pull/3482): Fix macOS `getThreadCount()` on the default JNA backend, which under-reported the thread count (a `proc_listpids` buffer size passed as an element count, and stale reused-buffer data counted for processes `proc_pidinfo` could not fill), and release the CoreFoundation device dictionary and lookup keys leaked per disk enumeration in the JNA disk-type detection - [@dbwiddis](https://github.com/dbwiddis).
* [#3483](https://github.com/oshi/oshi/pull/3483): Fix several Windows backend issues: guard against a hard crash when enumerating a network session with a null client name, allocate the AMD ADL callback buffer from the C heap so the driver's `free()` is valid, close leaked system event-log handles, and read `REG_QWORD`/`REG_BINARY` registry values in the FFM backend so graphics-card VRAM is reported consistently with the JNA backend - [@dbwiddis](https://github.com/dbwiddis).
* [#3484](https://github.com/oshi/oshi/pull/3484): Fix several parsing and consistency issues: return empty instead of throwing from `ParseUtil.getStringBetween` on a single unmatched delimiter, throw the documented `IllegalArgumentException` (not `ArrayIndexOutOfBoundsException`) for mismatched tick arrays, correct an off-by-one bounds guard in Solaris `Prtvtoc`, decode FreeBSD/Solaris utmpx session strings as UTF-8, and read native `utmpx` for Solaris sessions in the FFM backend to match the JNA backend - [@dbwiddis](https://github.com/dbwiddis).
* [#3493](https://github.com/oshi/oshi/pull/3493): Document the CPU/memory trade-off of reusing versus recreating `SystemInfo` when polling, with supporting benchmarks - [@dbwiddis](https://github.com/dbwiddis).
* [#3499](https://github.com/oshi/oshi/pull/3499): Fix FreeBSD, NetBSD, and OpenBSD `df -i` inode parsing to include ZFS, tmpfs, devfs, and mfs filesystems that do not start with `/` - [@dbwiddis](https://github.com/dbwiddis).
* [#3504](https://github.com/oshi/oshi/pull/3504): Fix AIX processor cache detection, which read the POWER generation from the hostname (`uname -n`) instead of `prtconf`'s `Processor Version` field, causing `getProcessorCaches()` to return an empty list - [@dbwiddis](https://github.com/dbwiddis).
* [#3505](https://github.com/oshi/oshi/pull/3505): Fix the AIX FFM backend reading `perfstat_partition_config_t.processorMHz` at the wrong struct offset (344 instead of 340), which reported the processor's vendor frequency as unknown - [@dbwiddis](https://github.com/dbwiddis).
* [#3507](https://github.com/oshi/oshi/pull/3507): Extend the native-free provider (`oshi-common` alone, no JNA or FFM) to NetBSD, so NetBSD users without the JNA native library can depend on `oshi-common` without `--enable-native-access`, as Linux already can - [@dbwiddis](https://github.com/dbwiddis).
* [#3518](https://github.com/oshi/oshi/pull/3518): Consolidate the duplicated `sysctl` utility code into shared command-line (`BsdSysctlUtil`), JNA (`SysctlUtilJNA`), and FFM (`SysctlFFM`) helpers, and fix a latent bug where reading an int-width sysctl (e.g. FreeBSD `hw.clockrate`) through the `long` API returned uninitialized bytes, intermittently reporting an absurd CPU vendor frequency such as 6.2 EHz - [@dbwiddis](https://github.com/dbwiddis).
* [#3519](https://github.com/oshi/oshi/pull/3519): Fix the Solaris JNA Kstat2 processor identifier reporting the CPU vendor frequency in MHz instead of Hz (missing the `clock_MHz` to Hz conversion applied on the other code paths) - [@dbwiddis](https://github.com/dbwiddis).
* [#3525](https://github.com/oshi/oshi/pull/3525): Carry the exception log level with a new `oshi.util.LogLevel` enum instead of `org.slf4j.event.Level`, so OSHI no longer class-loads a type added in slf4j-api 1.7.15 on non-exceptional code paths and works again against host-provided slf4j-api older than 1.7.15 (e.g. the 1.7.5 bundled by Apache Maven 3.3.x) - [@wolfs](https://github.com/wolfs).
* [#3526](https://github.com/oshi/oshi/pull/3526): Fix a potential `NullPointerException` in the macOS FFM process backend when an `IOPlatformDevice` entry has no readable name, and guard the native `passwd`/`group` struct dereferences against a null return - [@dbwiddis](https://github.com/dbwiddis).
* [#3527](https://github.com/oshi/oshi/pull/3527): Consolidate the SLF4J log level dispatch duplicated in `ExceptionUtil` and `PerfDataUtil` into a new `oshi.util.LogUtil`, whose `isEnabled` method offers the slf4j 1.x-compatible equivalent of `Logger#isEnabledForLevel` - [@dbwiddis](https://github.com/dbwiddis).
* [#3531](https://github.com/oshi/oshi/pull/3531): Stop reporting an implausible CPU or GPU temperature on Apple Silicon. An idle core cluster is power-gated and its die sensors then report a fixed parked value below room ambient, which was previously returned as a reading; `Sensors#getCpuTemperature` now reports 0 (unavailable) instead - [@dbwiddis](https://github.com/dbwiddis).
* [#3535](https://github.com/oshi/oshi/pull/3535): Fix `Sensors#getCpuTemperature` returning 0 on Apple Silicon chips whose per-core SMC keys differ from the hardcoded set (e.g. the M3 Pro, where all five are absent). Prefer the chip-independent, firmware-computed CPU-die aggregate keys `TCMb` (die average) and `TCMz` (die max) before the per-core keys, reporting the die average - [@dbwiddis](https://github.com/dbwiddis).
* [#3536](https://github.com/oshi/oshi/pull/3536): Discover Apple Silicon GPU temperature SMC keys at runtime instead of reading a fixed list of four chip-specific keys, and report the hottest GPU cluster rather than the first one found. Adds `oshi.os.mac.sensors.gputemperature.keys` to override the discovered keys - [@dbwiddis](https://github.com/dbwiddis).
* [#3541](https://github.com/oshi/oshi/pull/3541): Identify Apple Silicon chips at runtime rather than from hardcoded tables that stopped at the M4. `PhysicalProcessor#getEfficiency` now classifies performance and efficiency cores from the IORegistry `cluster-type` property, fixing an all-zero classification (and the degraded per-core frequencies that followed from it) on newer chips, and `ProcessorIdentifier#getMicroarchitecture` falls back to a description derived from the core codenames instead of reporting `unknown`. An entry in `oshi.architecture.properties` still takes precedence where one exists - [@dbwiddis](https://github.com/dbwiddis).
* [#3555](https://github.com/oshi/oshi/pull/3555): Fix Linux graphics cards all reporting the same VRAM, DRM device and GPU metrics: request the stable `lspci -vnnmm` machine-readable format so the `Slot:` field exists, stop discarding the PCI slot when entering a card record, and identify display controllers by PCI class `0x03` rather than a `VGA` substring match (expands to include XGA and others) - [@Krillsson](https://github.com/Krillsson).
* [#3561](https://github.com/oshi/oshi/pull/3561): Fix AIX reporting the current instant as its boot time, and an uptime of zero, when the `uptime` command transiently failed; parse the year-less `who -b` format AIX 7.3 emits, and add `ParseUtil.parseYearlessDateToEpoch` - [@dbwiddis](https://github.com/dbwiddis).
* [#3562](https://github.com/oshi/oshi/pull/3562): Make Linux `getMaxFreq()` reproducible by resolving it from the cpufreq policy, `lshw`, and the vendor frequency rather than folding in a live frequency reading, returning -1 when none of those reports a maximum - [@dbwiddis](https://github.com/dbwiddis).
* [#3564](https://github.com/oshi/oshi/pull/3564): Fix Linux `getSoftOpenFileLimit()` returning -1 for a process whose hard open-file limit is `unlimited`, discarding a valid soft limit - [@dbwiddis](https://github.com/dbwiddis).
* [#3566](https://github.com/oshi/oshi/pull/3566): Read the OpenBSD host name from `gethostname` rather than resolving it, so `getHostName()` no longer reports `localhost` on a host whose name is not resolvable - [@dbwiddis](https://github.com/dbwiddis).
* [#3568](https://github.com/oshi/oshi/pull/3568): Fix the Windows FFM `getProcess(pid)` and `getProcesses(pids)` returning a process that `getProcesses()` does not list, reporting a recently exited process as running with no path, no threads, and no CPU time - [@dbwiddis](https://github.com/dbwiddis).
* [#3569](https://github.com/oshi/oshi/pull/3569): Fix three JNA/FFM divergences on the file-system and network paths: the macOS FFM file store never bailed when the DiskArbitration session failed to open (the guard tested a foreign pointer for Java `null`, which it can never be); Windows volumes whose mount-point list exceeds the buffer were dropped rather than re-read on `ERROR_MORE_DATA` (missing entirely on JNA, keyed on the wrong error code on FFM); and the Windows FFM TCP/UDP connection queries could transiently return no connections under connection churn, where JNA retries on `ERROR_INSUFFICIENT_BUFFER` - [@dbwiddis](https://github.com/dbwiddis).
* [#3573](https://github.com/oshi/oshi/pull/3573): Report Linux VRAM from NVML rather than summing the prefetchable PCI BARs, which measures the card's address aperture (capped at 256 MiB without Resizable BAR) instead of its memory size - [@Krillsson](https://github.com/Krillsson).
* [#3574](https://github.com/oshi/oshi/pull/3574): Never report a decrease in a BSD process's or thread's kernel or user time across `updateAttributes()`. DragonFly's `ps` `TIME` column sums only the currently live LWPs, so an exiting thread takes its accumulated CPU time out of the process total - [@dbwiddis](https://github.com/dbwiddis).
* [#3577](https://github.com/oshi/oshi/pull/3577): Fix macOS `OSProcess#getArguments()` and `getEnvironmentVariables()` corrupting every entry after one containing a non-ASCII character. The `KERN_PROCARGS2` parser advanced its offset by each entry's length in characters rather than bytes, landing mid-character and returning garbage in place of the remaining arguments - [@dbwiddis](https://github.com/dbwiddis).
* [#3578](https://github.com/oshi/oshi/pull/3578): Fix the Windows JNA AMD GPU path reporting a power draw of -1 on Overdrive 6-era Radeon cards. Power draw is read through the Overdrive 6 API but was gated on Overdrive N support, rejecting the cards that implement the call; the Overdrive capability check also ignored the library's `supported` flag - [@dbwiddis](https://github.com/dbwiddis).
* [#3579](https://github.com/oshi/oshi/pull/3579): Align the macOS FFM firmware, baseboard, computer system, and CPU manufacturer strings with the JNA backend when decoding IORegistry byte properties, which are NUL-terminated within a fixed-width buffer. The FFM path stripped every NUL and trimmed, so a property holding several NUL-separated strings would be returned concatenated and significant leading or trailing spaces discarded, where the JNA twin stopped at the first NUL. Add `ParseUtil.decodeNulTerminated` and decode through it on both backends - [@dbwiddis](https://github.com/dbwiddis).
* [#3581](https://github.com/oshi/oshi/pull/3581): Fix `ParseUtil.parseHertz` throwing `NumberFormatException` instead of returning the documented -1 when the decimals are introduced by something other than a decimal point, such as the comma separator a localized frequency string can carry - [@dbwiddis](https://github.com/dbwiddis).
* [#3582](https://github.com/oshi/oshi/pull/3582): Fix AIX dropping the highest-pid processes from `getProcesses()`, and `getProcess()` returning null for them, when enough processes spawn between the two `perfstat_process` calls to overrun the padded buffer. Because perfstat sorts by pid, the entry most often lost is the calling JVM's own - [@dbwiddis](https://github.com/dbwiddis).
* [#3583](https://github.com/oshi/oshi/pull/3583): Guarantee `OperatingSystem#getCurrentProcess()` never returns null. It delegated to `getProcess(int)`, which is documented to return null, so a failed read of the calling process left every non-Linux `getCurrentThread()` throwing a `NullPointerException` - [@dbwiddis](https://github.com/dbwiddis).

# 7.3.0 (2026-06-06), 7.3.1 (2026-06-11), 7.3.2 (2026-06-26)

##### New Features

* [#3303](https://github.com/oshi/oshi/pull/3303): Add DragonFly BSD platform support - [@dbwiddis](https://github.com/dbwiddis).
* [#3307](https://github.com/oshi/oshi/pull/3307): Add NetBSD platform support - [@dbwiddis](https://github.com/dbwiddis).
* [#3316](https://github.com/oshi/oshi/pull/3316),
  [#3319](https://github.com/oshi/oshi/pull/3319),
  [#3322](https://github.com/oshi/oshi/pull/3322),
  [#3328](https://github.com/oshi/oshi/pull/3328),
  [#3330](https://github.com/oshi/oshi/pull/3330): Add FreeBSD support to the FFM (`oshi-core-ffm`) implementation - [@dbwiddis](https://github.com/dbwiddis).
* [#3333](https://github.com/oshi/oshi/pull/3333),
  [#3334](https://github.com/oshi/oshi/pull/3334),
  [#3335](https://github.com/oshi/oshi/pull/3335): Add OpenBSD support to the FFM (`oshi-core-ffm`) implementation - [@dbwiddis](https://github.com/dbwiddis).
* [#3339](https://github.com/oshi/oshi/pull/3339): Add Solaris/illumos support to the FFM (`oshi-core-ffm`) implementation - [@dbwiddis](https://github.com/dbwiddis).
* [#3350](https://github.com/oshi/oshi/pull/3350): Add AIX support to the FFM (`oshi-core-ffm`) implementation - [@dbwiddis](https://github.com/dbwiddis).
* [#3360](https://github.com/oshi/oshi/pull/3360): Add NetBSD support to the FFM (`oshi-core-ffm`) implementation - [@dbwiddis](https://github.com/dbwiddis).
* [#3362](https://github.com/oshi/oshi/pull/3362): Add DragonFly BSD support to the FFM (`oshi-core-ffm`) implementation - [@dbwiddis](https://github.com/dbwiddis).
* [#3409](https://github.com/oshi/oshi/pull/3409): Fix AIX `getFileStores()` inode collection: switch to AIX-native `df -F %n %l`, fix NFS mount filtering, correct column parsing, and fix free/used inode swap - [@jank](https://github.com/jank).
* [#3410](https://github.com/oshi/oshi/pull/3410): Fix Linux `getFileStores()` blocking indefinitely on stale NFS mounts by pre-checking NFS server reachability (TCP/2049) before calling `statvfs()` - [@jank](https://github.com/jank).

##### Bug Fixes and Improvements

* [#3320](https://github.com/oshi/oshi/pull/3320): Update to JNA 5.19.0 - [@dbwiddis](https://github.com/dbwiddis).
* [#3349](https://github.com/oshi/oshi/pull/3349): Fix AIX `Uptime.queryUpTime()` regex to accept the `mins` suffix that appears in the first hour past each day boundary - [@dbwiddis](https://github.com/dbwiddis).
* [#3358](https://github.com/oshi/oshi/pull/3358): Add macOS 27 (Golden Gate) codename mapping - [@dbwiddis](https://github.com/dbwiddis).
* [#3365](https://github.com/oshi/oshi/pull/3365): Allow `SystemInfoProvider` SPI discovery on the class path - [@dbwiddis](https://github.com/dbwiddis).
* [#3373](https://github.com/oshi/oshi/pull/3373): Export the `oshi` package from `oshi-core` in the OSGi bundle so the documented `new oshi.SystemInfo()` entry point is usable in OSGi environments - [@dbwiddis](https://github.com/dbwiddis).

# 7.2.0 (2026-05-24), 7.2.1 (2026-05-25)

##### New Features

* [#3234](https://github.com/oshi/oshi/pull/3234): Add `SystemInfoProvider` SPI and `SystemInfoFactory` for automatic selection of the best available OSHI implementation at runtime - [@dbwiddis](https://github.com/dbwiddis).
* [#3238](https://github.com/oshi/oshi/pull/3238): Add native-free Linux `SystemInfoProvider` implementation in `oshi-common`, enabling Linux system info without JNA or FFM dependencies - [@dbwiddis](https://github.com/dbwiddis).
* [#3255](https://github.com/oshi/oshi/pull/3255): Add `BluetoothDevice` enumeration for paired/connected Bluetooth peripherals on Linux, Windows, and macOS - [@dbwiddis](https://github.com/dbwiddis).

##### Bug Fixes and Improvements

* [#3245](https://github.com/oshi/oshi/pull/3245): Fix `MacGlobalMemory.getPhysicalMemory()` returning empty data on Apple Silicon Macs - [@dbwiddis](https://github.com/dbwiddis).
* [#3249](https://github.com/oshi/oshi/pull/3249): Read EDID from `/sys/class/drm` on Linux, fixing display detection on Wayland - [@dbwiddis](https://github.com/dbwiddis).
* [#3278](https://github.com/oshi/oshi/pull/3278),
  [#3280](https://github.com/oshi/oshi/pull/3280): Add `SystemInfoProvider` convenience overloads to `OshiMetrics` constructor, `bindTo`, and `builder` methods - [@dbwiddis](https://github.com/dbwiddis).
* [#3281](https://github.com/oshi/oshi/pull/3281): Fix AIX processor count detection to use LPAR vcpu and SMT configuration instead of frame-level physical processor count - [@dbwiddis](https://github.com/dbwiddis).
* [#3283](https://github.com/oshi/oshi/pull/3283): Fix macOS JNA system CPU ticks overflowing to negative values after long uptimes - [@dbwiddis](https://github.com/dbwiddis).
* [#3299](https://github.com/oshi/oshi/pull/3299): Handle Linux LUKS device-mapper disks without LVM volume names and avoid synthetic `null` paths - [@dbwiddis](https://github.com/dbwiddis).
* [#3300](https://github.com/oshi/oshi/pull/3300): Fix macOS FFM open file limits and strengthen current-process limit coverage - [@dbwiddis](https://github.com/dbwiddis).
* [#3302](https://github.com/oshi/oshi/pull/3302): Fix WrongMethodTypeException for void invokeExact in expression lambdas - [@dbwiddis](https://github.com/dbwiddis).

# 7.1.0 (2026-05-06)

##### New Features

* [#3225](https://github.com/oshi/oshi/pull/3225): Add CgroupInfo API with Linux cgroup v1/v2 support - [@rohan-coder02](https://github.com/rohan-coder02).
* [#3229](https://github.com/oshi/oshi/pull/3229): Support environment variables (`OSHI_*`) for configuration - [@dbwiddis](https://github.com/dbwiddis).
* [#3230](https://github.com/oshi/oshi/pull/3230),
  [#3231](https://github.com/oshi/oshi/pull/3231): Add disk type information (SSD, HDD, Removable, Virtual) - [@dbwiddis](https://github.com/dbwiddis).
* [#3232](https://github.com/oshi/oshi/pull/3232): Add voluntary/involuntary context switch methods to OSProcess - [@dbwiddis](https://github.com/dbwiddis).
* [#3227](https://github.com/oshi/oshi/pull/3227): Add `oshi-metrics` module with Micrometer integration for system metrics following OpenTelemetry semantic conventions - [@dbwiddis](https://github.com/dbwiddis).

##### Bug Fixes and Improvements

* [#3233](https://github.com/oshi/oshi/pull/3233): Use WMI formatted `% Processor Performance` counter for Windows CPU frequency, reporting actual turbo boost speeds above base frequency - [@dbwiddis](https://github.com/dbwiddis).

# 7.0.0 (2026-04-30), 7.0.1 (2026-05-02)

See [Upgrading](UPGRADING.md) for breaking changes and migration guide.

##### Breaking Changes

* [#3180](https://github.com/oshi/oshi/pull/3180): Rename `oshi-core-java25` artifact to `oshi-core-ffm`; rename JPMS module from `com.github.oshi` to `com.github.oshi.ffm`. A redirection pom is provided for the old artifact ID - [@dbwiddis](https://github.com/dbwiddis).
* [#3181](https://github.com/oshi/oshi/pull/3181): Merge `oshi-core-java11` into `oshi-core`; `oshi-core` now includes a module descriptor (`com.github.oshi`). A redirection pom is provided for the old `oshi-core-java11` artifact ID - [@dbwiddis](https://github.com/dbwiddis).
* [#3182](https://github.com/oshi/oshi/pull/3182): Remove deprecated `OSProcess.getResidentSetSize()` (use `getResidentMemory()` or `getPrivateResidentMemory()`), `oshi.PlatformEnum` and `oshi.PlatformEnumFFM` (use `oshi.util.PlatformEnum`), `SystemInfo.getCurrentPlatform()` and `SystemInfoFFM` (use `oshi.util.PlatformEnum.getCurrentPlatform()` and `oshi.ffm.SystemInfo`), and misspelled `GlobalConfig` constants - [@dbwiddis](https://github.com/dbwiddis).

##### New Features

* [#3183](https://github.com/oshi/oshi/pull/3183): Add `@PublicApi` annotation to all SemVer-guaranteed API types in `oshi.hardware`, `oshi.software.os`, both `SystemInfo` entry points, and `PlatformEnum` - [@dbwiddis](https://github.com/dbwiddis).

##### Bug Fixes and Improvements

* [#3195](https://github.com/oshi/oshi/pull/3195): Add fast path to `OSFileStore.updateAttributes()` using direct stat/statfs calls instead of re-enumerating all filesystems - [@dbwiddis](https://github.com/dbwiddis).

##### JPMS Package Moves

* [#3220](https://github.com/oshi/oshi/pull/3220): Move `oshi-core-ffm` utility classes from `oshi.util.gpu`, `oshi.util.platform.mac`, and `oshi.util.platform.windows` packages to `oshi.ffm.util.gpu`, `oshi.ffm.util.platform.mac`, and `oshi.ffm.util.platform.windows`. This eliminates split-package conflicts so `oshi-core` and `oshi-core-ffm` can coexist on the module path - [@dbwiddis](https://github.com/dbwiddis).

# 6.12.0 (2026-04-20)

##### New Features

Complete migration to new FFM module.

* [#3127](https://github.com/oshi/oshi/pull/3127): Add oshi-benchmark module with JMH benchmarks comparing JNA and FFM implementations - [@dbwiddis](https://github.com/dbwiddis).
* [#3130](https://github.com/oshi/oshi/pull/3130),
  [#3132](https://github.com/oshi/oshi/pull/3132),
  [#3133](https://github.com/oshi/oshi/pull/3133),
  [#3134](https://github.com/oshi/oshi/pull/3134),
  [#3135](https://github.com/oshi/oshi/pull/3135),
  [#3138](https://github.com/oshi/oshi/pull/3138),
  [#3140](https://github.com/oshi/oshi/pull/3140): Create oshi-common module; move JNA-free common code to enable future FFM-only consumers - [@dbwiddis](https://github.com/dbwiddis).
* [#3150](https://github.com/oshi/oshi/pull/3150): Add JNA vs FFM native comparison test suite validating API parity across all OSHI components - [@dbwiddis](https://github.com/dbwiddis).

##### Bug fixes / Improvements
* [#3126](https://github.com/oshi/oshi/pull/3126): FFM migration of WindowsOSProcess - [@rohan-coder02](https://github.com/rohan-coder02).
* [#3128](https://github.com/oshi/oshi/pull/3128): Fix Mac FFM TIMEVAL struct layout missing 4-byte trailing padding - [@dbwiddis](https://github.com/dbwiddis).
* [#3136](https://github.com/oshi/oshi/pull/3136): Push Linux USER_HZ and PAGE_SIZE into JNA/FFM OS subclasses; wire through HAL, processor, memory, process, and thread classes - [@dbwiddis](https://github.com/dbwiddis).
* [#3139](https://github.com/oshi/oshi/pull/3139): Split LinuxGraphicsCard, LinuxGpuStats, and NvmlUtil across modules - [@dbwiddis](https://github.com/dbwiddis).
* [#3141](https://github.com/oshi/oshi/pull/3141): Split WindowsOSProcess into superclass with JNA/FFM subclasses; add VersionHelpersFFM; remove TOKEN_DUPLICATE - [@dbwiddis](https://github.com/dbwiddis).
* [#3143](https://github.com/oshi/oshi/pull/3143): Move PerfmonConstants, WindowsPowerSource, and WindowsOSFileStore to oshi-common; set up Windows driver, hardware, and software packages - [@dbwiddis](https://github.com/dbwiddis).
* [#3144](https://github.com/oshi/oshi/pull/3144): Move ThreadInfo, MacSoundCard, and MacOSThread to oshi-common; set up macOS driver, hardware, and software packages - [@dbwiddis](https://github.com/dbwiddis).
* [#3145](https://github.com/oshi/oshi/pull/3145): Move macOS OperatingSystem tree to oshi-common; split MacFileSystem and MacOSFileStore; add JNA suffix to remaining OS classes - [@dbwiddis](https://github.com/dbwiddis).
* [#3146](https://github.com/oshi/oshi/pull/3146),
  [#3147](https://github.com/oshi/oshi/pull/3147),
  [#3149](https://github.com/oshi/oshi/pull/3149): Move macOS HardwareAbstractionLayer tree to oshi-common - [@dbwiddis](https://github.com/dbwiddis).
* [#3152](https://github.com/oshi/oshi/pull/3152): Fix FFM TCP stats sysctl failure on Apple Silicon; suppress missing AppleHDA.kext log noise on ARM macOS - [@dbwiddis](https://github.com/dbwiddis).
* [#3153](https://github.com/oshi/oshi/pull/3153): Fix FFM network stats to use two-call sysctl pattern matching JNA approach - [@dbwiddis](https://github.com/dbwiddis).
* [#3154](https://github.com/oshi/oshi/pull/3154): Improve API documentation: usage examples, platform notes, cross-references, JEP 472 guidance, and virtual memory model differences - [@dbwiddis](https://github.com/dbwiddis).
* [#3160](https://github.com/oshi/oshi/pull/3160): Fix LinuxSensors fan and voltage discovery passing wrong path to getSensorFilesFromPath - [@dbwiddis](https://github.com/dbwiddis).
* [#3161](https://github.com/oshi/oshi/pull/3161): Add Linux hardware unit tests; fix parseDecimalMemorySizeToBinary for single-char suffixes; use platform-independent path separators - [@dbwiddis](https://github.com/dbwiddis).
* [#3164](https://github.com/oshi/oshi/pull/3164),
  [#3167](https://github.com/oshi/oshi/pull/3167),
  [#3168](https://github.com/oshi/oshi/pull/3168),
  [#3170](https://github.com/oshi/oshi/pull/3170): Complete FFM perfmon driver migration with all wildcard and non-wildcard counters; add PDH vs WMI and JNA vs FFM comparison tests - [@dbwiddis](https://github.com/dbwiddis).
* [#3171](https://github.com/oshi/oshi/pull/3171): Add FFM registry drivers for HKEY_PERFORMANCE_DATA process and thread data; extract PerfCounterBlock POJOs to oshi-common - [@dbwiddis](https://github.com/dbwiddis).
* [#3172](https://github.com/oshi/oshi/pull/3172): Extract common Windows perfmon/registry driver code to oshi-common; reduce duplication between JNA and FFM implementations - [@dbwiddis](https://github.com/dbwiddis).
* [#3173](https://github.com/oshi/oshi/pull/3173),
  [#3174](https://github.com/oshi/oshi/pull/3174): Migrate WMI drivers to FFM - [@dbwiddis](https://github.com/dbwiddis).
* [#3175](https://github.com/oshi/oshi/pull/3175),
  [#3176](https://github.com/oshi/oshi/pull/3176): Migrate all remaining Windows hardware classes to FFM  - [@dbwiddis](https://github.com/dbwiddis).
* [#3177](https://github.com/oshi/oshi/pull/3177): Migrate Windows software OS classes to FFM - [@dbwiddis](https://github.com/dbwiddis).
* [#3178](https://github.com/oshi/oshi/pull/3178): Remove oshi-core source tree from oshi-core-java25; port Windows sessions, services, and remaining OS classes to FFM - [@dbwiddis](https://github.com/dbwiddis).

# 6.11.0 (2026-04-04), 6.11.1 (2026-04-07)

##### New Features
* [#3082](https://github.com/oshi/oshi/pull/3082): Add `getResidentMemory()` and `getPrivateResidentMemory()` to OSProcess, separating true RSS from the private/footprint memory shown by graphical system monitors. Deprecate `getResidentSetSize()` - [@dyorgio](https://github.com/dyorgio), [@dbwiddis](https://github.com/dbwiddis).
* [#3088](https://github.com/oshi/oshi/pull/3088),
  [#3089](https://github.com/oshi/oshi/pull/3089),
  [#3092](https://github.com/oshi/oshi/pull/3092),
  [#3095](https://github.com/oshi/oshi/pull/3095): Add GPU metrics to GraphicsCard - [@dbwiddis](https://github.com/dbwiddis).
* [#3107](https://github.com/oshi/oshi/pull/3107): Add configurable privilege escalation on Linux - [@rohan-coder02](https://github.com/rohan-coder02).
* [#3112](https://github.com/oshi/oshi/pull/3112): Move platform detection into PlatformEnum; introduce oshi.ffm.SystemInfo. Deprecate `SystemInfo.getCurrentPlatform()` and `SystemInfoFFM` - [@dbwiddis](https://github.com/dbwiddis).

##### Bug fixes / Improvements
* [#3086](https://github.com/oshi/oshi/pull/3086): DXGI-based VRAM detection for Windows GPU adapters - [@dbwiddis](https://github.com/dbwiddis).
* [#3087](https://github.com/oshi/oshi/pull/3087): Filter disabled Windows GPU adapters and order by DXGI enumeration - [@dbwiddis](https://github.com/dbwiddis).
* [#3091](https://github.com/oshi/oshi/pull/3091): Add Apple Silicon SMC sensor support - [@dbwiddis](https://github.com/dbwiddis).
* [#3087](https://github.com/oshi/oshi/pull/3087): Correct PowerSupply units on Linux - [@benplotke](https://github.com/benplotke).
* [#3014](https://github.com/oshi/oshi/pull/3014): Implement COM, WMI, PDH and FileSystem in Windows FFM - [@rohan-coder02](https://github.com/rohan-coder02).
* [#3104](https://github.com/oshi/oshi/pull/3104): Migrate remaining mac OperatingSystem JNA to FFM - [@dbwiddis](https://github.com/dbwiddis).
* [#3109](https://github.com/oshi/oshi/pull/3109),
  [#3110](https://github.com/oshi/oshi/pull/3110),
  [#3111](https://github.com/oshi/oshi/pull/3111): Migrate mac HardwareAbstractionLayer JNA to FFM - [@dbwiddis](https://github.com/dbwiddis).
* [#3113](https://github.com/oshi/oshi/pull/3113): Implement FFM-based CUPS printer support for macOS - [@dbwiddis](https://github.com/dbwiddis).
* [#3119](https://github.com/oshi/oshi/pull/3119): Fix resource leaks and flaky test in `PrivilegedUtil` - [@dbwiddis](https://github.com/dbwiddis).
* [#3117](https://github.com/oshi/oshi/pull/3117),
  [#3120](https://github.com/oshi/oshi/pull/3120),
  [#3121](https://github.com/oshi/oshi/pull/3121): Port Linux JNA classes to FFM - [@dbwiddis](https://github.com/dbwiddis).
* [#3122](https://github.com/oshi/oshi/pull/3122): Refactor USB device classes to reduce duplication - [@dbwiddis](https://github.com/dbwiddis).
* [#3124](https://github.com/oshi/oshi/pull/3124): Fix Windows battery remaining capacity percent not reflecting IOCTL values - [@dbwiddis](https://github.com/dbwiddis).
* [#3125](https://github.com/oshi/oshi/pull/3125): Refactor PowerSource hierarchy and add Windows FFM implementation - [@dbwiddis](https://github.com/dbwiddis).

# 6.10.0 (2026-02-22)

##### New Features
* [#3077](https://github.com/oshi/oshi/pull/3077): Add label to HWPartition - [@dbwiddis](https://github.com/dbwiddis).
* [#3078](https://github.com/oshi/oshi/pull/3078): Add new API for Printer info - [@dbwiddis](https://github.com/dbwiddis).

# 6.9.0 (2025-09-18), 6.9.1 (2025-10-18), 6.9.2 (2025-12-20), 6.9.3 (2025-01-28)

##### New Features
* [#2925](https://github.com/oshi/oshi/pull/2925): Introduced oshi-core-java25 module that intends to provide FFM support - [@rohan-coder02](https://github.com/rohan-coder02).
* [#2949](https://github.com/oshi/oshi/pull/2949): Implement MacOperatingSystem using FFM - [@dbwiddis](https://github.com/dbwiddis).
* [#2959](https://github.com/oshi/oshi/pull/2959),
  [#2968](https://github.com/oshi/oshi/pull/2968): Implement WindowsOperatingSystem using FFM - [@rohan-coder02](https://github.com/rohan-coder02).
* [#2990](https://github.com/oshi/oshi/pull/2990): Add methods for calculating CPU usage with two arrays - [@dbwiddis](https://github.com/dbwiddis).
* [#2991](https://github.com/oshi/oshi/pull/2991): Add installed apps, network params, internet protocols API in Windows FFM - [@rohan-coder02](https://github.com/rohan-coder02).
* [#3007](https://github.com/oshi/oshi/pull/3007): Add ffm implementation for hal.memory [@wolfs](https://github.com/wolfs).

##### Bug fixes / Improvements
* [#2946](https://github.com/oshi/oshi/pull/2946): Add Hyper-V VM mac address - [@chunzhennn](https://github.com/chunzhennn).
* [#2960](https://github.com/oshi/oshi/pull/2960): Include Apple Silicon MacDisplay registry options - [@dbwiddis](https://github.com/dbwiddis).
* [#2966](https://github.com/oshi/oshi/pull/2966): Add macOS 26 (Tahoe) codename mapping - [@zacharee](https://github.com/zacharee).
* [#2973](https://github.com/oshi/oshi/pull/2973): Handle DWORD registry keys in Windows Installed Apps implementation - [@dbwiddis](https://github.com/dbwiddis).
* [#2983](https://github.com/oshi/oshi/pull/2983): JNA 5.18.0 - [@dbwiddis](https://github.com/dbwiddis).
* [#3006](https://github.com/oshi/oshi/pull/3006): Remove animal-sniffer-maven-plugin - [@arun-misra](https://github.com/arun-misra).
* [#2974](https://github.com/oshi/oshi/pull/2974): Use simple xml parsing on MacInstalledApps, support more info/version from app plist, inclusing binary format - [@dyorgio](https://github.com/dyorgio).
* [#2975](https://github.com/oshi/oshi/pull/2975): Query Mac apps in xml formatting using internal xml parsing utils - [@dyorgio](https://github.com/dyorgio).
* [#3024](https://github.com/oshi/oshi/pull/3024): Add RegistryUtil class in oshi-core to handle unexpected registry types - [@rohan-coder02](https://github.com/rohan-coder02).
* [#3040](https://github.com/oshi/oshi/pull/3040): Filter out any USBC powersources on Linux - [@mprins](https://github.com/mprins).
* [#3041](https://github.com/oshi/oshi/pull/3041): Use systemd as preferred native method for session list - [@dbwiddis](https://github.com/dbwiddis).
* [#3057](https://github.com/oshi/oshi/pull/3057): FileSystem fixes and optimization - [@dyorgio](https://github.com/dyorgio).
* [#3064](https://github.com/oshi/oshi/pull/3064): Handle binary registry values in WindowsGraphicsCard - [@dbwiddis](https://github.com/dbwiddis).

# 6.8.0 (2025-03-22), 6.8.1 (2025-04-15), 6.8.2 (2025-05-31), 6.8.3 (2025-08-16)

##### New Features
* [#2851](https://github.com/oshi/oshi/pull/2851): Report installed apps stats on mac, windows, and linux - [@rohan-coder02](https://github.com/rohan-coder02).
* [#2854](https://github.com/oshi/oshi/pull/2854): Add raw access to map structures in proc filesystem - [@jdeppe-pivotal](https://github.com/jdeppe-pivotal).

##### Bug fixes / Improvements
* [#2849](https://github.com/oshi/oshi/pull/2849): Include 3D controller ([0302]) in Linux GPU detection - [@lesley29](https://github.com/lesley29).
* [#2868](https://github.com/oshi/oshi/pull/2868): Fix windows thread details collection - [@dbwiddis](https://github.com/dbwiddis).
* [#2889](https://github.com/oshi/oshi/pull/2889): Handle system date format on macOS getInstalledApps output parsing - [@dyorgio](https://github.com/dyorgio).
* [#2941](https://github.com/oshi/oshi/pull/2941): Add get monitor model to the EdidUtil Class - [@ayonization](https://github.com/ayonization).
* [#2939](https://github.com/oshi/oshi/pull/2939): Add get preferred resolution to the EdidUtil Class - [@ayonization](https://github.com/ayonization).
* [#2902](https://github.com/oshi/oshi/pull/2902): Deduplicate installed applications using Set across Windows, Linux, MacOS and Read both 32-bit, 64-bit Windows registry keys when fetching installed apps - [@rohan-coder02](https://github.com/rohan-coder02).
* [#2908](https://github.com/oshi/oshi/pull/2908): Fix Windows cache size - [@lesley29](https://github.com/dbwiddis).
* [#2912](https://github.com/oshi/oshi/pull/2912): Installed apps feature for AIX - [@rohan-coder02](https://github.com/rohan-coder02).
* [#2926](https://github.com/oshi/oshi/pull/2926): Exclude CD-ROM from Windows FileSystem localOnly query - [@cesnekmichal](https://github.com/cesnekmichal).
* [#2929](https://github.com/oshi/oshi/pull/2929): Improve Linux temperature sensor selection - [@dbwiddis](https://github.com/dbwiddis).

# 6.7.0 (2025-02-25), 6.7.1 (2025-03-12)

##### New Features
* [#2814](https://github.com/oshi/oshi/pull/2814): Fetch Windows sensor information via jLibreHardwareMonitor - [@pandalxb](https://github.com/pandalxb).

##### Bug fixes / Improvements
* [#2805](https://github.com/oshi/oshi/pull/2805): Fix EdidUtil.getManufacturerID() not reading all bits of id - [@JonathanTheDev](https://github.com/JonathanTheDev).
* [#2815](https://github.com/oshi/oshi/pull/2815): Trim the trailing NUL of /proc/device-tree/model - [@Glavo](https://github.com/Glavo).
* [#2835](https://github.com/oshi/oshi/pull/2835): Configure bnd-maven-plugin to make librehardwaremonitor optional - [@merks](https://github.com/merks).
* [#2838](https://github.com/oshi/oshi/pull/2838): Improve Windows baseboard model identification - [@dbwiddis](https://github.com/dbwiddis).
* [#2841](https://github.com/oshi/oshi/pull/2841): Resolve Windows Server 2025 on older JDKs - [@dbwiddis](https://github.com/dbwiddis).
* [#2843](https://github.com/oshi/oshi/pull/2843): Allow System Properties to override oshi.properties values - [@dbwiddis](https://github.com/dbwiddis).
* [#2846](https://github.com/oshi/oshi/pull/2846): Optimize netstat calls using /proc files - [@rohan-coder02](https://github.com/rohan-coder02).

# 6.6.0 (2024-04-13), 6.6.1 (2024-05-26), 6.6.2 (2024-07-21), 6.6.3 (2024-08-20), 6.6.4 (2024-09-15), 6.6.5 (2024-09-16), 6.6.6 (2025-01-25)

##### New Features
* [#2603](https://github.com/oshi/oshi/pull/2603),
  [#2625](https://github.com/oshi/oshi/pull/2625): Add part number to Physical Memory - [@BartekDziurowicz](https://github.com/BartekDziurowicz), [@dbwiddis](https://github.com/dbwiddis).
* [#2644](https://github.com/oshi/oshi/pull/2644): Add serial number to Physical Memory - [@Tegrason](https://github.com/Tegrason).

##### Bug fixes / Improvements
* [#2605](https://github.com/oshi/oshi/pull/2605): Reduce CpuStat.getSystemCpuLoadticks memory allocation pressure - [@chrisribble](https://github.com/chrisribble).
* [#2612](https://github.com/oshi/oshi/pull/2612): Use 1k buffer in FileUtils.readLines to reduce heap allocation pressure - [@chrisribble](https://github.com/chrisribble).
* [#2621](https://github.com/oshi/oshi/pull/2621): Cache thread counters when updating OS Process with suspended state - [@dbwiddis](https://github.com/dbwiddis).
* [#2626](https://github.com/oshi/oshi/pull/2626): Make sys and dev paths on Linux configurable - [@dbwiddis](https://github.com/dbwiddis).
* [#2627](https://github.com/oshi/oshi/pull/2627): Add more SMBIOSMemoryType values - [@dbwiddis](https://github.com/dbwiddis).
* [#2645](https://github.com/oshi/oshi/pull/2645): fix getOwningProcessId sometimes return -1 on 64x linux - [@yourancc](https://github.com/yourancc).
* [#2660](https://github.com/oshi/oshi/pull/2660): Add macOS 15 (Sequoia) to version properties - [@dbwiddis](https://github.com/dbwiddis).
* [#2662](https://github.com/oshi/oshi/pull/2662): Only warn on duplicate properties files if they differ - [@dbwiddis](https://github.com/dbwiddis).
* [#2692](https://github.com/oshi/oshi/pull/2692): Do not log errors for reading process arguments on Linux - [@wolfs](https://github.com/wolfs).
* [#2704](https://github.com/oshi/oshi/pull/2704): Properly parse CPU vendor when lscpu not available - [@dbwiddis](https://github.com/dbwiddis).
* [#2705](https://github.com/oshi/oshi/pull/2705): Restore optional legacy method of calculating Windows System CPU - [@dbwiddis](https://github.com/dbwiddis).
* [#2711](https://github.com/oshi/oshi/pull/2711): Do not log error on macOS for hw.nperflevels - [@Puppy4C](https://github.com/Puppy4C).
* [#2722](https://github.com/oshi/oshi/pull/2722): Fix speed value for LinuxNetworkIF - [@Puppy4C](https://github.com/Puppy4C).
* [#2724](https://github.com/oshi/oshi/pull/2724): Clarify IO bytes documentation on OSProcess - [@dbwiddis](https://github.com/dbwiddis).
* [#2725](https://github.com/oshi/oshi/pull/2725): Reduce redundant logging on perf counter failures - [@dbwiddis](https://github.com/dbwiddis).
* [#2726](https://github.com/oshi/oshi/pull/2726): JNA 5.15.0 - [@dbwiddis](https://github.com/dbwiddis).
* [#2740](https://github.com/oshi/oshi/pull/2740): Fix Linux CPU thermal zone path string - [@1056227556](https://github.com/1056227556).
* [#2793](https://github.com/oshi/oshi/pull/2793): Enable configurable prioritization of thermal zones - [@joerg1985](https://github.com/joerg1985).
* [#2796](https://github.com/oshi/oshi/pull/2796): Support memory speed units of MT/s - [@dbwiddis](https://github.com/dbwiddis).

# 6.5.0 (2024-03-10)

##### New Features
* [#2592](https://github.com/oshi/oshi/pull/2592): Add getFeatureFlags method to CentralProcessor API - [@dbwiddis](https://github.com/dbwiddis).

# 6.4.0 (2022-12-02), 6.4.1 (2023-03-18), 6.4.2 (2023-05-02), 6.4.3 (2023-06-06), 6.4.4 (2023-07-01), 6.4.5 (2023-08-20), 6.4.6 (2023-09-24), 6.4.7 (2023-11-01), 6.4.8 (2023-11-24), 6.4.9 (2023-12-10), 6.4.10 (2023-12-23), 6.4.11 (2024-01-11), 6.4.12 (2024-02-10), 6.4.13 (2024-02-25)

##### New Features
* [#2261](https://github.com/oshi/oshi/pull/2261): Add getThreadId, getCurrentThread and getCurrentProcess to OperatingSystem API - [@dbwiddis](https://github.com/dbwiddis).

##### Bug fixes / Improvements
* [#2259](https://github.com/oshi/oshi/pull/2259): Cache AIX partition list to reduce disk reads from lspv - [@dbwiddis](https://github.com/dbwiddis).
* [#2260](https://github.com/oshi/oshi/pull/2260): Use regex to pre-filter to parseable CPU numbers for ARM Macs - [@dbwiddis](https://github.com/dbwiddis).
* [#2262](https://github.com/oshi/oshi/pull/2262): Consistent treatment of AIX tick lengths - [@dbwiddis](https://github.com/dbwiddis).
* [#2264](https://github.com/oshi/oshi/pull/2264): Don't assume ticks match logical processor count - [@dbwiddis](https://github.com/dbwiddis).
* [#2292](https://github.com/oshi/oshi/pull/2292): Update to JNA 5.13.0 - [@dbwiddis](https://github.com/dbwiddis).
* [#2315](https://github.com/oshi/oshi/pull/2315),
  [#2318](https://github.com/oshi/oshi/pull/2318): Fix parsing generally and for FreeBSD cpu detection - [@decketron](https://github.com/decketron).
* [#2327](https://github.com/oshi/oshi/pull/2327): Improve Udev exception handling - [@dbwiddis](https://github.com/dbwiddis).
* [#2329](https://github.com/oshi/oshi/pull/2329): Allow using SLF4J 1 in OSGi containers - [@mshabarov](https://github.com/mshabarov).
* [#2361](https://github.com/oshi/oshi/pull/2361): Convert per-process CPU ticks on Apple Silicon to milliseconds - [@dbwiddis](https://github.com/dbwiddis).
* [#2362](https://github.com/oshi/oshi/pull/2362): Make use of Kstat2 configurable - [@dbwiddis](https://github.com/dbwiddis).
* [#2377](https://github.com/oshi/oshi/pull/2377): Graceful fallback for macOS Process user or group name - [@dbwiddis](https://github.com/dbwiddis).
* [#2393](https://github.com/oshi/oshi/pull/2393): Get threadId by syscall when gettid not available - [@silencewood](https://github.com/silencewood).
* [#2394](https://github.com/oshi/oshi/pull/2394): Fix bit shifting in CPUID calculation - [@dbwiddis](https://github.com/dbwiddis).
* [#2396](https://github.com/oshi/oshi/pull/2396): Add command-line fallbacks for udev and sysfs processor info - [@dbwiddis](https://github.com/dbwiddis).
* [#2407](https://github.com/oshi/oshi/pull/2407): Improve performance of Linux User and Group name queries - [@dbwiddis](https://github.com/dbwiddis).
* [#2421](https://github.com/oshi/oshi/pull/2421): Handle non-unique UUIDs in demo ComputerID class - [@dbwiddis](https://github.com/dbwiddis).
* [#2427](https://github.com/oshi/oshi/pull/2427): Lookup hardware implementer if lscpu fails to do so - [@dbwiddis](https://github.com/dbwiddis).
* [#2434](https://github.com/oshi/oshi/pull/2434): Fix Windows OS Process logic to use registry values - [@tzfun](https://github.com/tzfun).
* [#2443](https://github.com/oshi/oshi/pull/2443): Include IPConnections on macOS that listen on both IPv4 and IPv6 protocols - [@rieck0](https://github.com/rieck0).
* [#2446](https://github.com/oshi/oshi/pull/2446): Fix parsing Loongson CPU names - [@Glavo](https://github.com/Glavo).
* [#2460](https://github.com/oshi/oshi/pull/2460): Fix AIX tests for virtual/unused drives - [@dbwiddis](https://github.com/dbwiddis).
* [#2480](https://github.com/oshi/oshi/pull/2480): Use sysfs as a backup for Linux power supply without udev - [@dbwiddis](https://github.com/dbwiddis).
* [#2487](https://github.com/oshi/oshi/pull/2487): Improve performance of thread details query for a single process - [@dbwiddis](https://github.com/dbwiddis).
* [#2514](https://github.com/oshi/oshi/pull/2514): Fix NPE in ProcessorIdentifier edge case - [@dbwiddis](https://github.com/dbwiddis).
* [#2527](https://github.com/oshi/oshi/pull/2527): Remove unicode degree sign from output to improve portability - [@dbwiddis](https://github.com/dbwiddis).
* [#2533](https://github.com/oshi/oshi/pull/2533): Changed GPU info gathering mechanism on Windows - [@komelgman](https://github.com/komelgman).
* [#2436](https://github.com/oshi/oshi/pull/2436),
  [#2535](https://github.com/oshi/oshi/pull/2535): Fall back to vendor frequency on failed max on Windows - [@dbwiddis](https://github.com/dbwiddis).
* [#2538](https://github.com/oshi/oshi/pull/2538): JNA 5.14.0 - [@dbwiddis](https://github.com/dbwiddis).
* [#2545](https://github.com/oshi/oshi/pull/2545): Improve calculations for Linux CPU max frequency - [@dbwiddis](https://github.com/dbwiddis).
* [#2548](https://github.com/oshi/oshi/pull/2548): Support Apple M3 chip - [@dbwiddis](https://github.com/dbwiddis).
* [#2549](https://github.com/oshi/oshi/pull/2549): Add newer Intel and AMD architectures - [@dbwiddis](https://github.com/dbwiddis).
* [#2559](https://github.com/oshi/oshi/pull/2559): Improve handling of missing JNA classes in LinuxOperatingSystem init - [@dbwiddis](https://github.com/dbwiddis).
* [#2562](https://github.com/oshi/oshi/pull/2562): Allow opting out of use of udev via LinuxOperatingSystem- [@chadlwilson](https://github.com/chadlwilson).
* [#2278](https://github.com/oshi/oshi/pull/2278): Use lscpu Model Name as backup for cpuName - [@13276965576](https://github.com/13276965576).
* [#2588](https://github.com/oshi/oshi/pull/2588): Fix parsing of strings to long arrays - [@cl728](https://github.com/cl728).

# 6.3.0 (2022-10-16), 6.3.1 (2022-10-30), 6.3.2 (2022-11-16)

##### New Features
* [#2129](https://github.com/oshi/oshi/pull/2129): Added JMX demo project - [@SalvadorRomo](https://github.com/SalvadorRomo).
* [#2197](https://github.com/oshi/oshi/pull/2197): Added support for Android OS - [@milan-fabian](https://github.com/milan-fabian).
* [#2198](https://github.com/oshi/oshi/pull/2198): Added Processor Cache Information - [@dbwiddis](https://github.com/dbwiddis).
* [#2218](https://github.com/oshi/oshi/pull/2218): Added system-wide per-process open file descriptor limits - [@gitseti](https://github.com/gitseti)
* [#2225](https://github.com/oshi/oshi/pull/2225): Added process specific open file descriptor limits - [@gitseti](https://github.com/gitseti)

##### Bug fixes / Improvements
* [#2179](https://github.com/oshi/oshi/pull/2179): Update JUnit EnabledOnOS for OpenBSD and FreeBSD - [@dbwiddis](https://github.com/dbwiddis).
* [#2180](https://github.com/oshi/oshi/pull/2180): Suppress log warnings for common non-root procfs failures - [@dbwiddis](https://github.com/dbwiddis).
* [#2181](https://github.com/oshi/oshi/pull/2181): Better handling of ARM CPU Names - [@dbwiddis](https://github.com/dbwiddis).
* [#2204](https://github.com/oshi/oshi/pull/2204): Improve performance using parallel streams for processes and threads - [@adrian-kong](https://github.com/adrian-kong).
* [#2212](https://github.com/oshi/oshi/pull/2212): Suppress log warnings for common non-root macOS sysctl failures - [@pavangole](https://github.com/pavangole).
* [#2224](https://github.com/oshi/oshi/pull/2224): Detect Windows Server 2022 in older JDKs - [@dbwiddis](https://github.com/dbwiddis).
* [#2229](https://github.com/oshi/oshi/pull/2229): Fix division by zero on AIX with fewer logical processors than physical processors - [@dbwiddis](https://github.com/dbwiddis).
* [#2243](https://github.com/oshi/oshi/pull/2243): Actually return Windows IP Connections - [@dbwiddis](https://github.com/dbwiddis).

# 6.2.0 (2022-06-26), 6.2.1 (2022-06-29), 6.2.2 (2022-07-20)

##### Performance improvement
This release leverages improvements in JNA 5.12.1 which should significantly improve performance. Finalizers in JNA were replaced by Cleaners, reducing the impact of `Memory` objects in tenured heap space by promptly releasing native memory allocations.

In addition, JNA's `Memory` class now implements `Closeable`. All direct and most indirect allocations of `Memory` in OSHI now have their underlying native allocation freed proactively.
* [#2075](https://github.com/oshi/oshi/pull/2075): Reduce heap thrash with HKEY_PERFORMANCE_DATA buffer - [@dbwiddis](https://github.com/dbwiddis).
* [#2080](https://github.com/oshi/oshi/pull/2080): JNA 5.12.0 - [@dbwiddis](https://github.com/dbwiddis).
* [#2081](https://github.com/oshi/oshi/pull/2081): Proactively free direct native Memory allocations - [@dbwiddis](https://github.com/dbwiddis).
* [#2082](https://github.com/oshi/oshi/pull/2082),
  [#2083](https://github.com/oshi/oshi/pull/2083),
  [#2085](https://github.com/oshi/oshi/pull/2085),
  [#2090](https://github.com/oshi/oshi/pull/2090),
  [#2091](https://github.com/oshi/oshi/pull/2091): Proactively free indirect native Memory allocations - [@dbwiddis](https://github.com/dbwiddis).
* [#2094](https://github.com/oshi/oshi/pull/2094): JNA 5.12.1 - [@dbwiddis](https://github.com/dbwiddis).

##### New Features
* [#2046](https://github.com/oshi/oshi/pull/2046): Added getSystemCpuLoad/getProcessorCpuLoad convenience methods - [@Osiris-Team](https://github.com/Osiris-Team).
* [#2050](https://github.com/oshi/oshi/pull/2050): Implement optional Windows Load Average - [@dbwiddis](https://github.com/dbwiddis).
* [#2118](https://github.com/oshi/oshi/pull/2118): Support Apple M2 chip - [@dbwiddis](https://github.com/dbwiddis).

##### Bug fixes / Improvements
* [#2016](https://github.com/oshi/oshi/pull/2016): Make disabled counter check robust to invalid registry types - [@dbwiddis](https://github.com/dbwiddis).
* [#2033](https://github.com/oshi/oshi/pull/2033): Graceful fallback for CPU Topology without udev - [@dbwiddis](https://github.com/dbwiddis).
* [#2034](https://github.com/oshi/oshi/pull/2034): Fallback or log warning to avoid exception with no udev - [@dbwiddis](https://github.com/dbwiddis).
* [#2039](https://github.com/oshi/oshi/pull/2039): Include PID 0 on macOS - [@dbwiddis](https://github.com/dbwiddis).
* [#2054](https://github.com/oshi/oshi/pull/2054): Prevent NPE when network interface has no statistics - [@dbwiddis](https://github.com/dbwiddis).
* [#2055](https://github.com/oshi/oshi/pull/2055): Fix incomplete collection of child processes - [@marcelkliemannel](https://github.com/marcelkliemannel).
* [#2077](https://github.com/oshi/oshi/pull/2077): Fix processor numbering with Windows Processor Groups - [@dbwiddis](https://github.com/dbwiddis).
* [#2078](https://github.com/oshi/oshi/pull/2078): Support macOS 13 (Ventura) - [@dbwiddis](https://github.com/dbwiddis).
* [#2089](https://github.com/oshi/oshi/pull/2089): PDH wild card counters need English objects but localized instances - [@dbwiddis](https://github.com/dbwiddis).
* [#2097](https://github.com/oshi/oshi/pull/2097): Prefer character classes to alternators in regex - [@varun83388](https://github.com/varun83388).
* [#2095](https://github.com/oshi/oshi/pull/2095): Avoid using reserved identifiers as variable names - [@muhammetgumus](https://github.com/muhammetgumus)
* [#2099](https://github.com/oshi/oshi/pull/2099): Remove useless public constructor for abstract class - [@victorjbassey](https://github.com/victorjbassey).
* [#2124](https://github.com/oshi/oshi/pull/2124): Properly determine Apple Silicon frequency - [@dbwiddis](https://github.com/dbwiddis).
* [#2133](https://github.com/oshi/oshi/pull/2133): Fix NPE for null canonical host name - [@dbwiddis](https://github.com/dbwiddis).

# 6.1.0 (2022-01-20), 6.1.1 (2022-02-13), 6.1.2 (2022-02-14), 6.1.3 (2022-02-22), 6.1.4 (2022-03-01), 6.1.5 (2022-03-15), 6.1.6 (2022-04-10)

##### New Features
* [#1851](https://github.com/oshi/oshi/pull/1851),
  [#1858](https://github.com/oshi/oshi/pull/1858): Add PhysicalProcessor class to expose hybrid processor topology - [@dbwiddis](https://github.com/dbwiddis).
* [#1886](https://github.com/oshi/oshi/pull/1886): Implement Processor Utility to optionally match Windows Task Manager CPU usage - [@dbwiddis](https://github.com/dbwiddis).
* [#1974](https://github.com/oshi/oshi/pull/1974): Enable suppression of disabled perfmon counter warnings - [@dbwiddis](https://github.com/dbwiddis).

##### Bug fixes / Improvements
* [#1831](https://github.com/oshi/oshi/pull/1831): Improve Solaris and AIX process listing using procfs - [@dbwiddis](https://github.com/dbwiddis).
* [#1836](https://github.com/oshi/oshi/pull/1836): Remove all lsof calls and replace with procfs equivalent - [@dbwiddis](https://github.com/dbwiddis).
* [#1837](https://github.com/oshi/oshi/pull/1837): Implement Kstat2 for Solaris 11.4+ - [@dbwiddis](https://github.com/dbwiddis).
* [#1844](https://github.com/oshi/oshi/pull/1844): Update Microarchitecture table - [@dbwiddis](https://github.com/dbwiddis).
* [#1849](https://github.com/oshi/oshi/pull/1849): Use udev for Linux cpu enumeration and frequency - [@dbwiddis](https://github.com/dbwiddis).
* [#1859](https://github.com/oshi/oshi/pull/1859): Fix battery power usage rate on Fedora/RHEL - [@dbwiddis](https://github.com/dbwiddis).
* [#1869](https://github.com/oshi/oshi/pull/1869): Ignore mount headers on AIX filesystem - [@dbwiddis](https://github.com/dbwiddis).
* [#1889](https://github.com/oshi/oshi/pull/1889): Improved calculation of AIX disk reads and writes - [@siddhantdixit](https://github.com/siddhantdixit).
* [#1898](https://github.com/oshi/oshi/pull/1898): Fix Solaris Utmpx structure mapping - [@dbwiddis](https://github.com/dbwiddis).
* [#1909](https://github.com/oshi/oshi/pull/1909): Move configuration string constants to GlobalConfig - [@dbwiddis](https://github.com/dbwiddis).
* [#1933](https://github.com/oshi/oshi/pull/1933): Remove malformed DOCTYPE tags in 6.1.1 release POM files - [@dbwiddis](https://github.com/dbwiddis).
* [#1937](https://github.com/oshi/oshi/pull/1937),
  [#1939](https://github.com/oshi/oshi/pull/1939): Make Processor Utility calculations robust to edge cases - [@dbwiddis](https://github.com/dbwiddis).
* [#1944](https://github.com/oshi/oshi/pull/1944): Get page size, hz, and feature bits from Linux aux vector - [@dbwiddis](https://github.com/dbwiddis).
* [#1945](https://github.com/oshi/oshi/pull/1945): Refactor all binary file reading to use ByteBuffers - [@dbwiddis](https://github.com/dbwiddis).
* [#1949](https://github.com/oshi/oshi/pull/1949): Refine Processor Utility calculations for more precision - [@dbwiddis](https://github.com/dbwiddis).
* [#1950](https://github.com/oshi/oshi/pull/1950): Handle Processor Utility 32-bit counter rollover - [@dbwiddis](https://github.com/dbwiddis).
* [#1960](https://github.com/oshi/oshi/pull/1960),
  [#1962](https://github.com/oshi/oshi/pull/1962): Improve kstat chain locking - [@dbwiddis](https://github.com/dbwiddis).
* [#1966](https://github.com/oshi/oshi/pull/1966): Determine kstat2 branch by attempting to load library - [@dbwiddis](https://github.com/dbwiddis).
* [#1971](https://github.com/oshi/oshi/pull/1971): Show performance and efficiency core total on CPU toString - [@dbwiddis](https://github.com/dbwiddis).
* [#1988](https://github.com/oshi/oshi/pull/1988): Update to JNA 5.11.0 - [@dbwiddis](https://github.com/dbwiddis).
* [#2007](https://github.com/oshi/oshi/pull/2007): Pick one property file to load even with duplicates - [@dbwiddis](https://github.com/dbwiddis).

##### Artifact Removal
* [#1868](https://github.com/oshi/oshi/pull/1868): Remove shaded jar artifact - [@dbwiddis](https://github.com/dbwiddis).

# 6.0.0 (2021-12-31)

##### Breaking Changes
* [#1724](https://github.com/oshi/oshi/pull/1724): Removed deprecated MACOSX value from PlatformEnum and SystemInfo and removed the getCurrentPlatformEnum() method - [@Novaenn](https://github.com/Novaenn).
* [#1725](https://github.com/oshi/oshi/pull/1725): Removed deprecated process sorting methods from the OperatingSystem class - [@varnaa](https://github.com/varnaa).
* [#1729](https://github.com/oshi/oshi/pull/1729): Changed the return value of LinuxOSPRocess and MacOSProcess method getCommandLine() from null-delimited string to space-delimited string - [@prathamgandhi](https://github.com/prathamgandhi).
* [#1730](https://github.com/oshi/oshi/pull/1730): Changed the return value of getServices() from array to list in OperatingSystem - [@adrian-kong](https://github.com/adrian-kong).
* [#1736](https://github.com/oshi/oshi/pull/1736): Changed the return type of the NetworkInterface method getMTU() from int to long in all its OS implementations.  - [@Simba-97](https://github.com/Simba-97).

# 5.8.0 (2021-07-18), 5.8.1 (2021-08-22), 5.8.2 (2021-09-05), 5.8.3 (2021-10-21), 5.8.5 (2021-11-24), 5.8.6 (2021-12-14), 5.8.7 (2021-12-31)

##### New Features
* [#1654](https://github.com/oshi/oshi/pull/1654): API for process arguments and environment - [@basil](https://github.com/basil) and [@dbwiddis](https://github.com/dbwiddis).

##### Bug fixes / Improvements
* [#1673](https://github.com/oshi/oshi/pull/1673): Fix FreeBSD ps command arguments for context switches - [@basil](https://github.com/basil).
* [#1675](https://github.com/oshi/oshi/pull/1675): Replace ps argument lists with enum - [@dbwiddis](https://github.com/dbwiddis).
* [#1678](https://github.com/oshi/oshi/pull/1678): Refactor to fix leaking udev reference in LinuxUsbDevice - [@mattmacleod](https://github.com/mattmacleod).
* [#1680](https://github.com/oshi/oshi/pull/1680): Move supported operating system check out of SystemInfo constructor - [@KyongSik-Yoon](https://github.com/KyongSik-Yoon).
* [#1701](https://github.com/oshi/oshi/pull/1701): Update to JNA 5.9.0 - [@dbwiddis](https://github.com/dbwiddis).
* [#1707](https://github.com/oshi/oshi/pull/1707): Display Windows 11 version for insider builds - [@dbwiddis](https://github.com/dbwiddis).
* [#1711](https://github.com/oshi/oshi/pull/1711),
  [#1749](https://github.com/oshi/oshi/pull/1749): Fix WMI backup table source for process counters - [@dbwiddis](https://github.com/dbwiddis).
* [#1712](https://github.com/oshi/oshi/pull/1712): Align PlatformEnum to JNA Platform type - [@dbwiddis](https://github.com/dbwiddis).
* [#1768](https://github.com/oshi/oshi/pull/1768): Fixed incorrect use of reference equality - [@mythili-rajaraman](https://github.com/mythili-rajaraman).
* [#1792](https://github.com/oshi/oshi/pull/1792): Fix fd leaks in Solaris after Runtime.exec calls - [@shvo123](https://github.com/shvo123).
* [#1796](https://github.com/oshi/oshi/pull/1796): Ban the use of Junit 4 and associated Hamcrest Core - [@mprins](https://github.com/mprins)
* [#1803](https://github.com/oshi/oshi/pull/1803): Configure checkstyle, remove code-assert - [@dbwiddis](https://github.com/dbwiddis).
* [#1808](https://github.com/oshi/oshi/pull/1808): Restrict imports with maven enforcer - [@dbwiddis](https://github.com/dbwiddis).
* [#1812](https://github.com/oshi/oshi/pull/1812): Add tests for all WMI drivers and fix failures - [@dbwiddis](https://github.com/dbwiddis).
* [#1822](https://github.com/oshi/oshi/pull/1822): Fix handle leaks in Windows after Runtime.exec calls - [@shvo123](https://github.com/shvo123).

# 5.7.0 (2021-04-01), 5.7.1 (2021-04-15), 5.7.2 (2021-05-01), 5.7.3 (2021-05-16), 5.7.4 (2021-05-30), 5.7.5 (2021-06-12)

##### New Features
* [#1584](https://github.com/oshi/oshi/pull/1584): Add logical volume group information - [@tausiflife](https://github.com/tausiflife).
* [#1587](https://github.com/oshi/oshi/pull/1587): Add context switches to OSProcess - [@dbwiddis](https://github.com/dbwiddis).
* [#1592](https://github.com/oshi/oshi/pull/1592): Add suspended process and thread state for Windows - [@dbwiddis](https://github.com/dbwiddis).
* [#1626](https://github.com/oshi/oshi/pull/1626): Add getIndex() in NetworkIF and demo of Interfaces - [@angelyouyou](https://github.com/angelyouyou).

##### Bug fixes / Improvements
* [#1585](https://github.com/oshi/oshi/pull/1585): macOS doesn't provide system level context switches or interrupts - [@dbwiddis](https://github.com/dbwiddis).
* [#1596](https://github.com/oshi/oshi/pull/1596): Single COM initialization for groups of queries - [@dbwiddis](https://github.com/dbwiddis).
* [#1603](https://github.com/oshi/oshi/pull/1603): Improve performance of Windows USB device tree parsing - [@dbwiddis](https://github.com/dbwiddis).
* [#1605](https://github.com/oshi/oshi/pull/1605): Cache localized perf counter object strings - [@dbwiddis](https://github.com/dbwiddis).
* [#1608](https://github.com/oshi/oshi/pull/1608): LinuxOSProcess#getOpenFiles returns one more than expected - [@slaha](https://github.com/slaha).
* [#1610](https://github.com/oshi/oshi/pull/1610): Remove redundant check for isLocalInterface - [@barddoo](https://github.com/barddoo).
* [#1614](https://github.com/oshi/oshi/pull/1614): Simplify Windows version parsing using JDK properties - [@dbwiddis](https://github.com/dbwiddis).
* [#1620](https://github.com/oshi/oshi/pull/1620): Reduced log level to debug for fallback class loading - [@UnusualFrog](https://github.com/UnusualFrog).
* [#1628](https://github.com/oshi/oshi/pull/1628): Null check volume name when iterating Mac File Stores - [@dbwiddis](https://github.com/dbwiddis).
* [#1631](https://github.com/oshi/oshi/pull/1631): Null check all CFStrings to prevent exceptions - [@dbwiddis](https://github.com/dbwiddis).
* [#1649](https://github.com/oshi/oshi/pull/1649): Fix macOS and unix sysctl mappings for size_t - [@dbwiddis](https://github.com/dbwiddis).
* [#1657](https://github.com/oshi/oshi/pull/1657): macOS 12 Monterey - [@dbwiddis](https://github.com/dbwiddis).
* [#1662](https://github.com/oshi/oshi/pull/1662): PDH queries shouldn't be localized on Vista+ - [@dbwiddis](https://github.com/dbwiddis).
* [#1664](https://github.com/oshi/oshi/pull/1664): Fix PDH failed query thread safety - [@dbwiddis](https://github.com/dbwiddis).
* [#1665](https://github.com/oshi/oshi/pull/1665): (Java11 branch) JNA needs reflective access to Windows structure mappings - [@vatbub](https://github.com/vatbub).

# 5.6.0 (2021-03-01), 5.6.1 (2021-03-22)

##### New Features
* [#1541](https://github.com/oshi/oshi/pull/1541): Expose the alias of a network interface (Windows and Linux) - [@dornand](https://github.com/dornand).
* [#1546](https://github.com/oshi/oshi/pull/1546): Expose network interface operational status (Windows and Linux) - [@dornand](https://github.com/dornand).
* [#1548](https://github.com/oshi/oshi/pull/1548): Add getter for descendants of a process - [@dbwiddis](https://github.com/dbwiddis).

##### Bug fixes / Improvements
* [#1552](https://github.com/oshi/oshi/pull/1552): Handle exceptions querying Windows user info - [@dbwiddis](https://github.com/dbwiddis).
* [#1562](https://github.com/oshi/oshi/pull/1562): Fix missing space in WMI process query - [@dbwiddis](https://github.com/dbwiddis).
* [#1566](https://github.com/oshi/oshi/pull/1566): Handle new WinAPI Logical Processor Information types - [@dbwiddis](https://github.com/dbwiddis).
* [#1567](https://github.com/oshi/oshi/pull/1567): Handle empty process performance registry query - [@dbwiddis](https://github.com/dbwiddis).
* [#1569](https://github.com/oshi/oshi/pull/1569): Fix udev reference leak in LinuxNetworkIF - [@dbwiddis](https://github.com/dbwiddis).
* [#1576](https://github.com/oshi/oshi/pull/1576): JNA 5.8.0 - [@dbwiddis](https://github.com/dbwiddis).

# 5.5.0 (2021-02-08), 5.5.1 (2021-02-21)

##### New Features
* New `oshi-core-java11` artifact (in beta) intended for modular projects.
* [#1526](https://github.com/oshi/oshi/pull/1526): Make process filtering and sorting more flexible - [@dbwiddis](https://github.com/dbwiddis).

##### Bug fixes / Improvements
* [#1509](https://github.com/oshi/oshi/pull/1509): Directly read M1 CPU IOPlatformDevice registry entries - [@dbwiddis](https://github.com/dbwiddis).
* [#1523](https://github.com/oshi/oshi/pull/1523): Fix Windows partition GUID retrieval - [@dbwiddis](https://github.com/dbwiddis).
* [#1524](https://github.com/oshi/oshi/pull/1524): Fix Windows USB serial number retrieval - [@ymortier](https://github.com/ymortier).
* [#1529](https://github.com/oshi/oshi/pull/1529): JNA 5.7.0 - [@dbwiddis](https://github.com/dbwiddis).
* [#1535](https://github.com/oshi/oshi/pull/1535): Fix NetworkIF.isConnectorPresent() on Windows - [@dornand](https://github.com/dornand).
* [#1536](https://github.com/oshi/oshi/pull/1536): Fix Windows version parsing regression - [@dbwiddis](https://github.com/dbwiddis).

# 5.4.0 (2021-01-18), 5.4.1 (2021-01-24)

##### New Features
* [#1461](https://github.com/oshi/oshi/pull/1461): List TCP and UDP connections - [@dbwiddis](https://github.com/dbwiddis).
* [#1466](https://github.com/oshi/oshi/pull/1466): OpenBSD port - [@mprins](https://github.com/mprins), [@dbwiddis](https://github.com/dbwiddis).
* [#1473](https://github.com/oshi/oshi/pull/1473): List Desktop Windows - [@dbwiddis](https://github.com/dbwiddis).
* [#1476](https://github.com/oshi/oshi/pull/1476): Include ComputerSystem Hardware UUID - [@dbwiddis](https://github.com/dbwiddis).
* [#1478](https://github.com/oshi/oshi/pull/1478): Added configuration properties to exclude/include filestores - [@majster-kat](https://github.com/majster-kat).

##### Bug fixes / Improvements
* [#1464](https://github.com/oshi/oshi/pull/1464): Also get disk statistics from AppleAPFSContainerScheme - [@mpfz0r](https://github.com/mpfz0r).
* [#1485](https://github.com/oshi/oshi/pull/1485),
  [#1493](https://github.com/oshi/oshi/pull/1493): Parse Apple M1 Processor ID info - [@dbwiddis](https://github.com/dbwiddis).
* [#1488](https://github.com/oshi/oshi/pull/1488),
  [#1489](https://github.com/oshi/oshi/pull/1489): Use IOUSB plane to iterate/recurse Mac USB tree - [@dbwiddis](https://github.com/dbwiddis).
* [#1490](https://github.com/oshi/oshi/pull/1490): Apple M1 Baseboard and Firmware backups - [@dbwiddis](https://github.com/dbwiddis).
* [#1494](https://github.com/oshi/oshi/pull/1494): Deprecate MACOSX platform enum - [@dbwiddis](https://github.com/dbwiddis).
* [#1495](https://github.com/oshi/oshi/pull/1495): Report Linux filesystem label - [@dbwiddis](https://github.com/dbwiddis).
* [#1497](https://github.com/oshi/oshi/pull/1497): Don't unnecessarily make lists unmodifiable - [@dbwiddis](https://github.com/dbwiddis).
* [#1498](https://github.com/oshi/oshi/pull/1498): Identify Rosetta as virtual architecture - [@dbwiddis](https://github.com/dbwiddis).
* [#1501](https://github.com/oshi/oshi/pull/1501): Get bare metal Apple M1 CPU info from IODeviceTree - [@dbwiddis](https://github.com/dbwiddis).
* [#1502](https://github.com/oshi/oshi/pull/1502): Fix bitness mismatch on 32-bit OpenBSD - [@dbwiddis](https://github.com/dbwiddis).
* [#1505](https://github.com/oshi/oshi/pull/1505): Fix windows disk transfer time (yet again) - [@dbwiddis](https://github.com/dbwiddis).

# 5.3.0 (2020-10-11), 5.3.1 (2020-10-18), 5.3.2 (2020-10-25), 5.3.3 (2020-10-28), 5.3.4 (2020-11-01), 5.3.5 (2020-11-11), 5.3.6 (2020-11-15), 5.3.7 (2020-12-20)

##### New Features
* [#1350](https://github.com/oshi/oshi/pull/1350): Optionally list loopback and virtual network interfaces - [@zalintyre](https://github.com/zalintyre).
* [#1359](https://github.com/oshi/oshi/pull/1359), [#1379](https://github.com/oshi/oshi/pull/1379): Set suppressed network filesystem types and pseudo filesystem types via config - [@J-Jimmy](https://github.com/J-Jimmy), [@mprins](https://github.com/mprins).
* [#1387](https://github.com/oshi/oshi/pull/1387): Switch tests to JUnit5 and Hamcrest matchers - [@dbwiddis](https://github.com/dbwiddis).

##### Bug fixes / Improvements
* [#1353](https://github.com/oshi/oshi/pull/1353): runNative locale issues on linux - [@dmitraver](https://github.com/dmitraver)
* [#1355](https://github.com/oshi/oshi/pull/1355): Allow variable size structs for macOS IP stat sysctl calls - [@dbwiddis](https://github.com/dbwiddis).
* [#1362](https://github.com/oshi/oshi/pull/1362): Correct invalid Windows processor bitmask logic on 64th core - [@J-Jimmy](https://github.com/J-Jimmy).
* [#1363](https://github.com/oshi/oshi/pull/1363), [#1374](https://github.com/oshi/oshi/pull/1374): Index logical processors by NUMA node - [@dbwiddis](https://github.com/dbwiddis).
* [#1368](https://github.com/oshi/oshi/pull/1368): Backup for getting process name and state - [@J-Jimmy](https://github.com/J-Jimmy).
* [#1375](https://github.com/oshi/oshi/pull/1375): Reduce log level for expected Windows permission failures - [@dbwiddis](https://github.com/dbwiddis).
* [#1380](https://github.com/oshi/oshi/pull/1380): Fix exception sorting child process list on Windows - [@agaponik](https://github.com/agaponik).
* [#1382](https://github.com/oshi/oshi/pull/1382): Fix exception on 32-bit Windows thread stats - [@dbwiddis](https://github.com/dbwiddis).
* [#1388](https://github.com/oshi/oshi/pull/1388): Fix service listing with systemd 245 and newer - [@Szwendacz99](https://github.com/Szwendacz99).
* [#1389](https://github.com/oshi/oshi/pull/1389): Vendor frequency from non-Intel chips - [@dbwiddis](https://github.com/dbwiddis).
* [#1399](https://github.com/oshi/oshi/pull/1399): Fix redundant multiplication in Linux max Freq - [@dbwiddis](https://github.com/dbwiddis).
* [#1400](https://github.com/oshi/oshi/pull/1400): Make Windows System CPU usage Process-group aware - [@dbwiddis](https://github.com/dbwiddis).
* [#1402](https://github.com/oshi/oshi/pull/1402): Don't use localized environment for xrandr - [@dbwiddis](https://github.com/dbwiddis).
* [#1409](https://github.com/oshi/oshi/pull/1409): Parse processor name on Orange Pi - [@dbwiddis](https://github.com/dbwiddis).
* [#1410](https://github.com/oshi/oshi/pull/1410): Adapt to macOS 11 version reverse compatibility - [@dbwiddis](https://github.com/dbwiddis).
* [#1411](https://github.com/oshi/oshi/pull/1411): Add mapping of device and volume to be used for getting uuid - [@tausiflife](https://github.com/tausiflife).
* [#1413](https://github.com/oshi/oshi/pull/1413): Handle macOS unsigned byte ifTypes - [@dbwiddis](https://github.com/dbwiddis).
* [#1419](https://github.com/oshi/oshi/pull/1419): WMI performance improvement demo classes - [@dbwiddis](https://github.com/dbwiddis).
* [#1432](https://github.com/oshi/oshi/pull/1432): Properly round Linux current frequency - [@dbwiddis](https://github.com/dbwiddis).
* [#1434](https://github.com/oshi/oshi/pull/1434): Document unsigned int MTU and update toString - [@dbwiddis](https://github.com/dbwiddis).
* [#1440](https://github.com/oshi/oshi/pull/1440): Add ps backup for command line for macOS Big Sur compatibility - [@dbwiddis](https://github.com/dbwiddis).
* [#1442](https://github.com/oshi/oshi/pull/1442), [#1443](https://github.com/oshi/oshi/pull/1443): FreeBSD CI; fix FreeBSD Test Failures - [@dbwiddis](https://github.com/dbwiddis).
* [#1455](https://github.com/oshi/oshi/pull/1455): Fix hanging prstat call on Solaris thread details - [@dbwiddis](https://github.com/dbwiddis).
* [#1457](https://github.com/oshi/oshi/pull/1457): Fix macOS codename with new versioning scheme - [@dbwiddis](https://github.com/dbwiddis).
* [#1460](https://github.com/oshi/oshi/pull/1460): Fetch thread names on Linux - [@dbwiddis](https://github.com/dbwiddis).

# 4.9.1 / 5.2.1 (2020-07-14), 4.9.2 / 5.2.2 (2020-07-20), 4.9.3 / 5.2.3 (2020-08-09), 4.9.4 / 5.2.4 (2020-08-16), 4.9.5 / 5.2.5 (2020-08-30)

##### New Features
* [#1282](https://github.com/oshi/oshi/pull/1282): (5.x) AIX Port - [@tausiflife](https://github.com/tausiflife), [@dbwiddis](https://github.com/dbwiddis).
* [#1290](https://github.com/oshi/oshi/pull/1290): Demo class matching filestore to partition - [@dbwiddis](https://github.com/dbwiddis).

##### Bug fixes / Improvements
* [#1285](https://github.com/oshi/oshi/pull/1285): Fallback to read properties file from classloader of the class - [@ngyukman](https://github.com/ngyukman).
* [#1298](https://github.com/oshi/oshi/pull/1298): Use lshw as backup for max CPU frequency - [@dbwiddis](https://github.com/dbwiddis), [@Szwendacz99](https://github.com/Szwendacz99)
* [#1299](https://github.com/oshi/oshi/pull/1299): JNA 5.6.0 / macOS 11 Compatibility - [@dbwiddis](https://github.com/dbwiddis)
* [#1302](https://github.com/oshi/oshi/pull/1302): More accurate process start times - [@dbwiddis](https://github.com/dbwiddis).
* [#1307](https://github.com/oshi/oshi/pull/1307): Correctly fetch logical partitions on Windows - [@AnakinHou](https://github.com/AnakinHou).
* [#1310](https://github.com/oshi/oshi/pull/1310): Use fragment size in Linux FileStore size calculation - [@dbwiddis](https://github.com/dbwiddis).
* [#1316](https://github.com/oshi/oshi/pull/1316): Fix ARM architecture parsing - [@dbwiddis](https://github.com/dbwiddis).
* [#1320](https://github.com/oshi/oshi/pull/1320): Avoid NPE for failed Windows registry counter size - [@dbwiddis](https://github.com/dbwiddis).
* [#1327](https://github.com/oshi/oshi/pull/1327): Fix Raspberry Pi sensor parsing - [@dbwiddis](https://github.com/dbwiddis).

# 4.9.0 / 5.2.0 (2020-06-25)

##### New Features
* [#1247](https://github.com/oshi/oshi/pull/1247): Add Automatic-Module-Name to support JPMS - [@dbwiddis](https://github.com/dbwiddis).
* [#1258](https://github.com/oshi/oshi/pull/1258): (5.x) Add threads details of a process - [@tausiflife](https://github.com/tausiflife).
* [#1262](https://github.com/oshi/oshi/pull/1262): Read macOS versions from properties file - [@hkbiet](https://github.com/hkbiet).
* [#1270](https://github.com/oshi/oshi/pull/1270): (5.x) Add page fault info to OSProcess - [@tausiflife](https://github.com/tausiflife).

##### Bug fixes / Improvements
* [#1266](https://github.com/oshi/oshi/pull/1266): Suppress repeated attempts to query failed PDH - [@dbwiddis](https://github.com/dbwiddis).
* [#1267](https://github.com/oshi/oshi/pull/1267): Check proc_pidinfo return value before incrementing numberOfThreads - [@markkulube](https://github.com/markkulube).

# 4.8.0 / 5.1.0 (2020-05-20), 4.8.1 / 5.1.1 (2020-05-30), 4.8.2 / 5.1.2 (2020-06-07)

##### New Features
* [#1240](https://github.com/oshi/oshi/pull/1240): Add a driver for proc/pid/statm - [@dbwiddis](https://github.com/dbwiddis).
* [#1241](https://github.com/oshi/oshi/pull/1241): (5.x) Add code-assert - [@dbwiddis](https://github.com/dbwiddis).
* [#1231](https://github.com/oshi/oshi/pull/1231): Add OSSessions. - [@dbwiddis](https://github.com/dbwiddis).

##### Bug fixes / Improvements
* [#1246](https://github.com/oshi/oshi/pull/1246): Configure data source for OperatingSystem#getSessions - [@dbwiddis](https://github.com/dbwiddis).
* [#1252](https://github.com/oshi/oshi/pull/1252): Fallback to command line if getSessions sanity check fails - [@dbwiddis](https://github.com/dbwiddis).
* [#1256](https://github.com/oshi/oshi/pull/1256): Fix calculation of Linux process start time - [@dbwiddis](https://github.com/dbwiddis).
* [#1237](https://github.com/oshi/oshi/pull/1237): Update Udev to object oriented style - [@dbwiddis](https://github.com/dbwiddis).
* [#1245](https://github.com/oshi/oshi/pull/1245): Refactor PerfCounterQuery classes and fix memory leak - [@dbwiddis](https://github.com/dbwiddis).
* [#1229](https://github.com/oshi/oshi/pull/1229): Changed the linux and solaris virtual memory swapins/outs to count just swaps - [@roeezz](https://github.com/roeezz)

# 5.0.0 (2020-05-05), 5.0.1 (2020-05-06), 5.0.2 (2020-05-14)

##### New Features
* [#1177](https://github.com/oshi/oshi/pull/1177): Remove deprecated code. - [@dbwiddis](https://github.com/dbwiddis).
* [#1178](https://github.com/oshi/oshi/pull/1178): Make NetworkIF an interface. - [@dbwiddis](https://github.com/dbwiddis).
* [#1181](https://github.com/oshi/oshi/pull/1181): Make HWPartition immutable. - [@dbwiddis](https://github.com/dbwiddis).
* [#1185](https://github.com/oshi/oshi/pull/1185): Make HWDiskStore an interface. - [@dbwiddis](https://github.com/dbwiddis).
* [#1186](https://github.com/oshi/oshi/pull/1186): List returns for Display, PowerSource, SoundCard, GraphicsCard. - [@dbwiddis](https://github.com/dbwiddis).
* [#1187](https://github.com/oshi/oshi/pull/1187): List returns for UsbDevice. - [@dbwiddis](https://github.com/dbwiddis).
* [#1189](https://github.com/oshi/oshi/pull/1189): List returns for CentralProcessor, GlobalMemory. - [@dbwiddis](https://github.com/dbwiddis).
* [#1190](https://github.com/oshi/oshi/pull/1190): Make OSFileStore an interface. - [@dbwiddis](https://github.com/dbwiddis).
* [#1191](https://github.com/oshi/oshi/pull/1191): Make OSProcess an interface. - [@dbwiddis](https://github.com/dbwiddis).
* [#1194](https://github.com/oshi/oshi/pull/1194): Optionally batch WMI Command Line queries. - [@dbwiddis](https://github.com/dbwiddis).

# 4.7.0 (2020-04-25), 4.7.1 (2020-05-02), 4.7.2 (2020-05-06), 4.7.3 (2020-05-14)

##### New Features
* [#1174](https://github.com/oshi/oshi/pull/1174): Add TCP and UDP statistics. - [@dbwiddis](https://github.com/dbwiddis).
* [#1183](https://github.com/oshi/oshi/pull/1183): Add more VirtualMemory information. - [@dbwiddis](https://github.com/dbwiddis).

##### Bug fixes / Improvements
* [#1219](https://github.com/oshi/oshi/pull/1219): Only get primary group on WindowsOSProcess. - [@dbwiddis](https://github.com/dbwiddis).

# 4.6.0 (2020-04-02), 4.6.1 (2020-04-08)

##### New Features
* [#894](https://github.com/oshi/oshi/pull/894): Look up microarchitecture from processor identifier. - [@tbradellis](https://github.com/tbradellis).
* [#1150](https://github.com/oshi/oshi/pull/1150): Add fields to NetworkIF to help determine physical interfaces. - [@dbwiddis](https://github.com/dbwiddis).
* [#1151](https://github.com/oshi/oshi/pull/1151): Add Graphics Card information. - [@dbwiddis](https://github.com/dbwiddis).
* [#1157](https://github.com/oshi/oshi/pull/1157): Audit and annotate ThreadSafe classes. - [@dbwiddis](https://github.com/dbwiddis).

##### Bug fixes / Improvements
* [#1155](https://github.com/oshi/oshi/pull/1155): Linux proc symlinks may show as (deleted). - [@jlangst6](https://github.com/jlangst6).

# 4.5.0 (2020-03-12), 4.5.2 (2020-03-20)

##### New Features
* [#1123](https://github.com/oshi/oshi/pull/1123): Add driver to parse Linux proc/diskstats. - [@dbwiddis](https://github.com/dbwiddis).
* [#1124](https://github.com/oshi/oshi/pull/1124): Add driver to parse Linux proc/pid/stat. - [@dbwiddis](https://github.com/dbwiddis).
* [#1125](https://github.com/oshi/oshi/pull/1125): Add driver to parse Linux proc/stat and proc/uptime. - [@dbwiddis](https://github.com/dbwiddis).
* [#1127](https://github.com/oshi/oshi/pull/1127): Add Volume Label to OSFileStore. - [@dbwiddis](https://github.com/dbwiddis).
* [#1140](https://github.com/oshi/oshi/pull/1140): Demo Swing GUI. - [@dbwiddis](https://github.com/dbwiddis).
* [#1143](https://github.com/oshi/oshi/pull/1143): Add process CPU usage between ticks calculation. - [@dbwiddis](https://github.com/dbwiddis).

##### Bug fixes / Improvements
* [#1139](https://github.com/oshi/oshi/pull/1139): Fix Windows FileStore updating. - [@dbwiddis](https://github.com/dbwiddis).

# 4.4.0 (2020-02-12), 4.4.1 (2020-02-17), 4.4.2 (2020-02-20)

##### New Features
* [#1098](https://github.com/oshi/oshi/pull/1098): Option to limit FileStore list to local file systems. - [@Space2Man](https://github.com/Space2Man).
* [#1100](https://github.com/oshi/oshi/pull/1100): Get FileStore options. - [@dbwiddis](https://github.com/dbwiddis).
* [#1101](https://github.com/oshi/oshi/pull/1101): Add network interface dropped packets and collisions. - [@dbwiddis](https://github.com/dbwiddis).
* [#1105](https://github.com/oshi/oshi/pull/1105): Added additional pseudo filesystems. - [@Space2Man](https://github.com/Space2Man).

# 4.3.0 (2020-01-02), 4.3.1 (2020-02-05)

##### New Features
* [#1057](https://github.com/oshi/oshi/pull/1057): Added Subnet Mask & Prefix Length to NetworkIF. - [@vesyrak](https://github.com/Vesyrak).
* [#1095](https://github.com/oshi/oshi/pull/1095): Vend JSON via HTTP Server (oshi-demo). - [@dbwiddis](https://github.com/dbwiddis).

##### Bug fixes / Improvements
* [#1060](https://github.com/oshi/oshi/pull/1060): Fixed Linux page size calculation. - [@dbwiddis](https://github.com/dbwiddis).
* [#1063](https://github.com/oshi/oshi/pull/1063),
  [#1065](https://github.com/oshi/oshi/pull/1065): Fixed Windows disk transfer time. - [@Space2Man](https://github.com/Space2Man).
* [#1070](https://github.com/oshi/oshi/pull/1070): Improve PDH counter robustness. - [@dbwiddis](https://github.com/dbwiddis).
* [#1073](https://github.com/oshi/oshi/pull/1073): Fix Linux Process stats in OpenVZ. - [@dbwiddis](https://github.com/dbwiddis).
* [#1075](https://github.com/oshi/oshi/pull/1075): Use systemctl for stopped Linux Services. - [@dbwiddis](https://github.com/dbwiddis).
* [#1093](https://github.com/oshi/oshi/pull/1093): Fix Windows firmware field ordering. - [@dbwiddis](https://github.com/dbwiddis).

# 4.2.0 (2019-11-09), 4.2.1 (2019-11-14)

##### New Features
* [#1038](https://github.com/oshi/oshi/pull/1038): More Battery Statistics. - [@dbwiddis](https://github.com/dbwiddis).
* [#1041](https://github.com/oshi/oshi/pull/1041): Process Affinity. - [@dbwiddis](https://github.com/dbwiddis).

##### Bug fixes / Improvements
* [#1039](https://github.com/oshi/oshi/pull/1039): JNA 5.5.0. - [@dbwiddis](https://github.com/dbwiddis).
* [#1045](https://github.com/oshi/oshi/pull/1045): Better event log exception handling. - [@dbwiddis](https://github.com/dbwiddis).

# 4.1.0 (2019-10-16), 4.1.1 (2019-10-24)

##### New Features
API CHANGE: This version implements thread-safe getters for OSHI attributes.
As part of this change, support for serialization has been removed.
In addition, some setters have been removed from the API, as they were never intended for end user use.
Additional setter removal may occur in future versions.

The default configuration file has been renamed to `oshi.properties` to prevent classpath conflicts.
* [#943](https://github.com/oshi/oshi/pull/943),
  [#944](https://github.com/oshi/oshi/pull/944),
  [#948](https://github.com/oshi/oshi/pull/948),
  [#949](https://github.com/oshi/oshi/pull/949),
  [#950](https://github.com/oshi/oshi/pull/950),
  [#953](https://github.com/oshi/oshi/pull/953),
  [#968](https://github.com/oshi/oshi/pull/968),
  [#972](https://github.com/oshi/oshi/pull/972): Add toString methods to API interface implementations -
  [@agithyogendra](https://github.com/agithyogendra),
  [@rohitkukreja1508](https://github.com/rohitkukreja1508),
  [@colinbobolin](https://github.com/colinbobolin),
  [@phillips0616](https://github.com/phillips0616),
  [@BooSandy1994](https://github.com/BooSandy1994),
  [@shivangi14](https://github.com/shivangi14),
  [@fdmcneill2019](https://github.com/fdmcneill2019),
  [@dbwiddis](https://github.com/dbwiddis).
* [#959](https://github.com/oshi/oshi/pull/959): Implement thread safety -- Hardware API overhaul. - [@dbwiddis](https://github.com/dbwiddis).
* [#960](https://github.com/oshi/oshi/pull/960): OSProcess constructor with PID. - [@Potat0x](https://github.com/Potat0x).
* [#981](https://github.com/oshi/oshi/pull/981): List Services - [@agithyogendra](https://github.com/agithyogendra).
* [#1005](https://github.com/oshi/oshi/pull/1005): PhysicalMemory class - [@rohitkukreja1508](https://github.com/rohitkukreja1508).

##### Bug fixes / Improvements
* [#962](https://github.com/oshi/oshi/pull/962): Properly handle null WMI DateTime results. - [@dbwiddis](https://github.com/dbwiddis).
* [#964](https://github.com/oshi/oshi/pull/964): Move the ProcessorIdentifier inner class to the CentralProcessor class - [@Praveen101997](https://github.com/Praveen101997).
* [#971](https://github.com/oshi/oshi/pull/971): Fix handle leak in WindowsDisplay.java - [@r10a](https://github.com/r10a).
* [#977](https://github.com/oshi/oshi/pull/977): Rename default configuration - [@cilki](https://github.com/cilki).
* [#989](https://github.com/oshi/oshi/pull/989): Improve Windows current frequency stats. - [@dbwiddis](https://github.com/dbwiddis).
* [#995](https://github.com/oshi/oshi/pull/995): CoreFoundation, IOKit, DiskArbitration API overhaul. - [@dbwiddis](https://github.com/dbwiddis).
* [#1008](https://github.com/oshi/oshi/pull/1008): Specialize getHostName() - [@2kindsofcs](https://github.com/2kindsofcs).

# 4.0.0 (2019-08-10)

##### New Features
* [#756](https://github.com/oshi/oshi/pull/756): Require Java 8. - [@dbwiddis](https://github.com/dbwiddis).
* [#773](https://github.com/oshi/oshi/pull/773): Remove oshi-json artifact. - [@dbwiddis](https://github.com/dbwiddis).
* [#774](https://github.com/oshi/oshi/pull/774): API overhaul - ComputerSystem, Baseboard, and Firmware. - [@dbwiddis](https://github.com/dbwiddis).
* [#775](https://github.com/oshi/oshi/pull/775): API overhaul - GlobalMemory, new VirtualMemory. - [@dbwiddis](https://github.com/dbwiddis).
* [#776](https://github.com/oshi/oshi/pull/776): oshi-demo artifact. - [@dbwiddis](https://github.com/dbwiddis).
* [#779](https://github.com/oshi/oshi/pull/779): API overhaul - CentralProcessor, new LogicalProcessor. - [@dbwiddis](https://github.com/dbwiddis).
* [#794](https://github.com/oshi/oshi/pull/794): Add NUMA nodes to Logical Processors. - [@dbwiddis](https://github.com/dbwiddis).
* [#838](https://github.com/oshi/oshi/pull/838),
  [#845](https://github.com/oshi/oshi/pull/845),
  [#911](https://github.com/oshi/oshi/pull/911): JNA version updates. - [@dbwiddis](https://github.com/dbwiddis).
* [#914](https://github.com/oshi/oshi/pull/914): Add System Boot Time. - [@shannondavid](https://github.com/shannondavid).
* [#916](https://github.com/oshi/oshi/pull/916): Move Uptime and Boot Time to OperatingSystem class. - [@dbwiddis](https://github.com/dbwiddis).
* [#917](https://github.com/oshi/oshi/pull/917): API overhaul - Sensors. - [@dbwiddis](https://github.com/dbwiddis).
* [#929](https://github.com/oshi/oshi/pull/929): Add isElevated check to OperatingSystem. - [@dbwiddis](https://github.com/dbwiddis).

##### Bug fixes / Improvements
* [#857](https://github.com/oshi/oshi/pull/857): Fix CPU temperature - [@rlouwerens](https://github.com/rlouwerens).
* [#901](https://github.com/oshi/oshi/pull/901): Fix incorrect physical processor count on Linux. - [@ellesummer](https://github.com/ellesummer).
* [#918](https://github.com/oshi/oshi/pull/918): Removed time interval based caching. - [@dbwiddis](https://github.com/dbwiddis).
* [#921](https://github.com/oshi/oshi/pull/921): Removed static map based caching. - [@dbwiddis](https://github.com/dbwiddis).
* [#922](https://github.com/oshi/oshi/pull/922): Show OSProcess Bitness. - [@dbwiddis](https://github.com/dbwiddis).
* [#926](https://github.com/oshi/oshi/pull/926): Fix SMC datatype reading. - [@dbwiddis](https://github.com/dbwiddis).
* [#928](https://github.com/oshi/oshi/pull/928): Raspberry Pi compatibility fixes. - [@dbwiddis](https://github.com/dbwiddis).
* [#931](https://github.com/oshi/oshi/pull/931): Standardize attribute updating. - [@dbwiddis](https://github.com/dbwiddis).

3.14.0 (2021-11-14)
================
(`oshi-core` artifact only)
* [#1764](https://github.com/oshi/oshi/pull/1764): Restore Java 6 compatibility. - [@dbwiddis](https://github.com/dbwiddis).

3.13.0 (2019-01-18), 3.13.1 (2019-04-21), 3.13.2 (2019-04-28), 3.13.3 (2019-06-05), 3.13.4 (2019-09-06), 3.13.5 (2020-01-02), 3.13.6 (2020-07-14)
================
* [#763](https://github.com/oshi/oshi/pull/763): Refactor PDH/WMI Fallback. - [@dbwiddis](https://github.com/dbwiddis).
* [#766](https://github.com/oshi/oshi/pull/766): Use query key to update counters in groups. - [@dbwiddis](https://github.com/dbwiddis).
* [#767](https://github.com/oshi/oshi/pull/767): Allow subclassing WmiQueryHandler with reflection. - [@dbwiddis](https://github.com/dbwiddis).
* [#769](https://github.com/oshi/oshi/pull/769): Close PDH handles after each query. - [@dbwiddis](https://github.com/dbwiddis).
* [#839](https://github.com/oshi/oshi/pull/839): JNA 5.3.0. - [@dbwiddis](https://github.com/dbwiddis).
* [#845](https://github.com/oshi/oshi/pull/845): JNA 5.3.1. - [@dbwiddis](https://github.com/dbwiddis).
* [#1299](https://github.com/oshi/oshi/pull/1299): JNA 5.6.0 / macOS 11 Compatibility - [@dbwiddis](https://github.com/dbwiddis)

3.12.1 (2018-12-31), 3.12.2 (2019-01-10)
================
* [#728](https://github.com/oshi/oshi/pull/728): Separate WMI Query Handling from Util. - [@retomerz](https://github.com/retomerz).
* [#730](https://github.com/oshi/oshi/pull/730): Fix Windows process token handle leak. - [@dbwiddis](https://github.com/dbwiddis).
* [#731](https://github.com/oshi/oshi/pull/731): Switch to MIT License, JNA 5.2.0. - [@dbwiddis](https://github.com/dbwiddis).
* [#735](https://github.com/oshi/oshi/pull/735): Windows XP Compatibility fixes. - [@dbwiddis](https://github.com/dbwiddis).
* [#737](https://github.com/oshi/oshi/pull/737): Properly handle redundant COM initialization. - [@dbwiddis](https://github.com/dbwiddis).

3.12.0 (2018-12-16)
================
* [#694](https://github.com/oshi/oshi/pull/694): ComputerIdentifier Util Method - [@Aashishthakur10](https://github.com/Aashishthakur10).
* [#699](https://github.com/oshi/oshi/pull/699): Fix PerfData error handling - [@dbwiddis](https://github.com/dbwiddis).
* [#703](https://github.com/oshi/oshi/pull/703): Remove deprecated CentralProcessor serialNumber method - [@dbwiddis](https://github.com/dbwiddis).
* [#704](https://github.com/oshi/oshi/pull/704): Check for Virtual Machine - [@haidong](https://github.com/haidong).
* [#724](https://github.com/oshi/oshi/pull/724): Refactor unsigned long bitmasking - [@LiborB] (https://github.com/LiborB).

3.11.0 (2018-11-21)
================
* [#685](https://github.com/oshi/oshi/pull/685): Get Linux HZ from system config - [@dbwiddis](https://github.com/dbwiddis).
* [#686](https://github.com/oshi/oshi/pull/686): JNA 5.1.0 - [@dbwiddis](https://github.com/dbwiddis).
* [#688](https://github.com/oshi/oshi/pull/688): Fix Linux proc stat and pagesize parsing - [@dbwiddis](https://github.com/dbwiddis).
* [#689](https://github.com/oshi/oshi/pull/689): Optionally skip slow OSProcess fields - [@dbwiddis](https://github.com/dbwiddis).
* [#690](https://github.com/oshi/oshi/pull/690): Prioritize system-release for Fedora and CentOS version - [@dbwiddis](https://github.com/dbwiddis).
* [#691](https://github.com/oshi/oshi/pull/691): Cache OSProcesses on Linux - [@dbwiddis](https://github.com/dbwiddis).

3.10.0 (2018-11-03)
================
* [#656](https://github.com/oshi/oshi/pull/656): JNA 5.0.0. - [@dbwiddis](https://github.com/dbwiddis).
* [#659](https://github.com/oshi/oshi/pull/659): Add free/total inode counts. - [@Space2Man](https://github.com/Space2Man).
* [#666](https://github.com/oshi/oshi/pull/666): Recreate counter handles when invalid - [@dbwiddis](https://github.com/dbwiddis).
* [#675](https://github.com/oshi/oshi/pull/675): Solaris 10 network stats compatibility fix - [@dbwiddis](https://github.com/dbwiddis).

3.9.1 (2018-10-14)
================
* [#647](https://github.com/oshi/oshi/pull/647): Fix Windows idle counter calculation. - [@dbwiddis](https://github.com/dbwiddis).
* [#653](https://github.com/oshi/oshi/pull/653): Fix transferTime in WindowsDisks by using 1-%Idle - [@Space2Man](https://github.com/Space2Man).

3.9.0 (2018-10-07)
================
* [#630](https://github.com/oshi/oshi/pull/630),
  [#640](https://github.com/oshi/oshi/pull/640),
  [#645](https://github.com/oshi/oshi/pull/645),
  [#652](https://github.com/oshi/oshi/pull/652),
  [#655](https://github.com/oshi/oshi/pull/655): Add Sound Card list. - [@bilalAM](https://github.com/bilalAM).
* [#636](https://github.com/oshi/oshi/pull/636): Catch exception when english counters missing. - [@dbwiddis](https://github.com/dbwiddis).
* [#639](https://github.com/oshi/oshi/pull/639): Implement QueueLength metric in HWDiskStore. - [@Space2Man](https://github.com/Space2Man).

3.8.1 (2018-09-01), 3.8.2 (2018-09-07), 3.8.3 (2018-09-14), 3.8.4 (2018-09-04)
================
* [#592](https://github.com/oshi/oshi/pull/592): Test for non-numeric doubles in JSON parsing. - [@dbwiddis](https://github.com/dbwiddis).
* [#597](https://github.com/oshi/oshi/pull/597): Fix Windows serialnumber fallback bug. - [@dbwiddis](https://github.com/dbwiddis).
* [#603](https://github.com/oshi/oshi/pull/603): Fix Process Uptime bug. - [@anitakosman](https://github.com/anitakosman).
* [#604](https://github.com/oshi/oshi/pull/604): Fix Windows interrupt count bug. - [@dbwiddis](https://github.com/dbwiddis).
* [#605](https://github.com/oshi/oshi/pull/605): Update OSGi imports. - [@dbwiddis](https://github.com/dbwiddis).
* [#608](https://github.com/oshi/oshi/pull/608): Fix Windows context swith count bug. - [@dbwiddis](https://github.com/dbwiddis).
* [#611](https://github.com/oshi/oshi/pull/611): Fix proc stat parsing on older Linux distros. - [@dbwiddis](https://github.com/dbwiddis).
* [#612](https://github.com/oshi/oshi/pull/612): OSProcess toString. - [@dbwiddis](https://github.com/dbwiddis).
* [#614](https://github.com/oshi/oshi/pull/614): Remove unneeded debug query and fix a WMI cast error - [@dbwiddis](https://github.com/dbwiddis).
* [#626](https://github.com/oshi/oshi/pull/626): Fix calculation of Hz on Linux - [@dbwiddis](https://github.com/dbwiddis).

3.8.0 (2018-08-20)
================
* [#580](https://github.com/oshi/oshi/pull/580): Windows process uptime wasn't updating. - [@dbwiddis](https://github.com/dbwiddis).
* [#585](https://github.com/oshi/oshi/pull/585): Fix WMI type mapping and BSTR allocation. - [@dbwiddis](https://github.com/dbwiddis).
* [#586](https://github.com/oshi/oshi/pull/586): Add PerfDataUtil.removeAllCounters. - [@dbwiddis](https://github.com/dbwiddis).
* [#587](https://github.com/oshi/oshi/pull/587): Localize PDH instance enumeration. - [@dbwiddis](https://github.com/dbwiddis).
* [#588](https://github.com/oshi/oshi/pull/588): WMI backup for all PDH Counters. - [@dbwiddis](https://github.com/dbwiddis).

3.7.1 (2018-07-28), 3.7.2 (2018-08-01)
================
* [#571](https://github.com/oshi/oshi/pull/571): CIM date broken for timezones east of GMT. - [@dbwiddis](https://github.com/dbwiddis).
* [#573](https://github.com/oshi/oshi/pull/573): Don't get PDH swap stats if no swap. - [@dbwiddis](https://github.com/dbwiddis).
* [#574](https://github.com/oshi/oshi/pull/574): Suppress repeat updates of failed PDH counters. - [@dbwiddis](https://github.com/dbwiddis).
* [#575](https://github.com/oshi/oshi/pull/575): Replace WMI value types with Variant types. - [@dbwiddis](https://github.com/dbwiddis).
* [#577](https://github.com/oshi/oshi/pull/577): Get Windows temperature from PDH counters. - [@dbwiddis](https://github.com/dbwiddis).

3.7.0 (2018-07-28)
================
* [#551](https://github.com/oshi/oshi/pull/551): Check for zero-length PDH counter lists to avoid exceptions - [@dbwiddis](https://github.com/dbwiddis).
* [#556](https://github.com/oshi/oshi/pull/556): WMI timeouts, standardization, and simplification. - [@dbwiddis](https://github.com/dbwiddis).
* [#557](https://github.com/oshi/oshi/pull/557): Localize PDH Counter paths. - [@dbwiddis](https://github.com/dbwiddis).
* [#561](https://github.com/oshi/oshi/pull/561): Optimize Process CPU sort. - [@dbwiddis](https://github.com/dbwiddis).
* [#564](https://github.com/oshi/oshi/pull/564): Cache WMI connections. - [@dbwiddis](https://github.com/dbwiddis).
* [#567](https://github.com/oshi/oshi/pull/567): Cache USB devices. - [@dbwiddis](https://github.com/dbwiddis).
* [#569](https://github.com/oshi/oshi/pull/569): Remove threetenbp dependency. - [@dbwiddis](https://github.com/dbwiddis).

3.6.1 (2018-06-28), 3.6.2 (2018-07-10)
================
* [#527](https://github.com/oshi/oshi/pull/527): Correct process information caching and command line retrieval under Windows - [@dustin-johnson](https://github.com/dustin-johnson).
* [#533](https://github.com/oshi/oshi/pull/533): Filter to CPU zone if multiple Windows Thermal sensors. - [@dbwiddis](https://github.com/dbwiddis).
* [#542](https://github.com/oshi/oshi/pull/542): Disabled Windows performance collection leads to empty Process cache - [@MarcMil](https://github.com/MarcMil).
* [#547](https://github.com/oshi/oshi/pull/547): Remove DataTypeConverter dependency so OSHI builds on Java 9+ - [@dbwiddis](https://github.com/dbwiddis).

3.6.0 (2018-06-20)
================
* [#489](https://github.com/oshi/oshi/pull/489): Switch from WMI to native methods for most Windows Process data. - [@dbwiddis](https://github.com/dbwiddis).
* [#501](https://github.com/oshi/oshi/pull/501): Added HWDiskStore.updateDiskStats. - [@cjbrowne](https://github.com/cjbrowne).
* [#503](https://github.com/oshi/oshi/pull/503): Expose memory page size to API. - [@dbwiddis](https://github.com/dbwiddis).
* [#507](https://github.com/oshi/oshi/pull/507): Replace WMI with (faster) PDH queries for WindowsCentralProcessor. - [@dbwiddis](https://github.com/dbwiddis).
* [#508](https://github.com/oshi/oshi/pull/508): Replace WMI with (faster) registry data for Windows Processes. - [@dbwiddis](https://github.com/dbwiddis).
* [#509](https://github.com/oshi/oshi/pull/509): Add pages swapped in/out to paging/swap file. - [@dbwiddis](https://github.com/dbwiddis).
* [#518](https://github.com/oshi/oshi/pull/518): Add OS bitness. - [@dbwiddis](https://github.com/dbwiddis).

3.5.0 (2018-04-15)
================
* [#446](https://github.com/oshi/oshi/pull/446): Add getChildProcesses to OperatingSystem. - [@jsimomaa](https://github.com/jsimomaa)
* [#447](https://github.com/oshi/oshi/pull/447),
  [#471](https://github.com/oshi/oshi/pull/471): Added context switches and interrupts -
  [@jpbempel](https://github.com/jpbempel),
  [@dbwiddis](https://github.com/dbwiddis).
* [#476](https://github.com/oshi/oshi/pull/476): Count CPU Packages - [@dbwiddis](https://github.com/dbwiddis).
* [#478](https://github.com/oshi/oshi/pull/478): Windows RSS now reports Private Working Set, matching Task Manager - [@dbwiddis](https://github.com/dbwiddis).
* Updated to JNA 4.5.1

3.4.5 (2018-04-11)
================
* [#433](https://github.com/oshi/oshi/pull/433): Performance improvements for getProcesses() on Linux - [@bildechinger](https://github.com/bildechinger).
* [#455](https://github.com/oshi/oshi/pull/455): Open files/handles support - [@spyhunter99](https://github.com/spyhunter99).
* [#459](https://github.com/oshi/oshi/pull/459): New methods for querying for a list of specific pids - [@spyhunter99](https://github.com/spyhunter99).
* [#464](https://github.com/oshi/oshi/pull/464): OSGi fixes - [@lprimak](https://github.com/lprimak).
* [#465](https://github.com/oshi/oshi/pull/465): Include a shaded jar with all dependencies - [@lprimak](https://github.com/lprimak).

3.4.4 (2017-10-15)
================
* [#392](https://github.com/oshi/oshi/pull/392): Fix NPE for processes terminating before iteration - [@dbwiddis](https://github.com/dbwiddis).
* [#396](https://github.com/oshi/oshi/pull/396): Fix issue on macOS whereby the buffer size for the call to proc_listpids() was improperly calculated - [@brettwooldridge](https://github.com/brettwooldridge)
* Updated to JNA 4.5.0

3.4.3 (2017-06-02)
================
* [#336](https://github.com/oshi/oshi/pull/336): Add Process Current Working Directory - [@dbwiddis](https://github.com/dbwiddis).
* [#357](https://github.com/oshi/oshi/pull/357): Prioritize OpenHardwareMonitor for Windows Sensors - [@dbwiddis](https://github.com/dbwiddis).
* [#362](https://github.com/oshi/oshi/pull/362): Add logical volume attribute to OSFileStore (Linux support only), providing a place for an alternate volume name. [@darinhoward](https://github.com/darinhoward)
* [#363](https://github.com/oshi/oshi/pull/363): Adding Steal Tick Type for Linux - [@darinhoward](https://github.com/darinhoward).
* [#375](https://github.com/oshi/oshi/pull/375): Added OSGi bundle support - [@swimmesberger](https://github.com/swimmesberger)
* Updated to JNA 4.4.0.

3.4.2 (2017-03-02)
================
* [#332](https://github.com/oshi/oshi/pull/332): Remove streamsupport dependency - [@dbwiddis](https://github.com/dbwiddis).

3.4.1 (2017-03-01)
================
* [#327](https://github.com/oshi/oshi/pull/327): Restore Java 7 compatibility. - [@dbwiddis](https://github.com/dbwiddis).
* [#328](https://github.com/oshi/oshi/pull/328): Updated to JNA 4.3.0. - [@dbwiddis](https://github.com/dbwiddis).

3.4.0 (2017-02-26)
================
* Switch groupId to com.github.oshi
* [#294](https://github.com/oshi/oshi/pull/294), [#305](https://github.com/oshi/oshi/pull/305): Add NetworkParams for network parameter of OS - [@chikei](https://github.com/chikei), [@dbwiddis](https://github.com/dbwiddis).
* [#295](https://github.com/oshi/oshi/pull/295): Make OSProcess (AbstractProcess.java) more easily extendible - [@michaeldesigaud](https://github.com/michaeldesigaud).
* [#307](https://github.com/oshi/oshi/pull/307): Deprecate CentralProcessor's getSystemSerialNumber method that duplicated ComputerSystem's getSerialNumber method. - [@dbwiddis](https://github.com/dbwiddis).
* [#308](https://github.com/oshi/oshi/pull/308): Add getProcessorID to CentralProcessor. - [@dbwiddis](https://github.com/dbwiddis).
* [#309](https://github.com/oshi/oshi/pull/309): Reduce C library duplication. - [@dbwiddis](https://github.com/dbwiddis).
* [#317](https://github.com/oshi/oshi/pull/317): Add user/uid, group/gid, and command line to OSProcess. - [@dbwiddis](https://github.com/dbwiddis).

3.3 (2016-12-31)
================
* [#262](https://github.com/oshi/oshi/pull/262): Add bytesRead and bytesWritten to OSProcess - [@plamenko](https://github.com/plamenko).
* [#264](https://github.com/oshi/oshi/pull/264), [#289](https://github.com/oshi/oshi/pull/289): BIOS, manufacturer, and baseboard information - [@lundefugl](https://github.com/lundefugl), [@dbwiddis](https://github.com/dbwiddis).
* [#281](https://github.com/oshi/oshi/pull/281): Improve Linux battery AC device exclusion - [@dbwiddis](https://github.com/dbwiddis).
* [#282](https://github.com/oshi/oshi/pull/282): Get Windows version from WMI - [@dbwiddis](https://github.com/dbwiddis).
* [#283](https://github.com/oshi/oshi/pull/283): Fix Linux block device stats on some distributions - [@lu-ko](https://github.com/lu-ko).
* [#284](https://github.com/oshi/oshi/pull/284): Remove incorrect IOWait counter from WindowsCentralProcessor - [@dbwiddis](https://github.com/dbwiddis).
* [#285](https://github.com/oshi/oshi/pull/285): Rebrand Mac OS 10.12+ as macOS - [@dbwiddis](https://github.com/dbwiddis).
* [#286](https://github.com/oshi/oshi/pull/286): Reduce required calculations for LinuxProcess initialization - [@dbwiddis](https://github.com/dbwiddis).
* [#290](https://github.com/oshi/oshi/pull/290): Add input/output errors to Network IF - [@dbwiddis](https://github.com/dbwiddis).

3.2 (2016-09-01)
================
* [#243](https://github.com/oshi/oshi/pull/243): Make Windows network statistics 64-bit - [@dbwiddis](https://github.com/dbwiddis).
* [#244](https://github.com/oshi/oshi/pull/244): Add timestamps to Disk and Network IO Stats - [@dbwiddis](https://github.com/dbwiddis).
* [#253](https://github.com/oshi/oshi/pull/253): Properly handle CoreStorage Volumes on OSX - [@dbwiddis](https://github.com/dbwiddis).
* [#256](https://github.com/oshi/oshi/pull/256): Use DeviceID to link Windows Disks and Partitions - [@dbwiddis](https://github.com/dbwiddis).

3.1.1 (2016-08-05)
================
* [#239](https://github.com/oshi/oshi/pull/239): Fix exceptions on windows disks/partitions - [@dbwiddis](https://github.com/dbwiddis).
* [#240](https://github.com/oshi/oshi/pull/240): Check sysfs for Linux system serial number - [@dbwiddis](https://github.com/dbwiddis).

3.1 (2016-08-01)
================
* [#225](https://github.com/oshi/oshi/pull/225): Bugfixes from Coverity, FindBugs, and PMD - [@dbwiddis](https://github.com/dbwiddis).
* [#229](https://github.com/oshi/oshi/pull/229): Solaris port - [@dbwiddis](https://github.com/dbwiddis).
* [#232](https://github.com/oshi/oshi/pull/232): FreeBSD port - [@dbwiddis](https://github.com/dbwiddis).
* [#234](https://github.com/oshi/oshi/pull/234): Add read/write count and active disk time to HWDiskStores - [@dbwiddis](https://github.com/dbwiddis).
* [#235](https://github.com/oshi/oshi/pull/235): Add partition information to HWDiskStores - [@dbwiddis](https://github.com/dbwiddis).

3.0 (2016-07-01)
================
* [#205](https://github.com/oshi/oshi/pull/205): Separated oshi-core and oshi-json modules - [@dbwiddis](https://github.com/dbwiddis).
* [#209](https://github.com/oshi/oshi/pull/209): Move FileSystem and Processes to OperatingSystem - [@dbwiddis](https://github.com/dbwiddis).
* [#210](https://github.com/oshi/oshi/pull/210): Streamlined macOS FileSystem - [@dbwiddis](https://github.com/dbwiddis).
* [#211](https://github.com/oshi/oshi/pull/211): Combine IOwait and IRQ ticks into processor tick array - [@dbwiddis](https://github.com/dbwiddis).
* [#213](https://github.com/oshi/oshi/pull/213): Sort and Limit returned Processes - [@dbwiddis](https://github.com/dbwiddis).
* [#214](https://github.com/oshi/oshi/pull/214): Offer flat or tree USB listing - [@dbwiddis](https://github.com/dbwiddis).
* [#216](https://github.com/oshi/oshi/pull/216): Filter JSON output with properties - [@dbwiddis](https://github.com/dbwiddis).
* [#219](https://github.com/oshi/oshi/pull/219): NetworkIFs can now update stats - [@dbwiddis](https://github.com/dbwiddis).
* [#223](https://github.com/oshi/oshi/pull/223): JUnit Test overhaul, adds, refactoring - [@dbwiddis](https://github.com/dbwiddis).

2.6.2 (2016-06-21)
================
* [#199](https://github.com/oshi/oshi/pull/199): Use WMI queries for raw data instead of maintaining PDH threads - [@dbwiddis](https://github.com/dbwiddis).
* Multiple efficiency improvements

2.6-java7 / 2.6.1 (2016-06-17)
================
* [#190](https://github.com/oshi/oshi/pull/190): Add VendorID and ProductID to UsbDevice - [@dbwiddis](https://github.com/dbwiddis).
* [#193](https://github.com/oshi/oshi/pull/193): Add read/write to Windows and macOS HWDiskStores - [@dbwiddis](https://github.com/dbwiddis).
* [#194](https://github.com/oshi/oshi/pull/194): Add volume name to OSFileStores - [@henryx](https://github.com/henryx).
* [#195](https://github.com/oshi/oshi/pull/195): Fixed reading multiple (in particular external) displays on Mac - [@dpagano](https://github.com/dpagano).
* [#197](https://github.com/oshi/oshi/pull/197): Add UUID to OSFileStores - [@dbwiddis](https://github.com/dbwiddis).
* [#198](https://github.com/oshi/oshi/pull/198): macOS 10.12 (Sierra) - [@dbwiddis](https://github.com/dbwiddis).
* Created a Java 7 backport using threeten.org dependency released as 2.6-m-java7

2.5.1-java7 / 2.5.2 (2016-06-09)
================
* [#186](https://github.com/oshi/oshi/pull/186), [#187](https://github.com/oshi/oshi/pull/187),  [#188](https://github.com/oshi/oshi/pull/188): Improve USB device trees - [@dbwiddis](https://github.com/dbwiddis).
* Created a Java 7 backport using threeten.org dependency released as 2.5.1-java7

2.5 (2016-04-06)
================
* Upgraded to Java 8 base support
* [#163](https://github.com/oshi/oshi/pull/163): Update getFileStores() method to include mount point [@henryx](https://github.com/henryx).
* [#165](https://github.com/oshi/oshi/pull/165): Added system-wide file descriptor counts - [@cholland1989](https://github.com/cholland1989).
* [#168](https://github.com/oshi/oshi/pull/168): Switched WMI queries to use COM - [@dbwiddis](https://github.com/dbwiddis).
* [#171](https://github.com/oshi/oshi/pull/171): Added detailed process statistics - [@dbwiddis](https://github.com/dbwiddis).
* [#176](https://github.com/oshi/oshi/pull/176): Eliminate Swing threads in WindowsFileSystem - [@henryx](https://github.com/henryx).
* [#180](https://github.com/oshi/oshi/pull/180): Made all system information classes serializable - [@dbwiddis](https://github.com/dbwiddis).
* [#181](https://github.com/oshi/oshi/pull/181): Added USB Device listing - [@dbwiddis](https://github.com/dbwiddis).
* [#184](https://github.com/oshi/oshi/pull/184): Improve Linux OS version parsing - [@dbwiddis](https://github.com/dbwiddis).

2.4 (2016-05-02)
================
* [#140](https://github.com/oshi/oshi/pull/140): Added process and thread counts - [@dbwiddis](https://github.com/dbwiddis).
* [#142](https://github.com/oshi/oshi/pull/142): Added methods for getting swap (total and used) in the system - [@henryx](https://github.com/henryx).
* [#145](https://github.com/oshi/oshi/pull/145): Refactored common code to abstract classes - [@dbwiddis](https://github.com/dbwiddis).
* [#147](https://github.com/oshi/oshi/pull/147),
  [#149](https://github.com/oshi/oshi/pull/149): Added disk information and statistics -
  [@henryx](https://github.com/henryx),
  [@dbwiddis](https://github.com/dbwiddis).
* [#150](https://github.com/oshi/oshi/pull/150): Added filesystem types - [@dbwiddis](https://github.com/dbwiddis).
* [#155](https://github.com/oshi/oshi/pull/155), [#157](https://github.com/oshi/oshi/pull/157): Added network interface statistics - [@henryx](https://github.com/henryx), [@dbwiddis](https://github.com/dbwiddis).

2.3 (2016-04-14)
================
* [#124](https://github.com/oshi/oshi/pull/124): Read Windows Sensor info from Open Hardware Monitor as fallback - [@dbwiddis](https://github.com/dbwiddis).
* [#129](https://github.com/oshi/oshi/pull/129): Improve Linux version and code name parsing - [@dbwiddis](https://github.com/dbwiddis).
* [#132](https://github.com/oshi/oshi/pull/132), [#133](https://github.com/oshi/oshi/pull/133): Fix NPEs on Raspberry Pi - [@pcollaog](https://github.com/pcollaog).
* [#136](https://github.com/oshi/oshi/pull/136): Updated CPU load average to use system call - [@henryx](https://github.com/henryx).
* [#137](https://github.com/oshi/oshi/pull/137): Added iowait and irq ticks - [@dbwiddis](https://github.com/dbwiddis).

2.2 (2016-03-01)
================
* [#121](https://github.com/oshi/oshi/pull/121): Added CPU temperature, fan speeds, and voltage - [@dbwiddis](https://github.com/dbwiddis).
* [#123](https://github.com/oshi/oshi/pull/123): Handle JSON nulls - [@dbwiddis](https://github.com/dbwiddis).

2.1.2 (2016-02-24)
================
* [#118](https://github.com/oshi/oshi/pull/118): Port JSON to javax.json - [@dbwiddis](https://github.com/dbwiddis).
* [#120](https://github.com/oshi/oshi/pull/120): Support all windows processor methods - [@dbwiddis](https://github.com/dbwiddis).

2.1.1 (2016-02-19)
================
* [#114](https://github.com/oshi/oshi/pull/114): Memory information wasn't updating for Windows - [@dbwiddis](https://github.com/dbwiddis).
* [#116](https://github.com/oshi/oshi/pull/116): Added JSON output - [@dbwiddis](https://github.com/dbwiddis).

2.1 (2016-01-01)
================
* [#108](https://github.com/oshi/oshi/pull/108): Added Display info from EDID - [@dbwiddis](https://github.com/dbwiddis).
* [#111](https://github.com/oshi/oshi/pull/111): Catch exceptions when Linux c library missing - [@dbwiddis](https://github.com/dbwiddis).

2.0 (2015-11-28)
================
* [#101](https://github.com/oshi/oshi/pull/101): Refactored package structure for consistency - [@dbwiddis](https://github.com/dbwiddis).
* [#103](https://github.com/oshi/oshi/pull/103): Switched CentralProcessor to a single object for all processors - [@dbwiddis](https://github.com/dbwiddis).
* See [UPGRADING.md](UPGRADING.md) for more details.

1.5.2 2015-11-23)
================
* [#98](https://github.com/oshi/oshi/pull/98): Upgraded JNA to 4.2.1 - [@dbwiddis](https://github.com/dbwiddis).
* [#100](https://github.com/oshi/oshi/pull/100): Add physical and logical CPU counts - [@dbwiddis](https://github.com/dbwiddis).

1.5.1 (2015-10-15)
================
* [#94](https://github.com/oshi/oshi/pull/94): Upgraded JNA to 4.2.0 - [@dbwiddis](https://github.com/dbwiddis).
* [#96](https://github.com/oshi/oshi/pull/96): Read buffer immediately after Runtime.exec to prevent deadlock - [@dbwiddis](https://github.com/dbwiddis).
* [#97](https://github.com/oshi/oshi/pull/97): Add system serial number - [@dbwiddis](https://github.com/dbwiddis).

1.5 (2015-09-21)
================
* [#87](https://github.com/oshi/oshi/pull/87): Added SLF4J logging, changed exception throwing to log errors to be robust to lack of permissions - [@dbwiddis](https://github.com/dbwiddis).

1.4 (2015-09-03)
================
* [#71](https://github.com/oshi/oshi/pull/71),
  [#72](https://github.com/oshi/oshi/pull/72): Added support for Windows 10 & Windows Server 2016 - [@laurent-r](https://github.com/laurent-r).
* [#75](https://github.com/oshi/oshi/pull/75): Added uptime information - [@dbwiddis](https://github.com/dbwiddis).
* [#76](https://github.com/oshi/oshi/pull/76): Better linux CPU processor counting - [@dbwiddis](https://github.com/dbwiddis).
* [#78](https://github.com/oshi/oshi/pull/78): Execute FileSystemView on Swing's Event Dispatch Thread - [@dbwiddis](https://github.com/dbwiddis).

1.3 (2015-06-27)
================
* Upgraded to Java 7 base support
* Upgraded JNA to 4.1.0
* Brought over lessons learned from [waffle](https://github.com/Waffle/waffle) for building project from source.
* [#50](https://github.com/oshi/oshi/pull/50): Added file store information - [@dbwiddis](https://github.com/dbwiddis).
* [#51](https://github.com/oshi/oshi/pull/51): Added CPU Ticks and switched to OperatingSystemMXBean for CPU load / load average - [@dbwiddis](https://github.com/dbwiddis).
* [#62](https://github.com/oshi/oshi/pull/62): Added Per-Processor CPU Load and Ticks - [@dbwiddis](https://github.com/dbwiddis).

1.2 (2015-06-13)
================

* Added TODO list and enhanced README documentation - [@ptitvert](https://github.com/ptitvert)
* Added Travis-CI - [@dblock](https://github.com/dblock).
* [#3](https://github.com/oshi/oshi/pull/3): Mavenized project - [@le-yams](https://github.com/le-yams).
* [#5](https://github.com/oshi/oshi/pull/5): Added Linux support - [@ptitvert](https://github.com/ptitvert).
* [#7](https://github.com/oshi/oshi/pull/7): Added macOS Support - [@ptitvert](https://github.com/ptitvert).
* [#13](https://github.com/oshi/oshi/pull/13): Support for Windows 8.1 and Windows Server 2008 R2 - [@NagyGa1](https://github.com/NagyGa1).
* [#15](https://github.com/oshi/oshi/pull/15), [#18](https://github.com/oshi/oshi/pull/18): Added support for CPU load - [@kamenitxan](https://github.com/kamenitxan), [@Sorceror](https://github.com/Sorceror).
* [#25](https://github.com/oshi/oshi/pull/25), [#29](https://github.com/oshi/oshi/pull/29): Included inactive/reclaimable memory amount in GlobalMemory#getAvailable on Mac/Linux - [@dbwiddis](https://github.com/dbwiddis).
* [#27](https://github.com/oshi/oshi/pull/27): Replaced all macOS command line parsing with JNA or System properties - [@dbwiddis](https://github.com/dbwiddis).
* [#30](https://github.com/oshi/oshi/pull/30): Added processor vendor frequency information - [@alessiofachechi](https://github.com/alessiofachechi).
* [#32](https://github.com/oshi/oshi/pull/32): Added battery state information - [@dbwiddis](https://github.com/dbwiddis).

1.1 (2013-10-13)
================
* Added support for Windows 8 to `oshi.software.os.OperatingSystemVersion`, `oshi.software.os.windows.nt.OSVersionInfoEx` - [@laurent-r](https://github.com/laurent-r).

1.0 (2010-06-23)
===============
* Initial public release - [@dblock](https://github.com/dblock).
