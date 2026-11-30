/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.software.common.os.windows;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.greaterThan;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.lessThan;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

import oshi.driver.common.windows.registry.ProcessPerfCounterBlock;
import oshi.driver.common.windows.registry.ThreadPerfCounterBlock;
import oshi.driver.common.windows.registry.WtsInfo;
import oshi.driver.common.windows.wmi.Win32OperatingSystem.OSVersionProperty;
import oshi.driver.common.windows.wmi.WmiResult;
import oshi.software.os.FileSystem;
import oshi.software.os.InternetProtocolStats;
import oshi.software.os.NetworkParams;
import oshi.software.os.OSProcess;
import oshi.software.os.OSProcess.State;
import oshi.software.os.OSThread;
import oshi.util.tuples.Pair;
import oshi.util.tuples.Triplet;

/**
 * Tests that processes and threads refresh from the performance data the operating system object caches, rather than
 * each reading it for itself. The data comes from fixtures, so this runs on any platform.
 */
class WindowsProcessCacheTest {

    private static final int PROCESSES = 10;
    private static final int FIRST_PID = 100;

    /**
     * A system of {@link #PROCESSES} processes, each the child of the one before it, each with two threads.
     */
    private static final class FixtureOperatingSystem extends WindowsOperatingSystem {
        private final Map<Integer, ProcessPerfCounterBlock> processes = new ConcurrentHashMap<>();
        private final Map<Integer, WtsInfo> wts = new ConcurrentHashMap<>();
        private final Map<Integer, ThreadPerfCounterBlock> threads = new ConcurrentHashMap<>();
        private final AtomicInteger processReads = new AtomicInteger();
        private final AtomicInteger threadReads = new AtomicInteger();
        private final AtomicInteger handleOpens = new AtomicInteger();
        // Whether the registry performance data is available, or the performance counter fallback is in use
        private final boolean registry;

        private FixtureOperatingSystem() {
            this(true);
        }

        private FixtureOperatingSystem(boolean registry) {
            this.registry = registry;
            for (int i = 0; i < PROCESSES; i++) {
                int pid = FIRST_PID + i;
                processes.put(pid,
                        new ProcessPerfCounterBlock("proc" + pid, pid - 1, 8, 1L, 2L, 1000L + i, 5L, 6L, 7L, 8L));
                wts.put(pid, new WtsInfo("proc" + pid, "C:\\proc" + pid + ".exe", 2, 3L, 40L, 50L, 6L));
                for (int t = 0; t < 2; t++) {
                    int tid = pid * 10 + t;
                    threads.put(tid, new ThreadPerfCounterBlock(Integer.toString(t), tid, pid, 1000L, 0L, 0L, 8, 5, 0,
                            0L, pid + t));
                }
            }
        }

        @Override
        protected @Nullable Map<Integer, ProcessPerfCounterBlock> buildProcessMapFromRegistry(
                @Nullable Collection<Integer> pids) {
            if (!registry) {
                return null;
            }
            processReads.incrementAndGet();
            return processes;
        }

        @Override
        protected @Nullable Map<Integer, ProcessPerfCounterBlock> buildProcessMapFromPerfCounters(
                @Nullable Collection<Integer> pids) {
            processReads.incrementAndGet();
            return processes;
        }

        @Override
        protected @Nullable Map<Integer, ThreadPerfCounterBlock> buildThreadMapFromRegistry(
                @Nullable Collection<Integer> pids) {
            if (!registry) {
                return null;
            }
            threadReads.incrementAndGet();
            return threads;
        }

        @Override
        protected @Nullable Map<Integer, ThreadPerfCounterBlock> buildThreadMapFromPerfCounters(
                @Nullable Collection<Integer> pids) {
            threadReads.incrementAndGet();
            return threads;
        }

        @Override
        protected Map<Integer, WtsInfo> queryProcessWtsMap(@Nullable Collection<Integer> pids) {
            // As the real query does, return only the processes asked for, of those that still exist
            return wts.entrySet().stream().filter(e -> pids == null || pids.contains(e.getKey()))
                    .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
        }

        @Override
        protected OSProcess createOSProcess(int pid, Map<Integer, ProcessPerfCounterBlock> processMap,
                Map<Integer, WtsInfo> processWtsMap, @Nullable Map<Integer, ThreadPerfCounterBlock> threadMap) {
            return new FixtureProcess(pid, this, processMap, processWtsMap, threadMap);
        }

        @Override
        protected WmiResult<OSVersionProperty> queryOsVersion() {
            throw new UnsupportedOperationException();
        }

        @Override
        protected int queryBitness(int jvmBitness) {
            return 64;
        }

        @Override
        public int getProcessId() {
            return FIRST_PID;
        }

        @Override
        public int getThreadId() {
            return FIRST_PID * 10 + 1;
        }

        @Override
        public int getProcessCount() {
            return processes.size();
        }

        @Override
        public int getThreadCount() {
            return threads.size();
        }

        @Override
        public long getSystemUptime() {
            return 0L;
        }

        @Override
        public long getSystemBootTime() {
            return 0L;
        }

        @Override
        public FileSystem getFileSystem() {
            throw new UnsupportedOperationException();
        }

        @Override
        public InternetProtocolStats getInternetProtocolStats() {
            throw new UnsupportedOperationException();
        }

        @Override
        public NetworkParams getNetworkParams() {
            throw new UnsupportedOperationException();
        }
    }

    private static final class FixtureProcess extends WindowsOSProcess {
        private FixtureProcess(int pid, WindowsOperatingSystem os, Map<Integer, ProcessPerfCounterBlock> processMap,
                Map<Integer, WtsInfo> processWtsMap, @Nullable Map<Integer, ThreadPerfCounterBlock> threadMap) {
            super(pid, os, processMap, processWtsMap, threadMap);
        }

        @Override
        public long getAffinityMask() {
            return 0L;
        }

        @Override
        protected Pair<String, Integer> queryPathAndBitness(int osBitness) {
            ((FixtureOperatingSystem) getOs()).handleOpens.incrementAndGet();
            // Process 105 runs under WOW64
            return new Pair<>("C:\\native" + getProcessID() + ".exe", getProcessID() == FIRST_PID + 5 ? 32 : osBitness);
        }

        @Override
        protected String queryCommandLine() {
            return "";
        }

        @Override
        protected List<String> queryArguments() {
            return Collections.emptyList();
        }

        @Override
        protected Pair<String, String> queryUserInfo() {
            return defaultPair();
        }

        @Override
        protected Pair<String, String> queryGroupInfo() {
            return defaultPair();
        }

        @Override
        protected Triplet<String, String, Map<String, String>> queryCwdCommandlineEnvironment() {
            return defaultCwdCommandlineEnvironment();
        }
    }

    private static List<Integer> pids(List<OSProcess> processes) {
        return processes.stream().map(OSProcess::getProcessID).sorted().collect(Collectors.toList());
    }

    @Test
    void testUpdatingEveryProcessSharesOneRead() {
        FixtureOperatingSystem os = new FixtureOperatingSystem();
        List<OSProcess> processes = os.getProcesses();
        assertThat(processes.size(), is(PROCESSES));
        for (OSProcess process : processes) {
            assertThat(process.updateAttributes(), is(true));
            assertThat(process.getKernelTime(), is(40L));
        }
        // One read serves the listing and every update made while it is cached; allow a second for a slow machine
        assertThat("Updates should not each read every process", os.processReads.get(), lessThan(PROCESSES));
    }

    @Test
    void testUpTimeAdvancesBetweenUpdatesFromOneCachedRead() throws InterruptedException {
        FixtureOperatingSystem os = new FixtureOperatingSystem();
        OSProcess process = os.getProcess(FIRST_PID);
        assertNotNull(process);
        // The cached block says 5 ms, as when it was read; the process started at 1000 ms after the epoch
        long firstUpTime = process.getUpTime();
        assertThat(firstUpTime, is(greaterThan(5L)));
        Thread.sleep(20L);
        assertThat(process.updateAttributes(), is(true));
        assertThat("Up time should advance with the fresh CPU times, whether or not the block was read again",
                process.getUpTime(), is(greaterThan(firstUpTime)));
        assertThat(process.getStartTime(), is(1000L));
    }

    @Test
    void testPathAndBitnessAreReadOnceWhenAskedFor() {
        FixtureOperatingSystem os = new FixtureOperatingSystem();
        List<OSProcess> processes = os.getProcesses();
        for (OSProcess process : processes) {
            assertThat(process.updateAttributes(), is(true));
        }
        assertThat("Listing and updating should open no process handles", os.handleOpens.get(), is(0));
        OSProcess wow64 = os.getProcess(FIRST_PID + 5);
        assertNotNull(wow64);
        assertThat(wow64.getPath(), is("C:\\native" + (FIRST_PID + 5) + ".exe"));
        assertThat(wow64.getBitness(), is(32));
        assertThat(wow64.getBitness(), is(32));
        wow64.updateAttributes();
        assertThat(wow64.getPath(), is("C:\\native" + (FIRST_PID + 5) + ".exe"));
        assertThat("One handle serves both values for the life of the object", os.handleOpens.get(), is(1));
        OSProcess other = os.getProcess(FIRST_PID);
        assertNotNull(other);
        assertThat(other.getBitness(), is(64));
    }

    @Test
    void testUpdateSeesAProcessExit() {
        FixtureOperatingSystem os = new FixtureOperatingSystem();
        OSProcess process = os.getProcess(FIRST_PID + 3);
        assertNotNull(process);
        // The cached performance data still names the process; the fresh WTS query does not
        os.wts.remove(FIRST_PID + 3);
        assertThat(process.updateAttributes(), is(false));
        assertThat(process.getState(), is(State.INVALID));
    }

    @Test
    void testThreadQueriesForEveryProcessShareOneRead() {
        FixtureOperatingSystem os = new FixtureOperatingSystem();
        for (OSProcess process : os.getProcesses()) {
            int pid = process.getProcessID();
            // Each thread's context switches are its process ID plus 0 or 1
            assertThat(process.getContextSwitches(), is(2L * pid + 1));
            assertThat(process.getThreadDetails().stream().map(OSThread::getThreadId).collect(Collectors.toList()),
                    containsInAnyOrder(pid * 10, pid * 10 + 1));
        }
        assertThat("Processes should not each read every thread", os.threadReads.get(), lessThan(PROCESSES));
    }

    @Test
    void testThreadUpdatesShareOneRead() {
        FixtureOperatingSystem os = new FixtureOperatingSystem();
        for (OSProcess process : os.getProcesses()) {
            for (OSThread thread : process.getThreadDetails()) {
                assertThat(thread.updateAttributes(), is(true));
                assertThat(thread.getName(), is("proc" + process.getProcessID() + "/" + thread.getThreadId() % 10));
                assertThat(thread.getContextSwitches(), is((long) process.getProcessID() + thread.getThreadId() % 10));
            }
        }
        assertThat("Threads should not each read every thread", os.threadReads.get(), lessThan(PROCESSES));
    }

    @Test
    void testFallbackReadsAreSharedToo() {
        // Without the registry data, the performance counter query for every process or thread is cached the same way
        FixtureOperatingSystem os = new FixtureOperatingSystem(false);
        for (OSProcess process : os.getProcesses()) {
            assertThat(process.updateAttributes(), is(true));
            assertThat(process.getContextSwitches(), is(2L * process.getProcessID() + 1));
            for (OSThread thread : process.getThreadDetails()) {
                assertThat(thread.updateAttributes(), is(true));
            }
        }
        assertThat("Updates should not each query every process", os.processReads.get(), lessThan(PROCESSES));
        assertThat("Processes and threads should not each query every thread", os.threadReads.get(),
                lessThan(PROCESSES));
    }

    @Test
    void testThreadUpdateRejectsAReusedThreadId() {
        FixtureOperatingSystem os = new FixtureOperatingSystem();
        OSProcess process = os.getProcess(FIRST_PID);
        assertNotNull(process);
        OSThread thread = process.getThreadDetails().get(0);
        int tid = thread.getThreadId();
        // The thread exits, and a thread of another process is given its ID
        os.threads.put(tid, new ThreadPerfCounterBlock("0", tid, FIRST_PID + 1, 1000L, 0L, 0L, 8, 5, 0, 0L, 999L));
        assertThat(thread.updateAttributes(), is(false));
        assertThat(thread.getState(), is(State.INVALID));
    }

    @Test
    void testCurrentThread() {
        FixtureOperatingSystem os = new FixtureOperatingSystem();
        OSThread thread = os.getCurrentThread();
        assertThat(thread.getThreadId(), is(FIRST_PID * 10 + 1));
        assertThat(thread.getOwningProcessId(), is(FIRST_PID));
        assertThat(thread.getState(), is(State.SLEEPING));
    }

    @Test
    void testChildrenAndDescendantsComeFromTheCachedData() {
        FixtureOperatingSystem os = new FixtureOperatingSystem();
        assertThat(pids(os.getChildProcesses(FIRST_PID, null, null, 0)), contains(FIRST_PID + 1));
        assertThat(pids(os.getDescendantProcesses(FIRST_PID + PROCESSES - 3, null, null, 0)),
                contains(FIRST_PID + PROCESSES - 2, FIRST_PID + PROCESSES - 1));
        assertThat(os.processReads.get(), lessThan(PROCESSES));
    }
}
