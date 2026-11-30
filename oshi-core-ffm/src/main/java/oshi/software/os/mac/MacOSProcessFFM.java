/*
 * Copyright 2020-2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.software.os.mac;

import static java.lang.foreign.MemoryLayout.PathElement.groupElement;
import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_BYTE;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_LONG;
import static oshi.ffm.ForeignFunctions.CAPTURED_STATE_LAYOUT;
import static oshi.ffm.ForeignFunctions.callInArenaBooleanOrDefault;
import static oshi.ffm.ForeignFunctions.callInArenaLongOrDefault;
import static oshi.ffm.ForeignFunctions.callInArenaOrDefault;
import static oshi.ffm.ForeignFunctions.readFixedWidthString;
import static oshi.ffm.platform.mac.MacSystem.GROUP;
import static oshi.ffm.platform.mac.MacSystem.MAXCOMLEN;
import static oshi.ffm.platform.mac.MacSystem.MAXPATHLEN;
import static oshi.ffm.platform.mac.MacSystem.PASSWD;
import static oshi.ffm.platform.mac.MacSystem.PBI_COMM;
import static oshi.ffm.platform.mac.MacSystem.PBI_FLAGS;
import static oshi.ffm.platform.mac.MacSystem.PBI_GID;
import static oshi.ffm.platform.mac.MacSystem.PBI_NFILES;
import static oshi.ffm.platform.mac.MacSystem.PBI_PPID;
import static oshi.ffm.platform.mac.MacSystem.PBI_START_TVSEC;
import static oshi.ffm.platform.mac.MacSystem.PBI_START_TVUSEC;
import static oshi.ffm.platform.mac.MacSystem.PBI_STATUS;
import static oshi.ffm.platform.mac.MacSystem.PBI_UID;
import static oshi.ffm.platform.mac.MacSystem.PBSD;
import static oshi.ffm.platform.mac.MacSystem.PROC_BSD_INFO;
import static oshi.ffm.platform.mac.MacSystem.PROC_PIDPATHINFO_MAXSIZE;
import static oshi.ffm.platform.mac.MacSystem.PROC_PIDTASKALLINFO;
import static oshi.ffm.platform.mac.MacSystem.PROC_PIDVNODEPATHINFO;
import static oshi.ffm.platform.mac.MacSystem.PROC_TASK_ALL_INFO;
import static oshi.ffm.platform.mac.MacSystem.PROC_TASK_INFO;
import static oshi.ffm.platform.mac.MacSystem.PTINFO;
import static oshi.ffm.platform.mac.MacSystem.PTI_CSW;
import static oshi.ffm.platform.mac.MacSystem.PTI_FAULTS;
import static oshi.ffm.platform.mac.MacSystem.PTI_PAGEINS;
import static oshi.ffm.platform.mac.MacSystem.PTI_PRIORITY;
import static oshi.ffm.platform.mac.MacSystem.PTI_RESIDENT_SIZE;
import static oshi.ffm.platform.mac.MacSystem.PTI_THREADNUM;
import static oshi.ffm.platform.mac.MacSystem.PTI_TOTAL_SYSTEM;
import static oshi.ffm.platform.mac.MacSystem.PTI_TOTAL_USER;
import static oshi.ffm.platform.mac.MacSystem.PTI_VIRTUAL_SIZE;
import static oshi.ffm.platform.mac.MacSystem.PVI_CDIR;
import static oshi.ffm.platform.mac.MacSystem.RI_DISKIO_BYTESREAD;
import static oshi.ffm.platform.mac.MacSystem.RI_DISKIO_BYTESWRITTEN;
import static oshi.ffm.platform.mac.MacSystem.RI_PHYS_FOOTPRINT;
import static oshi.ffm.platform.mac.MacSystem.RLIMIT;
import static oshi.ffm.platform.mac.MacSystem.RLIM_CUR;
import static oshi.ffm.platform.mac.MacSystem.RLIM_MAX;
import static oshi.ffm.platform.mac.MacSystem.RUSAGEINFOV2;
import static oshi.ffm.platform.mac.MacSystem.RUSAGE_INFO_V2;
import static oshi.ffm.platform.mac.MacSystem.VIP_PATH;
import static oshi.ffm.platform.mac.MacSystem.VNODE_INFO_PATH;
import static oshi.ffm.platform.mac.MacSystem.VNODE_PATH_INFO;
import static oshi.ffm.platform.mac.MacSystemFunctions.getgrgid;
import static oshi.ffm.platform.mac.MacSystemFunctions.getpwuid;
import static oshi.ffm.platform.mac.MacSystemFunctions.getrlimit;
import static oshi.ffm.platform.mac.MacSystemFunctions.proc_pid_rusage;
import static oshi.ffm.platform.mac.MacSystemFunctions.proc_pidinfo;
import static oshi.ffm.platform.mac.MacSystemFunctions.proc_pidpath;
import static oshi.ffm.util.platform.mac.SysctlUtilFFM.sysctl;
import static oshi.software.os.OSProcess.State.INVALID;
import static oshi.util.LogLevel.DEBUG;
import static oshi.util.LogLevel.TRACE;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import oshi.annotation.concurrent.ThreadSafe;
import oshi.driver.common.mac.ThreadInfo;
import oshi.ffm.ForeignFunctions;
import oshi.ffm.platform.mac.IOKit.IOIterator;
import oshi.ffm.platform.mac.IOKit.IORegistryEntry;
import oshi.ffm.platform.mac.MacSystemFunctions;
import oshi.ffm.util.platform.mac.IOKitUtilFFM;
import oshi.software.common.os.mac.MacOSProcess;
import oshi.software.common.os.mac.MacOperatingSystem;
import oshi.util.ParseUtil;
import oshi.util.tuples.Pair;

/**
 * FFM-backed macOS OSProcess.
 */
@ThreadSafe
public class MacOSProcessFFM extends MacOSProcess {

    private static final Logger LOG = LoggerFactory.getLogger(MacOSProcessFFM.class);

    private static final int ARGMAX = sysctl("kern.argmax", 0);
    // Room beyond the size a probe reports, so a read that fills the buffer is known to be possibly truncated
    private static final long ARGS_SLACK = 4096L;
    // proc_pidinfo flavors listing a process's thread handles and reading one thread's proc_threadinfo
    private static final int PROC_PIDLISTTHREADS = 6;
    private static final int PROC_PIDTHREADINFO = 5;
    // Room for threads started since the thread count was read, and a bound on how far the listing buffer grows
    private static final int THREAD_SLACK = 16;
    private static final int MAX_THREAD_CAPACITY = 1 << 20;
    private static final long TICKS_PER_MS;
    static {
        // default to 1 tick per nanosecond
        long ticksPerSec = 1_000_000_000L;
        IOIterator iter = IOKitUtilFFM.getMatchingServices("IOPlatformDevice");
        if (iter != null) {
            IORegistryEntry cpu = iter.next();
            while (cpu != null) {
                try (IORegistryEntry current = cpu) {
                    String name = current.getName();
                    if (name != null) {
                        String s = name.toLowerCase(Locale.ROOT);
                        if (s.startsWith("cpu") && s.length() > 3) {
                            // Frequency is typically only on lowest-numbered P-core
                            byte[] data = current.getByteArrayProperty("timebase-frequency");
                            if (data != null) {
                                ticksPerSec = ParseUtil.byteArrayToLong(data, 4, false);
                                break;
                            }
                        }
                    }
                }
                cpu = iter.next();
            }
            iter.release();
        }
        // Convert to ticks per millisecond
        TICKS_PER_MS = ticksPerSec / 1000L;
    }

    public MacOSProcessFFM(int pid, int major, int minor, MacOperatingSystem os) {
        super(pid, major, minor, os);
        updateAttributes();
    }

    @Override
    protected Pair<List<String>, Map<String, String>> queryArgsAndEnvironment() {
        int pid = getProcessID();
        // Get command line via sysctl
        int[] mib = { 1, 49, pid }; // CTL_KERN, KERN_PROCARGS2, pid
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment mibSeg = arena.allocateFrom(JAVA_INT, mib);
            MemorySegment sizeSeg = arena.allocate(JAVA_LONG);
            MemorySegment callState = arena.allocate(CAPTURED_STATE_LAYOUT);
            // Ask how much there is before allocating: the limit is a megabyte, which an arena would zero in full,
            // and a few kilobytes are typical
            if (0 == MacSystemFunctions.sysctl(callState, mibSeg, mib.length, MemorySegment.NULL, sizeSeg,
                    MemorySegment.NULL, 0L) && sizeSeg.get(JAVA_LONG, 0) > 0) {
                // The kernel truncates rather than fails when the buffer is short, so leave room beyond the probe.
                // A read that fills the buffer may be truncated, so arguments that grew between the calls are read
                // again at the limit, which always holds them.
                long needed = sizeSeg.get(JAVA_LONG, 0);
                for (long capacity : new long[] { Math.min(needed + ARGS_SLACK, ARGMAX), Math.max(needed, ARGMAX) }) {
                    MemorySegment procargs = arena.allocate(capacity);
                    sizeSeg.set(JAVA_LONG, 0, capacity);
                    if (0 == MacSystemFunctions.sysctl(callState, mibSeg, mib.length, procargs, sizeSeg,
                            MemorySegment.NULL, 0L) && (sizeSeg.get(JAVA_LONG, 0) < capacity || capacity >= ARGMAX)) {
                        int len = (int) sizeSeg.get(JAVA_LONG, 0);
                        return parseProcArgs(procargs.asSlice(0, len).toArray(JAVA_BYTE), len);
                    }
                }
            }
            // Don't warn for pid 0
            if (pid > 0 && LOG_MAC_SYSCTL_WARNING) {
                LOG.warn("Failed sysctl call for process arguments (kern.procargs2), process {} may not exist.", pid);
            }
        } catch (Throwable t) {
            LOG.debug("Failed to query process arguments for process {}", pid, t);
        }
        return new Pair<>(Collections.emptyList(), Collections.emptyMap());
    }

    @Override
    protected int queryLogicalProcessorCount() {
        return sysctl("hw.logicalcpu", 1);
    }

    @Override
    public long getSoftOpenFileLimit() {
        if (getProcessID() == this.os.getProcessId()) {
            return callInArenaLongOrDefault(arena -> {
                MemorySegment buffer = arena.allocate(RLIMIT);
                int result = getrlimit(MAC_RLIMIT_NOFILE, buffer);
                if (result == 0) {
                    return buffer.get(JAVA_LONG, RLIMIT.byteOffset(RLIM_CUR));
                }
                return 0L;
            }, LOG, DEBUG, "Failed to query soft open file limit", 0L);
        }
        return -1L; // not supported
    }

    @Override
    public long getHardOpenFileLimit() {
        if (getProcessID() == this.os.getProcessId()) {
            return callInArenaLongOrDefault(arena -> {
                MemorySegment buffer = arena.allocate(RLIMIT);
                int result = getrlimit(MAC_RLIMIT_NOFILE, buffer);
                if (result == 0) {
                    return buffer.get(JAVA_LONG, RLIMIT.byteOffset(RLIM_MAX));
                }
                return 0L;
            }, LOG, DEBUG, "Failed to query hard open file limit", 0L);
        }
        return -1L; // not supported
    }

    @Override
    public synchronized boolean updateAttributes() {
        long now = System.currentTimeMillis();
        int pid = getProcessID();
        boolean updated = callInArenaBooleanOrDefault(arena -> {
            MemorySegment taskAllInfo = arena.allocate(PROC_TASK_ALL_INFO);
            int infoResult = proc_pidinfo(pid, PROC_PIDTASKALLINFO, 0L, taskAllInfo,
                    (int) PROC_TASK_ALL_INFO.byteSize());
            if (infoResult <= 0) {
                return false;
            }
            MemorySegment ptinfo = taskAllInfo.asSlice(PROC_TASK_ALL_INFO.byteOffset(PTINFO),
                    PROC_TASK_INFO.byteSize());
            if (ptinfo.get(JAVA_INT, PROC_TASK_INFO.byteOffset(PTI_THREADNUM)) < 1) {
                return false;
            }
            MemorySegment pbsd = taskAllInfo.asSlice(PROC_TASK_ALL_INFO.byteOffset(PBSD), PROC_BSD_INFO.byteSize());

            // Get process path
            MemorySegment pathBuf = arena.allocate(PROC_PIDPATHINFO_MAXSIZE);
            if (proc_pidpath(pid, pathBuf, PROC_PIDPATHINFO_MAXSIZE) > 0) {
                this.path = pathBuf.getString(0).trim();
                // Overwrite name with last part of path
                String[] pathSplit = this.path.split("/", -1);
                if (pathSplit.length > 0) {
                    this.name = pathSplit[pathSplit.length - 1];
                }
            }
            if (this.name.isEmpty()) {
                // pbi_comm contains first 16 characters of name
                this.name = readFixedWidthString(pbsd, PROC_BSD_INFO.byteOffset(PBI_COMM), MAXCOMLEN);
            }

            // Get Process state based on status
            int status = pbsd.get(JAVA_INT, PROC_BSD_INFO.byteOffset(PBI_STATUS));
            this.state = stateFromStatus(status);

            // User and group info
            this.parentProcessID = pbsd.get(JAVA_INT, PROC_BSD_INFO.byteOffset(PBI_PPID));
            int uid = pbsd.get(JAVA_INT, PROC_BSD_INFO.byteOffset(PBI_UID));
            this.userID = Integer.toString(uid);

            int gid = pbsd.get(JAVA_INT, PROC_BSD_INFO.byteOffset(PBI_GID));
            this.groupID = Integer.toString(gid);

            // Process metrics
            this.threadCount = ptinfo.get(JAVA_INT, PROC_TASK_INFO.byteOffset(PTI_THREADNUM));
            this.priority = ptinfo.get(JAVA_INT, PROC_TASK_INFO.byteOffset(PTI_PRIORITY));
            this.virtualSize = ptinfo.get(JAVA_LONG, PROC_TASK_INFO.byteOffset(PTI_VIRTUAL_SIZE));
            this.residentSetSize = ptinfo.get(JAVA_LONG, PROC_TASK_INFO.byteOffset(PTI_RESIDENT_SIZE));
            // Default/fallback: RSS. Will be overwritten by phys_footprint when available.
            this.memoryFootprint = this.residentSetSize;
            this.kernelTime = ptinfo.get(JAVA_LONG, PROC_TASK_INFO.byteOffset(PTI_TOTAL_SYSTEM)) / TICKS_PER_MS;
            this.userTime = ptinfo.get(JAVA_LONG, PROC_TASK_INFO.byteOffset(PTI_TOTAL_USER)) / TICKS_PER_MS;

            long startSec = pbsd.get(JAVA_LONG, PROC_BSD_INFO.byteOffset(PBI_START_TVSEC));
            long startUsec = pbsd.get(JAVA_LONG, PROC_BSD_INFO.byteOffset(PBI_START_TVUSEC));
            this.startTime = startSec * 1000L + startUsec / 1000L;
            this.upTime = now - this.startTime;

            this.openFiles = pbsd.get(JAVA_INT, PROC_BSD_INFO.byteOffset(PBI_NFILES));
            int flags = pbsd.get(JAVA_INT, PROC_BSD_INFO.byteOffset(PBI_FLAGS));
            this.bitness = (flags & P_LP64) == 0 ? 32 : 64;

            this.majorFaults = ptinfo.get(JAVA_INT, PROC_TASK_INFO.byteOffset(PTI_PAGEINS));
            int totalFaults = ptinfo.get(JAVA_INT, PROC_TASK_INFO.byteOffset(PTI_FAULTS));
            // testing using getrusage confirms pti_faults includes both major and minor
            this.minorFaults = totalFaults - this.majorFaults;
            this.contextSwitches = ptinfo.get(JAVA_INT, PROC_TASK_INFO.byteOffset(PTI_CSW));
            // getrusage(RUSAGE_SELF) aggregates across all threads for current process
            if (getProcessID() == this.os.getProcessId()) {
                try {
                    MemorySegment rusageSegment = arena.allocate(MacSystemFunctions.RUSAGE_SIZE);
                    if (0 == MacSystemFunctions.getrusage(MacSystemFunctions.RUSAGE_SELF, rusageSegment)) {
                        this.voluntaryContextSwitches = rusageSegment.get(JAVA_LONG,
                                MacSystemFunctions.RUSAGE_NVCSW_OFFSET);
                        this.involuntaryContextSwitches = rusageSegment.get(JAVA_LONG,
                                MacSystemFunctions.RUSAGE_NIVCSW_OFFSET);
                        this.contextSwitches = this.voluntaryContextSwitches + this.involuntaryContextSwitches;
                    } else {
                        this.voluntaryContextSwitches = 0L;
                        this.involuntaryContextSwitches = 0L;
                    }
                } catch (Throwable t) {
                    LOG.debug("FFM getrusage failed: {}", t.toString());
                    this.voluntaryContextSwitches = 0L;
                    this.involuntaryContextSwitches = 0L;
                }
            }

            // Get rusage info for newer OS versions
            if (this.majorVersion > 10 || (this.majorVersion == 10 && this.minorVersion >= 9)) {
                MemorySegment rusage = arena.allocate(RUSAGEINFOV2);
                if (0 == proc_pid_rusage(pid, RUSAGE_INFO_V2, rusage)) {
                    this.bytesRead = rusage.get(JAVA_LONG, RUSAGEINFOV2.byteOffset(RI_DISKIO_BYTESREAD));
                    this.bytesWritten = rusage.get(JAVA_LONG, RUSAGEINFOV2.byteOffset(RI_DISKIO_BYTESWRITTEN));
                    this.memoryFootprint = rusage.get(JAVA_LONG, RUSAGEINFOV2.byteOffset(RI_PHYS_FOOTPRINT));
                }
            }

            return true;
        }, LOG, TRACE, "Failed to update process attributes", false);
        if (!updated) {
            this.state = INVALID;
        }
        return updated;
    }

    @Override
    protected String queryUserName(int uid) {
        return callInArenaOrDefault(arena -> {
            MemorySegment passwdStruct = ForeignFunctions.getStructFromNativePointer(getpwuid(uid), PASSWD, arena);
            if (passwdStruct == null) {
                return "";
            }
            MemorySegment nameAddress = passwdStruct.get(ADDRESS, PASSWD.byteOffset(groupElement("pw_name")));
            return ParseUtil.getStringValueOrEmpty(ForeignFunctions.getStringFromNativePointer(nameAddress, arena));
        }, LOG, TRACE, "Failed to look up user name", "");
    }

    @Override
    protected String queryGroupName(int gid) {
        return callInArenaOrDefault(arena -> {
            MemorySegment groupStruct = ForeignFunctions.getStructFromNativePointer(getgrgid(gid), GROUP, arena);
            if (groupStruct == null) {
                return "";
            }
            MemorySegment nameAddress = groupStruct.get(ADDRESS, GROUP.byteOffset(groupElement("gr_name")));
            return ParseUtil.getStringValueOrEmpty(ForeignFunctions.getStringFromNativePointer(nameAddress, arena));
        }, LOG, TRACE, "Failed to look up group name", "");
    }

    @Override
    protected List<byte @Nullable []> queryThreadInfos() {
        int pid = getProcessID();
        return callInArenaOrDefault(arena -> {
            // The listing reports no size for a null buffer, so start from the thread count read with the process,
            // leave room for threads started since, and grow the buffer if the kernel fills it
            int capacity = getThreadCount() + THREAD_SLACK;
            MemorySegment handles;
            int count;
            while (true) {
                handles = arena.allocate((long) capacity * Long.BYTES);
                count = proc_pidinfo(pid, PROC_PIDLISTTHREADS, 0L, handles, (int) handles.byteSize()) / Long.BYTES;
                if (count < capacity || capacity >= MAX_THREAD_CAPACITY) {
                    break;
                }
                capacity *= 2;
            }
            if (count <= 0 || !ThreadInfo
                    .handlesAreDistinct(handles.asSlice(0, (long) count * Long.BYTES).toArray(JAVA_LONG))) {
                // A handle that cannot name one thread leaves the reading to the fallback
                return Collections.<byte @Nullable []>emptyList();
            }
            MemorySegment info = arena.allocate(ThreadInfo.PROC_THREADINFO_SIZE);
            List<byte @Nullable []> threadInfos = new ArrayList<>(count);
            for (int i = 0; i < count; i++) {
                int read = proc_pidinfo(pid, PROC_PIDTHREADINFO, handles.getAtIndex(JAVA_LONG, i), info,
                        ThreadInfo.PROC_THREADINFO_SIZE);
                threadInfos.add(read >= ThreadInfo.PROC_THREADINFO_SIZE ? info.toArray(JAVA_BYTE) : null);
            }
            return Collections.unmodifiableList(threadInfos);
        }, LOG, TRACE, "Failed to query thread info", Collections.<byte @Nullable []>emptyList());
    }

    @Override
    protected String queryCurrentWorkingDirectory() {
        return callInArenaOrDefault(arena -> {
            MemorySegment vnodeInfo = arena.allocate(VNODE_PATH_INFO);
            if (proc_pidinfo(getProcessID(), PROC_PIDVNODEPATHINFO, 0L, vnodeInfo,
                    (int) VNODE_PATH_INFO.byteSize()) > 0) {
                // Get the current directory path using nested path elements
                return vnodeInfo.asSlice(VNODE_PATH_INFO.byteOffset(PVI_CDIR))
                        .asSlice(VNODE_INFO_PATH.byteOffset(VIP_PATH), MAXPATHLEN).getString(0);
            }
            return "";
        }, LOG, TRACE, "Failed to query the current working directory", "");
    }
}
