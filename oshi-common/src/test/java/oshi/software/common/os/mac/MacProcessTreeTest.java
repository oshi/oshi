/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.software.common.os.mac;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.is;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

import oshi.driver.common.mac.ThreadInfoTest;
import oshi.software.os.FileSystem;
import oshi.software.os.InternetProtocolStats;
import oshi.software.os.NetworkParams;
import oshi.software.os.OSProcess;
import oshi.software.os.OSProcess.State;
import oshi.software.os.OSSession;
import oshi.software.os.OSThread;
import oshi.util.tuples.Pair;

/**
 * Tests the process listing and lazy lookups that the JNA and FFM backends share, from fixture data, so this runs on
 * any platform.
 */
class MacProcessTreeTest {

    private static final int PROC_ALL_PIDS = 1;
    private static final int PROC_PPID_ONLY = 6;

    /**
     * A system whose processes are given as a map of process ID to parent process ID.
     */
    private static final class FixtureOperatingSystem extends MacOperatingSystem {
        private final Map<Integer, Integer> parents = new TreeMap<>();
        // The parent that started a process, where it differs from the current parent, as for a process a debugger
        // traces: the kernel's child listing matches either
        private final Map<Integer, Integer> originalParents = new TreeMap<>();
        private final AtomicInteger allListings = new AtomicInteger();
        private final AtomicInteger childListings = new AtomicInteger();
        private final AtomicInteger nameLookups = new AtomicInteger();
        private int processorSetThreads = -1;
        private int processThreadSum;

        private FixtureOperatingSystem process(int pid, int parent) {
            parents.put(pid, parent);
            return this;
        }

        @Override
        protected int[] queryPids(int type, int typeinfo) {
            if (type == PROC_ALL_PIDS) {
                allListings.incrementAndGet();
                return parents.keySet().stream().mapToInt(Integer::intValue).toArray();
            }
            assertThat(type, is(PROC_PPID_ONLY));
            childListings.incrementAndGet();
            return parents.entrySet().stream().filter(
                    e -> e.getValue() == typeinfo || originalParents.getOrDefault(e.getKey(), e.getValue()) == typeinfo)
                    .mapToInt(Map.Entry::getKey).toArray();
        }

        @Override
        public @Nullable OSProcess getProcess(int pid) {
            Integer parent = parents.get(pid);
            return parent == null ? null : new FixtureProcess(pid, parent, this);
        }

        @Override
        protected String querySysctl(String name, String def) {
            return def;
        }

        @Override
        protected int queryProcessorSetThreadCount() {
            return processorSetThreads;
        }

        @Override
        protected int sumProcessThreadCounts() {
            return processThreadSum;
        }

        @Override
        protected List<OSSession> queryWhoSessions() {
            return Collections.emptyList();
        }

        @Override
        protected int queryBitness(int jvmBitness) {
            return 64;
        }

        @Override
        public int getProcessId() {
            return 1;
        }

        @Override
        public int getThreadId() {
            return 0;
        }

        @Override
        protected long queryBootTime() {
            return 0L;
        }

        @Override
        protected long queryKernBoottimeSeconds() {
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

    private static final class FixtureProcess extends MacOSProcess {
        private final FixtureOperatingSystem fixture;

        private void setIds(String uid, String gid) {
            this.userID = uid;
            this.groupID = gid;
        }

        private FixtureProcess(int pid, int parent, FixtureOperatingSystem os) {
            super(pid, 26, 0, os);
            this.fixture = os;
            this.parentProcessID = parent;
            // A child starts after its parent
            this.startTime = pid;
            this.state = State.RUNNING;
            this.userID = "501";
            this.groupID = "4242";
        }

        @Override
        public boolean updateAttributes() {
            return true;
        }

        @Override
        public long getSoftOpenFileLimit() {
            return -1L;
        }

        @Override
        public long getHardOpenFileLimit() {
            return -1L;
        }

        @Override
        protected Pair<List<String>, Map<String, String>> queryArgsAndEnvironment() {
            return new Pair<>(Collections.emptyList(), Collections.emptyMap());
        }

        @Override
        protected int queryLogicalProcessorCount() {
            return 1;
        }

        @Override
        protected String queryUserName(int uid) {
            fixture.nameLookups.incrementAndGet();
            return uid == 501 ? "fixture" : uid == 0 ? "root" : "";
        }

        @Override
        protected String queryGroupName(int gid) {
            fixture.nameLookups.incrementAndGet();
            return "";
        }

        @Override
        protected String queryCurrentWorkingDirectory() {
            return "/fixture/" + getProcessID();
        }

        @Override
        protected List<byte @Nullable []> queryThreadInfos() {
            // Two threads: one running with 3 s of user and 1 s of system time, one waiting
            return Arrays.asList(ThreadInfoTest.threadInfo(3_000_000_000L, 1_000_000_000L, 500, 1, 47), null,
                    ThreadInfoTest.threadInfo(0L, 2_000_000L, 0, 3, 31));
        }
    }

    /**
     * Processes 1 to 6: 1 is the parent of 2 and 3, 2 of 4, and 4 of 5; 6 belongs to another tree.
     */
    private static FixtureOperatingSystem smallSystem() {
        return new FixtureOperatingSystem().process(1, 0).process(2, 1).process(3, 1).process(4, 2).process(5, 4)
                .process(6, 0);
    }

    private static List<Integer> pids(List<OSProcess> processes) {
        return processes.stream().map(OSProcess::getProcessID).sorted().collect(Collectors.toList());
    }

    @Test
    void testAllProcesses() {
        FixtureOperatingSystem os = smallSystem();
        assertThat(pids(os.getProcesses()), contains(1, 2, 3, 4, 5, 6));
        assertThat(os.getProcessCount(), is(6));
    }

    @Test
    void testThreadCountPrefersTheProcessorSetCount() {
        FixtureOperatingSystem os = smallSystem();
        // The per-process sum misses other users' processes, so the system-wide count is larger and wins
        os.processorSetThreads = 5374;
        os.processThreadSum = 3563;
        assertThat(os.getThreadCount(), is(5374));
        // When the processor set cannot be read, the sum is the fallback
        os.processorSetThreads = -1;
        assertThat(os.getThreadCount(), is(3563));
    }

    @Test
    void testChildrenAreListedWithoutListingEveryProcess() {
        FixtureOperatingSystem os = smallSystem();
        assertThat(pids(os.getChildProcesses(1, null, null, 0)), contains(2, 3));
        assertThat(pids(os.getChildProcesses(5, null, null, 0)), is(empty()));
        assertThat(pids(os.getChildProcesses(99, null, null, 0)), is(empty()));
        assertThat(os.allListings.get(), is(0));
        assertThat("Each query lists the children of its one parent", os.childListings.get(), is(3));
    }

    @Test
    void testDescendantsOfASmallTreeAreListedWithoutListingEveryProcess() {
        FixtureOperatingSystem os = smallSystem();
        assertThat(pids(os.getDescendantProcesses(1, null, null, 0)), contains(2, 3, 4, 5));
        assertThat(pids(os.getDescendantProcesses(4, null, null, 0)), contains(5));
        assertThat(os.allListings.get(), is(0));
    }

    @Test
    void testDescendantsOfALargeTreeListEveryProcessOnce() {
        // A chain of 200 processes, each the parent of the next, would take 200 listings of children
        FixtureOperatingSystem os = new FixtureOperatingSystem();
        for (int pid = 1; pid <= 200; pid++) {
            os.process(pid, pid - 1);
        }
        os.process(500, 0);
        List<Integer> descendants = pids(os.getDescendantProcesses(1, null, null, 0));
        assertThat(descendants.size(), is(199));
        assertThat(descendants.get(0), is(2));
        assertThat(descendants.get(198), is(200));
        assertThat("A large tree should fall back to one listing of every process", os.allListings.get(), is(1));
        assertThat(os.childListings.get(), is(64));
    }

    @Test
    void testTracedProcessIsNotListedUnderTheParentThatStartedIt() {
        // Process 7 was started by 1 and is now traced by 6, which its parent ID names
        FixtureOperatingSystem os = smallSystem().process(7, 6);
        os.originalParents.put(7, 1);
        assertThat(pids(os.getChildProcesses(1, null, null, 0)), contains(2, 3));
        assertThat(pids(os.getDescendantProcesses(1, null, null, 0)), contains(2, 3, 4, 5));
        // It is the child of the process that traces it
        assertThat(pids(os.getChildProcesses(6, null, null, 0)), contains(7));
        assertThat(pids(os.getDescendantProcesses(6, null, null, 0)), contains(7));
    }

    @Test
    void testThreadsComeFromTheKernelListing() {
        OSProcess process = smallSystem().getProcess(2);
        assertNotNull(process);
        List<OSThread> threads = process.getThreadDetails();
        // The unreadable second thread keeps its index, so the third is still numbered 2
        assertThat(threads.stream().map(OSThread::getThreadId).sorted().collect(Collectors.toList()), contains(0, 2));
        OSThread first = threads.stream().filter(t -> t.getThreadId() == 0).findFirst().orElse(null);
        assertNotNull(first);
        assertThat(first.getUserTime(), is(3_000L));
        assertThat(first.getKernelTime(), is(1_000L));
        assertThat(first.getState(), is(State.RUNNING));
        assertThat(first.getPriority(), is(47));
        assertThat(first.getOwningProcessId(), is(2));
    }

    @Test
    void testNamesFollowAChangeOfId() {
        FixtureOperatingSystem os = smallSystem();
        OSProcess process = os.getProcess(2);
        assertNotNull(process);
        assertThat(process.getUser(), is("fixture"));
        // A refresh finds the process running as another user, as after setuid
        ((FixtureProcess) process).setIds("0", "0");
        assertThat(process.getUser(), is("root"));
        assertThat(process.getGroup(), is("0"));
    }

    @Test
    void testNamesAreLookedUpWhenAskedFor() {
        FixtureOperatingSystem os = smallSystem();
        List<OSProcess> processes = os.getProcesses();
        assertThat("Listing processes should look up no names", os.nameLookups.get(), is(0));
        OSProcess process = processes.get(0);
        assertNotNull(process);
        assertThat(process.getUserID(), is("501"));
        assertThat(process.getUser(), is("fixture"));
        assertThat(process.getUser(), is("fixture"));
        assertThat("A user with no name reports its ID", process.getGroup(), is("4242"));
        assertThat(process.getGroup(), is("4242"));
        assertThat("Each name should be looked up once", os.nameLookups.get(), is(2));
        assertThat(process.getCurrentWorkingDirectory(), is("/fixture/" + process.getProcessID()));
    }
}
