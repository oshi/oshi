/*
 * Copyright 2020-2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.software.common.os.windows;

import static oshi.software.os.OSProcess.State.INVALID;
import static oshi.software.os.OSProcess.State.RUNNING;
import static oshi.software.os.OSProcess.State.SUSPENDED;
import static oshi.util.Memoizer.memoize;

import java.io.File;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import java.util.stream.Collectors;

import org.jspecify.annotations.Nullable;

import oshi.annotation.concurrent.ThreadSafe;
import oshi.driver.common.windows.registry.ProcessPerfCounterBlock;
import oshi.driver.common.windows.registry.ThreadPerfCounterBlock;
import oshi.driver.common.windows.registry.WtsInfo;
import oshi.software.common.AbstractOSProcess;
import oshi.software.os.OSThread;
import oshi.software.os.OperatingSystem;
import oshi.util.Constants;
import oshi.util.GlobalConfig;
import oshi.util.tuples.Pair;
import oshi.util.tuples.Triplet;

/**
 * Common base class for Windows OS process implementations, containing shared fields, getters, and non-native methods.
 */
@ThreadSafe
public abstract class WindowsOSProcess extends AbstractOSProcess {

    /** Maximum number of handles per process, accounting for 32-bit vs 64-bit Windows. */
    protected static final long MAX_WINDOWS_HANDLES;
    static {
        if (System.getenv("ProgramFiles(x86)") == null) {
            MAX_WINDOWS_HANDLES = 16_777_216L - 32_768L;
        } else {
            MAX_WINDOWS_HANDLES = 16_777_216L - 65_536L;
        }
    }

    /** Whether to use batch WMI queries for command line retrieval. */
    protected static final boolean USE_BATCH_COMMANDLINE = GlobalConfig
            .get(GlobalConfig.OSHI_OS_WINDOWS_COMMANDLINE_BATCH, false);

    /** Whether to check thread states to determine if a process is suspended. */
    protected static final boolean USE_PROCSTATE_SUSPENDED = GlobalConfig
            .get(GlobalConfig.OSHI_OS_WINDOWS_PROCSTATE_SUSPENDED, false);

    private final WindowsOperatingSystem os;

    private final Supplier<Pair<String, String>> userInfo = memoize(this::queryUserInfo);
    private final Supplier<Pair<String, String>> groupInfo = memoize(this::queryGroupInfo);
    private final Supplier<String> currentWorkingDirectory = memoize(this::queryCwd);
    private final Supplier<String> commandLine = memoize(this::queryCommandLine);
    private final Supplier<List<String>> args = memoize(this::queryArguments);
    private final Supplier<Triplet<String, String, Map<String, String>>> cwdCmdEnv = memoize(
            this::queryCwdCommandlineEnvironment);
    private final AtomicReference<@Nullable Map<Integer, ThreadPerfCounterBlock>> tcb = new AtomicReference<>();
    // Neither changes while the process runs, and reading them opens a handle to the process, so each is read once,
    // when first asked for, rather than on every listing and update
    private final Supplier<Pair<String, Integer>> pathBitness = memoize(this::queryPathAndBitness);

    private volatile long workingSetSize;
    private volatile long privateWorkingSetSize;
    private volatile long openFiles;
    private volatile long pageFaults;

    /**
     * Constructor.
     *
     * @param pid           the pid
     * @param os            the os
     * @param processMap    the processMap
     * @param processWtsMap the processWtsMap
     * @param threadMap     the threadMap, or {@code null} if the thread details have not been queried
     */
    protected WindowsOSProcess(int pid, WindowsOperatingSystem os, Map<Integer, ProcessPerfCounterBlock> processMap,
            Map<Integer, WtsInfo> processWtsMap, @Nullable Map<Integer, ThreadPerfCounterBlock> threadMap) {
        super(pid);
        this.os = os;
        updateAttributes(processMap.get(pid), processWtsMap.get(pid), threadMap);
    }

    /**
     * Returns the {@link OperatingSystem} instance associated with this process.
     *
     * @return the operating system instance
     */
    protected OperatingSystem getOs() {
        return this.os;
    }

    /**
     * Returns the memoized CWD/CommandLine/Environment triplet.
     *
     * @return the triplet
     */
    protected Triplet<String, String, Map<String, String>> getCwdCmdEnv() {
        return cwdCmdEnv.get();
    }

    @Override
    public String getCommandLine() {
        return this.commandLine.get();
    }

    @Override
    public List<String> getArguments() {
        return args.get();
    }

    @Override
    public Map<String, String> getEnvironmentVariables() {
        return cwdCmdEnv.get().getC();
    }

    @Override
    public String getCurrentWorkingDirectory() {
        return currentWorkingDirectory.get();
    }

    @Override
    public String getUser() {
        return userInfo.get().getA();
    }

    @Override
    public String getUserID() {
        return userInfo.get().getB();
    }

    @Override
    public String getGroup() {
        return groupInfo.get().getA();
    }

    @Override
    public String getGroupID() {
        return groupInfo.get().getB();
    }

    @Override
    public long getResidentMemory() {
        return this.workingSetSize;
    }

    @Override
    public long getPrivateResidentMemory() {
        return this.privateWorkingSetSize;
    }

    @Override
    public long getOpenFiles() {
        return this.openFiles;
    }

    @Override
    public long getSoftOpenFileLimit() {
        return MAX_WINDOWS_HANDLES;
    }

    @Override
    public long getHardOpenFileLimit() {
        return MAX_WINDOWS_HANDLES;
    }

    @Override
    public String getPath() {
        String nativePath = pathBitness.get().getA();
        return nativePath.isEmpty() ? super.getPath() : nativePath;
    }

    @Override
    public int getBitness() {
        return pathBitness.get().getB();
    }

    private Pair<String, Integer> queryPathAndBitness() {
        return queryPathAndBitness(this.os.getBitness());
    }

    /**
     * Opens a handle to this process to read its executable path and whether it runs under WOW64.
     *
     * @param osBitness the operating system's bitness, which a process has unless it runs under WOW64
     * @return the path, or an empty string if it cannot be read, and the bitness
     */
    protected abstract Pair<String, Integer> queryPathAndBitness(int osBitness);

    @Override
    public long getMinorFaults() {
        return this.pageFaults;
    }

    @Override
    public List<OSThread> getThreadDetails() {
        Pair<Map<Integer, ThreadPerfCounterBlock>, String> threads = threadBlocks();
        String procName = threads.getB();
        return threads.getA().entrySet().stream().parallel()
                .filter(entry -> entry.getValue().getOwningProcessID() == this.getProcessID())
                .map(entry -> new WindowsOSThread(this.os, getProcessID(), entry.getKey(), procName, entry.getValue()))
                .collect(Collectors.toList());
    }

    /**
     * {@inheritDoc}
     * <p>
     * Windows counts context switches per thread, so this sums them over the process's threads, querying their
     * performance counters as {@link #getThreadDetails()} does unless they were queried with the process.
     */
    @Override
    public long getContextSwitches() {
        return sumContextSwitches(threadBlocks().getA(), getProcessID());
    }

    /**
     * Sums the context switches of the threads a process owns.
     *
     * @param threads thread performance counter blocks, keyed by thread ID, which may include other processes'
     * @param pid     the process ID
     * @return the total context switches of the process's threads
     */
    static long sumContextSwitches(Map<Integer, ThreadPerfCounterBlock> threads, int pid) {
        return threads.values().stream().filter(t -> t.getOwningProcessID() == pid)
                .mapToLong(ThreadPerfCounterBlock::getContextSwitches).sum();
    }

    /**
     * Returns this process's thread performance counter blocks and the name to label them with, querying the blocks if
     * the last refresh did not.
     *
     * @return the thread blocks, possibly including other processes', and the process name
     */
    private Pair<Map<Integer, ThreadPerfCounterBlock>, String> threadBlocks() {
        // Take both fields in one lock hold so the map and the name labelling it come from the same refresh.
        // Reading them separately would let a concurrent update place a snapshot boundary between them.
        Map<Integer, ThreadPerfCounterBlock> threads;
        String procName;
        synchronized (this) {
            threads = this.tcb.get();
            procName = this.name;
        }
        if (threads == null) {
            // One read of every thread on the system, shared with the other processes a caller asks about
            threads = this.os.getCachedThreadMap();
        }
        return new Pair<>(threads, procName);
    }

    /**
     * {@inheritDoc}
     * <p>
     * Reads this process's counters from the performance data the operating system object caches briefly for every
     * process, as {@link OperatingSystem#getProcess(int)} does, so a caller updating many processes shares one read of
     * it.
     */
    @Override
    public boolean updateAttributes() {
        int pid = getProcessID();
        Set<Integer> pids = Collections.singleton(pid);
        WtsInfo wts = this.os.queryProcessWtsMap(pids).get(pid);
        // The performance data is cached, so it can still name a process that has exited; the WTS query is fresh
        ProcessPerfCounterBlock pcb = wts == null ? null : this.os.getCachedProcessMap().get(pid);
        // When this build does not query threads, hand back the existing map so the writer republishes it unchanged
        // rather than discarding it
        Map<Integer, ThreadPerfCounterBlock> threadMap = USE_PROCSTATE_SUSPENDED ? this.os.getCachedThreadMap()
                : getTcb();
        return updateAttributes(pcb, wts, threadMap);
    }

    /**
     * Updates process attributes from performance counter and WTS data, then performs native-specific updates.
     * Subclasses should call {@code super.updateAttributes(pcb, wts, threadMap)} and then perform native handle-based
     * updates.
     *
     * @param pcb       Performance counter block for this process, or null if unavailable
     * @param wts       WTS info for this process, or null if unavailable
     * @param threadMap Thread performance counter blocks for this process, or null if they were queried and none were
     *                  found. Passed in rather than published beforehand so that one refresh's name, thread map and
     *                  counters all become visible together. A caller that did not query must pass {@link #getTcb()},
     *                  not null, which would discard the map it already holds.
     * @return true if the process is valid after the update
     */
    protected synchronized boolean updateAttributes(@Nullable ProcessPerfCounterBlock pcb, @Nullable WtsInfo wts,
            @Nullable Map<Integer, ThreadPerfCounterBlock> threadMap) {
        this.tcb.set(threadMap);
        if (pcb == null) {
            this.state = INVALID;
            return false;
        }
        this.name = pcb.getName();
        this.parentProcessID = pcb.getParentProcessID();
        this.priority = pcb.getPriority();
        this.workingSetSize = pcb.getWorkingSetSize();
        this.privateWorkingSetSize = pcb.getPrivateWorkingSetSize();
        this.startTime = pcb.getStartTime();
        // Measured to now rather than taken from the block, which may have been read up to a memoizer period before
        // the WTS data queried for this update: a caller divides that data's CPU times by this up time
        this.upTime = Math.max(1L, System.currentTimeMillis() - pcb.getStartTime());
        this.bytesRead = pcb.getBytesRead();
        this.bytesWritten = pcb.getBytesWritten();
        this.pageFaults = pcb.getPageFaults();
        if (wts != null) {
            this.path = wts.getPath();
            this.threadCount = wts.getThreadCount();
            this.virtualSize = wts.getVirtualSize();
            this.kernelTime = wts.getKernelTime();
            this.userTime = wts.getUserTime();
            this.openFiles = wts.getOpenFiles();
        }

        this.state = RUNNING;
        Map<Integer, ThreadPerfCounterBlock> threadBlocks = this.tcb.get();
        if (threadBlocks != null) {
            int pid = this.getProcessID();
            for (ThreadPerfCounterBlock tpd : threadBlocks.values()) {
                if (tpd.getOwningProcessID() == pid) {
                    if (tpd.getThreadWaitReason() == 5) {
                        this.state = SUSPENDED;
                    } else {
                        this.state = RUNNING;
                        break;
                    }
                }
            }
        }

        return !this.state.equals(INVALID);
    }

    /**
     * Returns the thread performance counter blocks last published for this process.
     *
     * @return the thread counter block map, or {@code null} if none has been recorded
     */
    protected @Nullable Map<Integer, ThreadPerfCounterBlock> getTcb() {
        return this.tcb.get();
    }

    /**
     * Queries the command line for this process.
     *
     * @return the command line string
     */
    protected abstract String queryCommandLine();

    /**
     * Queries the argument list for this process.
     *
     * @return the list of arguments
     */
    protected abstract List<String> queryArguments();

    private String queryCwd() {
        if (!cwdCmdEnv.get().getA().isEmpty()) {
            return cwdCmdEnv.get().getA();
        }
        if (getProcessID() == this.os.getProcessId()) {
            String cwd = new File(".").getAbsolutePath();
            if (!cwd.isEmpty()) {
                return cwd.substring(0, cwd.length() - 1);
            }
        }
        return "";
    }

    /**
     * Queries user account information for this process.
     *
     * @return a pair of (account name, SID string)
     */
    protected abstract Pair<String, String> queryUserInfo();

    /**
     * Queries group account information for this process.
     *
     * @return a pair of (group name, SID string)
     */
    protected abstract Pair<String, String> queryGroupInfo();

    /**
     * Queries the current working directory, command line, and environment variables from process memory.
     *
     * @return a triplet of (cwd, commandLine, environmentVariables)
     */
    protected abstract Triplet<String, String, Map<String, String>> queryCwdCommandlineEnvironment();

    /**
     * Returns a default empty triplet for cwd, command line, and environment.
     *
     * @return a triplet of empty string, empty string, and empty map
     */
    protected static Triplet<String, String, Map<String, String>> defaultCwdCommandlineEnvironment() {
        return new Triplet<>("", "", Collections.emptyMap());
    }

    /**
     * Returns a default pair of unknown values.
     *
     * @return a pair of {@link Constants#UNKNOWN} strings
     */
    protected static Pair<String, String> defaultPair() {
        return new Pair<>(Constants.UNKNOWN, Constants.UNKNOWN);
    }
}
