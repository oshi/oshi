/*
 * Copyright 2020-2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.software.common.os.mac;

import static oshi.software.os.OSProcess.State.NEW;
import static oshi.software.os.OSProcess.State.OTHER;
import static oshi.software.os.OSProcess.State.RUNNING;
import static oshi.software.os.OSProcess.State.SLEEPING;
import static oshi.software.os.OSProcess.State.STOPPED;
import static oshi.software.os.OSProcess.State.WAITING;
import static oshi.software.os.OSProcess.State.ZOMBIE;
import static oshi.util.Memoizer.memoize;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.IntFunction;
import java.util.function.Supplier;
import java.util.stream.Collectors;

import org.jspecify.annotations.Nullable;

import oshi.annotation.concurrent.ThreadSafe;
import oshi.driver.common.mac.ThreadInfo;
import oshi.driver.common.mac.ThreadInfo.ThreadStats;
import oshi.software.common.AbstractOSProcess;
import oshi.software.os.OSThread;
import oshi.util.GlobalConfig;
import oshi.util.ParseUtil;
import oshi.util.tuples.Pair;

/**
 * Abstract base shared by the macOS OSProcess implementations (JNA and FFM). Holds the field storage, the trivial
 * accessors, the command-line/argument/environment memoization, thread enumeration, affinity mask, and the {@code
 * pbi_status} state mapping. The native attribute reads ({@code proc_pidinfo}, the {@code KERN_PROCARGS2} sysctl, the
 * {@code getrlimit} file limits, and the logical-processor sysctl) are provided by the per-backend subclasses.
 */
@ThreadSafe
public abstract class MacOSProcess extends AbstractOSProcess {

    protected static final boolean LOG_MAC_SYSCTL_WARNING = GlobalConfig.get(GlobalConfig.OSHI_OS_MAC_SYSCTL_LOGWARNING,
            false);

    protected static final int MAC_RLIMIT_NOFILE = 8;

    // 64-bit flag
    protected static final int P_LP64 = 0x4;

    /*
     * macOS process states
     */
    private static final int SSLEEP = 1; // sleeping on high priority
    private static final int SWAIT = 2; // sleeping on low priority
    private static final int SRUN = 3; // running
    private static final int SIDL = 4; // intermediate state in process creation
    private static final int SZOMB = 5; // intermediate state in process termination
    private static final int SSTOP = 6; // process being traced

    /*
     * The kernel appends its own strings for the dynamic linker after the complete environment. Their names and order
     * were checked against exec_add_apple_strings() in bsd/kern/kern_exec.c, tag xnu-12377.121.6. At startup the
     * process zeroes the first ones in place, but of the two anchors only the values, so their names are still there.
     */
    // Everything from the last entry that starts with an anchor belongs to the kernel. ptr_munge was added in macOS
    // 10.14, main_stack is the fallback for older versions.
    private static final String KERNEL_ANCHOR = "ptr_munge=";
    private static final String KERNEL_ANCHOR_FALLBACK = "main_stack=";
    // The kernel only adds this one for processes started with the nano allocator flag. Users can set the same
    // variable.
    private static final String KERNEL_NANO_ZONE = "MallocNanoZone=1";
    private static final String KERNEL_PFZ = "pfz=0x";
    // The strings that can come before the anchor, in the order the kernel adds them. All but the nano zone have hex
    // values, so these are prefixes.
    private static final List<String> KERNEL_STRINGS_BEFORE_ANCHOR = Collections
            .unmodifiableList(Arrays.asList(KERNEL_PFZ, KERNEL_NANO_ZONE, "stack_guard=0x", "malloc_entropy=0x"));
    // The nulls that a zeroed pfz string leaves: 8 is the length of the shortest one, pfz=0x0, plus its terminator
    private static final int MIN_CLEARED_PFZ_NULLS = 8;

    protected final int majorVersion;
    protected final int minorVersion;
    protected final MacOperatingSystem os;

    private final Supplier<String> commandLine = memoize(this::queryCommandLine);
    private final Supplier<Pair<List<String>, Map<String, String>>> argsEnviron = memoize(
            this::queryArgsAndEnvironment);

    // The names are looked up when asked for: a process listing reads thousands of IDs, most from a handful of
    // users and groups, and few callers read every process's names
    // Each name is kept with the ID it was looked up for, so a refresh that finds a different ID looks it up again
    private final AtomicReference<@Nullable Pair<String, String>> user = new AtomicReference<>();
    private final AtomicReference<@Nullable Pair<String, String>> group = new AtomicReference<>();

    protected volatile String userID = "";
    protected volatile String groupID = "";
    protected volatile long residentSetSize;
    protected volatile long memoryFootprint;
    protected volatile long openFiles;
    protected volatile int bitness;
    protected volatile long minorFaults;
    protected volatile long majorFaults;
    protected volatile long contextSwitches;
    protected volatile long voluntaryContextSwitches;
    protected volatile long involuntaryContextSwitches;

    /**
     * Constructs a new {@code MacOSProcess}.
     *
     * @param pid   the process ID
     * @param major the major version number
     * @param minor the minor version number
     * @param os    the owning operating system
     */
    protected MacOSProcess(int pid, int major, int minor, MacOperatingSystem os) {
        super(pid);
        this.majorVersion = major;
        this.minorVersion = minor;
        this.os = os;
        // macOS historically reports an empty (not null) name until updateAttributes() populates it
        this.name = "";
    }

    @Override
    public String getCommandLine() {
        return this.commandLine.get();
    }

    private String queryCommandLine() {
        return String.join(" ", getArguments());
    }

    @Override
    public List<String> getArguments() {
        return argsEnviron.get().getA();
    }

    @Override
    public Map<String, String> getEnvironmentVariables() {
        return argsEnviron.get().getB();
    }

    @Override
    public String getCurrentWorkingDirectory() {
        return queryCurrentWorkingDirectory();
    }

    @Override
    public String getUser() {
        return nameForId(this.user, this.userID, this::queryUserName);
    }

    @Override
    public String getUserID() {
        return this.userID;
    }

    @Override
    public String getGroup() {
        return nameForId(this.group, this.groupID, this::queryGroupName);
    }

    /**
     * Gets the name for an ID, looking it up unless the name cached was looked up for the same ID.
     *
     * @param cache  the ID and name last looked up
     * @param id     the current ID
     * @param lookup looks up the name for a numeric ID, returning an empty string if there is none
     * @return the name, or the ID if it has none
     */
    private static String nameForId(AtomicReference<@Nullable Pair<String, String>> cache, String id,
            IntFunction<String> lookup) {
        Pair<String, String> cached = cache.get();
        if (cached != null && cached.getA().equals(id)) {
            return cached.getB();
        }
        String name = lookup.apply(ParseUtil.parseIntOrDefault(id, -1));
        String result = name.isEmpty() ? id : name;
        cache.set(new Pair<>(id, result));
        return result;
    }

    @Override
    public String getGroupID() {
        return this.groupID;
    }

    @Override
    public List<OSThread> getThreadDetails() {
        long now = System.currentTimeMillis();
        // The threads of a process its owner or root can query come from the kernel directly. The fallback lists every
        // thread on the system, which costs a command and far more time.
        List<ThreadStats> threads = ThreadInfo.parseThreadInfos(queryThreadInfos());
        if (threads.isEmpty()) {
            threads = ThreadInfo.queryTaskThreads(getProcessID());
        }
        return threads.stream().parallel().map(stat -> {
            // For long running threads the start time calculation can overestimate
            long start = Math.max(now - stat.getUpTime(), getStartTime());
            return new MacOSThread(getProcessID(), stat.getThreadId(), stat.getState(), stat.getSystemTime(),
                    stat.getUserTime(), start, now - start, stat.getPriority());
        }).collect(Collectors.toList());
    }

    @Override
    public long getResidentMemory() {
        return this.residentSetSize;
    }

    @Override
    public long getPrivateResidentMemory() {
        return this.memoryFootprint;
    }

    @Override
    public long getOpenFiles() {
        return this.openFiles;
    }

    @Override
    public int getBitness() {
        return this.bitness;
    }

    @Override
    public long getAffinityMask() {
        // macOS doesn't do affinity. Return a bitmask of the current processors.
        int logicalProcessorCount = queryLogicalProcessorCount();
        return logicalProcessorCount < 64 ? (1L << logicalProcessorCount) - 1 : -1L;
    }

    @Override
    public long getMinorFaults() {
        return this.minorFaults;
    }

    @Override
    public long getMajorFaults() {
        return this.majorFaults;
    }

    @Override
    public long getContextSwitches() {
        return this.contextSwitches;
    }

    @Override
    public long getVoluntaryContextSwitches() {
        return this.voluntaryContextSwitches;
    }

    @Override
    public long getInvoluntaryContextSwitches() {
        return this.involuntaryContextSwitches;
    }

    /**
     * Maps a macOS {@code pbi_status} value to an {@link State}.
     *
     * @param status the {@code pbi_status} value
     * @return the corresponding process state
     */
    protected static State stateFromStatus(int status) {
        switch (status) {
            case SSLEEP:
                return SLEEPING;
            case SWAIT:
                return WAITING;
            case SRUN:
                return RUNNING;
            case SIDL:
                return NEW;
            case SZOMB:
                return ZOMBIE;
            case SSTOP:
                return STOPPED;
            default:
                return OTHER;
        }
    }

    /**
     * Parses the buffer returned by the {@code KERN_PROCARGS2} sysctl into the process arguments and environment.
     * <p>
     * The buffer holds an {@code int} argument count, a null-terminated {@code exec_path} string, null padding, then
     * exactly that many contiguous null-terminated arguments (the first of which repeats {@code exec_path}), then the
     * null-terminated environment entries. After those come strings the kernel passes to the dynamic linker, which are
     * not part of the environment.
     *
     * @param procargs the raw sysctl buffer
     * @param size     the number of valid bytes in {@code procargs}, as reported by the sysctl
     * @return a pair of the argument list and the environment map, both empty if the buffer is unusable
     */
    protected static Pair<List<String>, Map<String, String>> parseProcArgs(byte[] procargs, int size) {
        List<String> args = new ArrayList<>();
        // API does not specify any particular order of entries, but it is reasonable to
        // maintain whatever order the OS provided to the end user
        Map<String, String> env = new LinkedHashMap<>();
        int limit = Math.min(size, procargs.length);
        if (limit > Integer.BYTES) {
            int nargs = (int) ParseUtil.byteArrayToLong(procargs, Integer.BYTES, false);
            // Sanity check. Every argument occupies at least its null terminator, so the bytes remaining after the
            // count bound how many there can be. A process may legitimately have many thousands of arguments.
            if (nargs > 0 && nargs <= limit - Integer.BYTES) {
                // Skip the leading int and the exec_path string, which the first argument repeats, then the padding
                // between exec_path and the arguments
                int offset = nextNull(procargs, Integer.BYTES, limit);
                while (offset < limit && procargs[offset] == 0) {
                    offset++;
                }
                // The arguments are contiguous, so consume exactly nargs of them rather than treating a null as
                // padding: an empty argument is a legal argv entry, and skipping it would both drop it and pull an
                // environment entry into the argument list.
                for (int i = 0; i < nargs && offset < limit; i++) {
                    int end = nextNull(procargs, offset, limit);
                    if (end == limit) {
                        // Unterminated: the reported size cut through this entry, so what is left is a fragment
                        // rather than a value the process was given
                        break;
                    }
                    args.add(decode(procargs, offset, end));
                    offset = end + 1;
                }
                for (String entry : environmentEntries(procargs, offset, limit)) {
                    int idx = entry.indexOf('=');
                    if (idx > 0) {
                        env.put(entry.substring(0, idx), entry.substring(idx + 1));
                    }
                }
            }
        }
        return new Pair<>(Collections.unmodifiableList(args), Collections.unmodifiableMap(env));
    }

    /**
     * Returns the null-terminated entries in {@code [from, limit)}, without the kernel's strings at the end.
     * <p>
     * The kernel's strings always follow the complete environment, so they are found from the end: a variable that
     * looks like one of them does not cut off the variables after it.
     */
    private static List<String> environmentEntries(byte[] buf, int from, int limit) {
        List<String> entries = new ArrayList<>();
        // The number of nulls in front of each entry
        List<Integer> gaps = new ArrayList<>();
        int anchor = -1;
        int fallback = -1;
        int offset = from;
        while (offset < limit) {
            int start = offset;
            while (start < limit && buf[start] == 0) {
                start++;
            }
            int end = nextNull(buf, start, limit);
            if (end == limit) {
                // Nothing left, or unterminated: a truncated value is worse than a missing one
                break;
            }
            String entry = decode(buf, start, end);
            if (entry.startsWith(KERNEL_ANCHOR)) {
                anchor = entries.size();
            } else if (entry.startsWith(KERNEL_ANCHOR_FALLBACK)) {
                fallback = entries.size();
            }
            entries.add(entry);
            gaps.add(start - offset);
            offset = end;
        }
        int size = anchor >= 0 ? anchor : fallback;
        if (size < 0) {
            return entries;
        }
        // Drop the strings between the environment and the anchor that the process has not cleared, each at most once
        for (int i = KERNEL_STRINGS_BEFORE_ANCHOR.size() - 1; i >= 0 && size > 0; i--) {
            String kernelString = KERNEL_STRINGS_BEFORE_ANCHOR.get(i);
            // The process clears these strings in order, so nothing after one that is still there has been cleared
            boolean fromKernel = entries.get(size - 1).startsWith(kernelString) && gaps.get(size) == 1;
            if (KERNEL_NANO_ZONE.equals(kernelString)) {
                // This one is never cleared. The kernel's own always follows pfz, or the nulls that are left of it.
                fromKernel = entries.get(size - 1).equals(kernelString) && (gaps.get(size - 1) >= MIN_CLEARED_PFZ_NULLS
                        || (fromKernel && size > 1 && entries.get(size - 2).startsWith(KERNEL_PFZ)));
            }
            if (fromKernel) {
                size--;
            }
        }
        return entries.subList(0, size);
    }

    /**
     * Decodes the bytes in {@code [from, to)} as UTF-8. The range must be delimited by scanning for the null
     * terminator: a multi-byte character is longer in bytes than the decoded String is in chars, so advancing an offset
     * by the char count lands mid-character and corrupts every entry that follows.
     */
    private static String decode(byte[] buf, int from, int to) {
        return new String(buf, from, to - from, StandardCharsets.UTF_8);
    }

    /**
     * Returns the index of the next null byte at or after {@code from}, or {@code limit} if there is none.
     */
    private static int nextNull(byte[] buf, int from, int limit) {
        int idx = from;
        while (idx < limit && buf[idx] != 0) {
            idx++;
        }
        return idx;
    }

    /**
     * Queries this process's arguments and environment via the backend-specific {@code KERN_PROCARGS2} sysctl.
     *
     * @return a pair of the argument list and the environment map
     */
    protected abstract Pair<List<String>, Map<String, String>> queryArgsAndEnvironment();

    /**
     * Returns the number of logical processors via the backend-specific {@code hw.logicalcpu} sysctl.
     *
     * @return the logical processor count
     */
    protected abstract int queryLogicalProcessorCount();

    /**
     * Looks up a user's name with {@code getpwuid}.
     *
     * @param uid the user ID
     * @return the user name, or an empty string if there is none
     */
    protected abstract String queryUserName(int uid);

    /**
     * Looks up a group's name with {@code getgrgid}.
     *
     * @param gid the group ID
     * @return the group name, or an empty string if there is none
     */
    protected abstract String queryGroupName(int gid);

    /**
     * Queries this process's current working directory.
     *
     * @return the directory, or an empty string if it cannot be read
     */
    protected abstract String queryCurrentWorkingDirectory();

    /**
     * Reads the {@code struct proc_threadinfo} of each of this process's threads, listing them with
     * {@code PROC_PIDLISTTHREADS} and reading each with {@code PROC_PIDTHREADINFO}.
     *
     * @return the structures, of {@link ThreadInfo#PROC_THREADINFO_SIZE} bytes, in listing order, with null for a
     *         thread that could not be read; empty if the threads could not be listed
     */
    protected abstract List<byte @Nullable []> queryThreadInfos();
}
