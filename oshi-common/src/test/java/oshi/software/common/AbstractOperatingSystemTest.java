/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.software.common;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.both;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.lessThanOrEqualTo;
import static org.hamcrest.Matchers.sameInstance;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;
import java.util.function.Predicate;
import java.util.function.Supplier;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

import oshi.software.os.ApplicationInfo;
import oshi.software.os.AvailableUpdates;
import oshi.software.os.FileSystem;
import oshi.software.os.InternetProtocolStats;
import oshi.software.os.NetworkParams;
import oshi.software.os.OSProcess;
import oshi.software.os.OSThread;
import oshi.software.os.OperatingSystem.OSVersionInfo;
import oshi.software.os.SoftwareUpdate;
import oshi.util.tuples.Pair;

class AbstractOperatingSystemTest {

    // The independent uptime the stub reports; 0, meaning none, outside the test that sets it
    private static final AtomicLong STUB_UPTIME = new AtomicLong();

    /**
     * Minimal stub process for testing filtering/sorting
     *
     * @param pid the process ID
     * @return a stub process
     */
    private static OSProcess stubProcess(int pid) {
        return new StubProcess(pid);
    }

    private static AbstractOperatingSystem createOS(List<OSProcess> allProcesses) {
        return createOS(allProcesses, null);
    }

    private static AbstractOperatingSystem createOS(List<OSProcess> allProcesses,
            @Nullable Supplier<List<ApplicationInfo>> installedApps) {
        return createOS(allProcesses, installedApps, null, new AtomicInteger(), false);
    }

    /**
     * @param availableUpdates   supplies the available updates, or {@code null} for the inherited default
     * @param treeQueries        counts calls to the child and descendant queries, or, when the defaults are inherited,
     *                           to {@code queryAllProcesses}
     * @param inheritTreeQueries whether the child and descendant queries are the inherited defaults rather than stubs
     *                           returning every process
     */
    private static AbstractOperatingSystem createOS(List<OSProcess> allProcesses,
            @Nullable Supplier<List<ApplicationInfo>> installedApps,
            @Nullable Supplier<AvailableUpdates> availableUpdates, AtomicInteger treeQueries,
            boolean inheritTreeQueries) {
        return new AbstractOperatingSystem() {
            @Override
            protected long queryUptime() {
                return STUB_UPTIME.get();
            }

            @Override
            protected List<ApplicationInfo> queryInstalledApps() {
                return installedApps == null ? super.queryInstalledApps() : installedApps.get();
            }

            @Override
            protected AvailableUpdates queryAvailableUpdates() {
                return availableUpdates == null ? super.queryAvailableUpdates() : availableUpdates.get();
            }

            @Override
            protected String queryManufacturer() {
                return "TestMfg";
            }

            @Override
            protected Pair<String, OSVersionInfo> queryFamilyVersionInfo() {
                return new Pair<>("TestFamily", new OSVersionInfo("1.0", "Code", "100"));
            }

            @Override
            protected int queryBitness(int jvmBitness) {
                return jvmBitness;
            }

            @Override
            protected List<OSProcess> queryAllProcesses() {
                if (inheritTreeQueries) {
                    treeQueries.incrementAndGet();
                }
                return allProcesses;
            }

            @Override
            protected List<OSProcess> queryChildProcesses(int parentPid) {
                if (inheritTreeQueries) {
                    return super.queryChildProcesses(parentPid);
                }
                treeQueries.incrementAndGet();
                return allProcesses;
            }

            @Override
            protected List<OSProcess> queryDescendantProcesses(int parentPid) {
                if (inheritTreeQueries) {
                    return super.queryDescendantProcesses(parentPid);
                }
                treeQueries.incrementAndGet();
                return allProcesses;
            }

            @Override
            public FileSystem getFileSystem() {
                throw new UnsupportedOperationException("not exercised by this test");
            }

            @Override
            public InternetProtocolStats getInternetProtocolStats() {
                throw new UnsupportedOperationException("not exercised by this test");
            }

            @Override
            public @Nullable OSProcess getProcess(int pid) {
                return allProcesses.stream().filter(p -> p.getProcessID() == pid).findFirst().orElse(null);
            }

            @Override
            public int getProcessCount() {
                return allProcesses.size();
            }

            @Override
            public int getProcessId() {
                return 1;
            }

            @Override
            public OSThread getCurrentThread() {
                throw new UnsupportedOperationException("not exercised by this test");
            }

            @Override
            public int getThreadId() {
                return 1;
            }

            @Override
            public int getThreadCount() {
                return 0;
            }

            @Override
            protected long queryBootTime() {
                return 0L;
            }

            @Override
            public NetworkParams getNetworkParams() {
                throw new UnsupportedOperationException("not exercised by this test");
            }
        };
    }

    @Test
    void testMemoizedFields() {
        AbstractOperatingSystem os = createOS(Collections.emptyList());
        assertThat(os.getManufacturer(), is("TestMfg"));
        assertThat(os.getFamily(), is("TestFamily"));
        assertThat(os.getVersionInfo().getVersion(), is("1.0"));
        assertThat(os.getBitness(), is(greaterThanOrEqualTo(32)));
        // Verify memoization returns same instances
        assertThat(os.getVersionInfo(), is(sameInstance(os.getVersionInfo())));
    }

    @Test
    void testGetProcessesNoFilterNoSortNoLimit() {
        AbstractOperatingSystem os = createOS(List.of(stubProcess(1), stubProcess(2), stubProcess(3)));
        assertThat(os.getProcesses(null, null, 0), hasSize(3));
    }

    @Test
    void testGetProcessesWithFilter() {
        AbstractOperatingSystem os = createOS(List.of(stubProcess(1), stubProcess(2), stubProcess(3)));
        Predicate<OSProcess> filter = p -> p.getProcessID() > 1;
        assertThat(os.getProcesses(filter, null, 0), hasSize(2));
    }

    @Test
    void testGetProcessesWithSortAndLimit() {
        AbstractOperatingSystem os = createOS(List.of(stubProcess(1), stubProcess(2), stubProcess(3)));
        Comparator<OSProcess> sort = Comparator.comparingInt(OSProcess::getProcessID).reversed();
        List<OSProcess> result = os.getProcesses(null, sort, 1);
        assertThat(result, hasSize(1));
        assertThat(result.get(0).getProcessID(), is(3));
    }

    @Test
    void testToString() {
        AbstractOperatingSystem os = createOS(Collections.emptyList());
        assertThat(os.toString(), containsString("TestMfg"));
        assertThat(os.toString(), containsString("TestFamily"));
    }

    @Test
    void testGetChildrenOrDescendantsImmediateOnly() {
        // Tree: 1 -> 2, 1 -> 3, 2 -> 4
        Map<Integer, Integer> parentPidMap = new HashMap<>();
        parentPidMap.put(1, 0);
        parentPidMap.put(2, 1);
        parentPidMap.put(3, 1);
        parentPidMap.put(4, 2);

        Set<Integer> children = AbstractOperatingSystem.getChildrenOrDescendants(parentPidMap, 1, false);
        assertThat(children.contains(1), is(true));
        assertThat(children.contains(2), is(true));
        assertThat(children.contains(3), is(true));
        assertThat(children.contains(4), is(false));
    }

    @Test
    void testGetChildrenOrDescendantsAllDescendants() {
        Map<Integer, Integer> parentPidMap = new HashMap<>();
        parentPidMap.put(1, 0);
        parentPidMap.put(2, 1);
        parentPidMap.put(3, 1);
        parentPidMap.put(4, 2);

        Set<Integer> descendants = AbstractOperatingSystem.getChildrenOrDescendants(parentPidMap, 1, true);
        assertThat(descendants, hasSize(4));
        assertThat(descendants, containsInAnyOrder(1, 2, 3, 4));
    }

    @Test
    void testChildAndDescendantProcessesQueryOnceAndDropEarlierStarts() {
        // Parent 1 started at 100. Process 2 started after it; process 3 before it, so its parent ID was reused.
        List<OSProcess> procs = List.of(new StubProcess(1, 100L), new StubProcess(2, 200L), new StubProcess(3, 50L));
        AtomicInteger treeQueries = new AtomicInteger();
        AbstractOperatingSystem os = createOS(procs, null, null, treeQueries, false);

        List<OSProcess> children = os.getChildProcesses(1, null, null, 0);
        assertThat(children, hasSize(1));
        assertThat(children.get(0).getProcessID(), is(2));
        assertThat("one snapshot serves both the parent's start time and the result", treeQueries.get(), is(1));

        List<OSProcess> descendants = os.getDescendantProcesses(1, null, null, 0);
        assertThat(descendants, hasSize(1));
        assertThat(descendants.get(0).getProcessID(), is(2));
        assertThat(treeQueries.get(), is(2));
    }

    @Test
    void testDefaultTreeQueriesSelectFromOneEnumeration() {
        // 1 -> 2 -> 4, 1 -> 3, and 5 unrelated, all started after 1
        List<OSProcess> procs = List.of(new StubProcess(1, 0, 100L), new StubProcess(2, 1, 200L),
                new StubProcess(3, 1, 300L), new StubProcess(4, 2, 400L), new StubProcess(5, 0, 500L));
        AtomicInteger enumerations = new AtomicInteger();
        AbstractOperatingSystem os = createOS(procs, null, null, enumerations, true);

        assertThat(os.getChildProcesses(1, null, null, 0).stream().map(OSProcess::getProcessID).toList(),
                containsInAnyOrder(2, 3));
        assertThat(enumerations.get(), is(1));
        assertThat(os.getDescendantProcesses(1, null, null, 0).stream().map(OSProcess::getProcessID).toList(),
                containsInAnyOrder(2, 3, 4));
        assertThat(enumerations.get(), is(2));
        assertThat(os.getChildProcesses(4, null, null, 0), is(empty()));
    }

    /** Minimal stub for process filtering/sorting tests. Package-private so other tests could reuse. */
    @Test
    void testResolveBootTimeUsesReportedValue() {
        AtomicInteger oldestQueries = new AtomicInteger();
        LongSupplier oldest = () -> {
            oldestQueries.incrementAndGet();
            return 500L;
        };
        assertThat(AbstractOperatingSystem.resolveBootTime(900L, 50L, oldest, 1000L), is(900L));
        assertThat(AbstractOperatingSystem.resolveBootTime(1000L, 0L, oldest, 1000L), is(1000L));
        // The process list is expensive, and only read when nothing better is available
        assertThat(oldestQueries.get(), is(0));
    }

    @Test
    void testResolveBootTimeSubstitutes() {
        LongSupplier noProcess = () -> 0L;
        // An unreadable, future or pre-epoch boot time falls back to the uptime
        assertThat(AbstractOperatingSystem.resolveBootTime(0L, 100L, noProcess, 1000L), is(900L));
        assertThat(AbstractOperatingSystem.resolveBootTime(2000L, 100L, noProcess, 1000L), is(900L));
        assertThat(AbstractOperatingSystem.resolveBootTime(-500L, 100L, noProcess, 1000L), is(900L));
        // Then to the oldest process
        assertThat(AbstractOperatingSystem.resolveBootTime(0L, 0L, () -> 400L, 1000L), is(400L));
        assertThat(AbstractOperatingSystem.resolveBootTime(0L, 1000L, () -> 400L, 1000L), is(400L));
        // And finally to unknown, never to the current time
        assertThat(AbstractOperatingSystem.resolveBootTime(0L, 0L, noProcess, 1000L), is(0L));
        assertThat(AbstractOperatingSystem.resolveBootTime(0L, 0L, () -> 2000L, 1000L), is(0L));
    }

    @Test
    void testBootTimeIsStickyAndFallsBackToOldestProcess() {
        List<OSProcess> procs = new ArrayList<>();
        procs.add(new StubProcess(1, 5_000_000L));
        procs.add(new StubProcess(2, 3_000_999L));
        procs.add(new StubProcess(3, 0L));
        AbstractOperatingSystem os = createOS(procs);
        assertThat(os.getSystemBootTime(), is(3000L));
        procs.add(new StubProcess(4, 1_000_000L));
        assertThat(os.getSystemBootTime(), is(3000L));
        long before = System.currentTimeMillis() / 1000L - 3000L;
        long uptime = os.getSystemUptime();
        assertThat(uptime, is(
                both(greaterThanOrEqualTo(before)).and(lessThanOrEqualTo(System.currentTimeMillis() / 1000L - 3000L))));
    }

    @Test
    void testOldestProcessSkipsStartsWithinTheLastSecond() {
        // What an implementation reports when it cannot read a start time
        long now = System.currentTimeMillis();
        AbstractOperatingSystem os = createOS(List.of(new StubProcess(1, now - 1L), new StubProcess(2, now + 5000L)));
        assertThat(os.getSystemBootTime(), is(0L));
    }

    @Test
    void testUptimeFromKernelBootTime() {
        long now = System.currentTimeMillis() / 1000L;
        assertThat(AbstractOperatingSystem.uptimeFromKernelBootTime(now - 100L),
                is(both(greaterThanOrEqualTo(100L)).and(lessThanOrEqualTo(101L))));
        assertThat(AbstractOperatingSystem.uptimeFromKernelBootTime(0L), is(0L));
        assertThat(AbstractOperatingSystem.uptimeFromKernelBootTime(-1_900_000_000L), is(0L));
        assertThat(AbstractOperatingSystem.uptimeFromKernelBootTime(now + 3600L), is(0L));
    }

    @Test
    void testFailedIndependentUptimeIsNotReplacedByTheWallClock() {
        // A boot time whose wall-clock uptime is far above the counter's
        AbstractOperatingSystem os = createOS(List.of(new StubProcess(1, 1_000_000L)));
        try {
            STUB_UPTIME.set(100L);
            assertThat(os.getSystemUptime(), is(100L));
            STUB_UPTIME.set(0L);
            long uptime = os.getSystemUptime();
            assertThat(uptime, is(both(greaterThanOrEqualTo(100L)).and(lessThanOrEqualTo(101L))));
        } finally {
            STUB_UPTIME.set(0L);
        }
    }

    @Test
    void testUptimeFloorChoosesTheSourceUnderItsLock() {
        AbstractOperatingSystem.UptimeFloor floor = new AbstractOperatingSystem.UptimeFloor();
        // Until the independent source answers, the boot-time form is used
        assertThat(floor.next(0L, () -> 50L), is(50L));
        assertThat(floor.next(100L, () -> {
            throw new AssertionError("not consulted when the independent source answers");
        }), is(100L));
        // After it has answered once, a failed read never consults the boot-time form, even from another thread
        LongSupplier forbidden = () -> {
            throw new AssertionError("a failed independent read must not fall back to the wall clock");
        };
        Thread[] threads = new Thread[4];
        long[] results = new long[threads.length];
        for (int i = 0; i < threads.length; i++) {
            int n = i;
            threads[i] = new Thread(() -> results[n] = floor.next(0L, forbidden));
            threads[i].start();
        }
        for (Thread t : threads) {
            assertDoesNotThrow(() -> t.join());
        }
        for (long result : results) {
            assertThat(result, is(both(greaterThanOrEqualTo(100L)).and(lessThanOrEqualTo(101L))));
        }
    }

    @Test
    void testUptimeFloorSerializesAFallbackAndASuccess() throws InterruptedException {
        AbstractOperatingSystem.UptimeFloor floor = new AbstractOperatingSystem.UptimeFloor();
        CountDownLatch inFallback = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        long[] results = new long[2];
        // A failed read takes the fallback and holds the monitor inside it
        Thread failed = new Thread(() -> results[0] = floor.next(0L, () -> {
            inFallback.countDown();
            assertDoesNotThrow(() -> release.await());
            return 50L;
        }));
        failed.setDaemon(true);
        // A successful read cannot interleave: it waits for the monitor
        Thread succeeded = new Thread(() -> results[1] = floor.next(100L, () -> {
            throw new AssertionError("not consulted when the independent source answers");
        }));
        succeeded.setDaemon(true);
        try {
            failed.start();
            assertThat(inFallback.await(10, TimeUnit.SECONDS), is(true));
            succeeded.start();
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
            while (succeeded.getState() != Thread.State.BLOCKED && System.nanoTime() < deadline) {
                Thread.yield();
            }
            assertThat(succeeded.getState(), is(Thread.State.BLOCKED));
        } finally {
            // Released on every path, so a failed assertion cannot leave a worker waiting
            release.countDown();
        }
        failed.join(TimeUnit.SECONDS.toMillis(10));
        succeeded.join(TimeUnit.SECONDS.toMillis(10));
        assertThat(results[0], is(50L));
        assertThat(results[1], is(100L));
        // The success is recorded, so a later failure continues the floor without the fallback
        assertThat(floor.next(0L, () -> {
            throw new AssertionError("a failed read after a success must not fall back to the wall clock");
        }), is(both(greaterThanOrEqualTo(100L)).and(lessThanOrEqualTo(101L))));
    }

    @Test
    void testUnknownBootTimeGivesZeroUptime() {
        AbstractOperatingSystem os = createOS(Collections.emptyList());
        assertThat(os.getSystemBootTime(), is(0L));
        assertThat(os.getSystemUptime(), is(0L));
    }

    @Test
    void testUptimeFloor() {
        long second = 1_000_000_000L;
        AbstractOperatingSystem.UptimeFloor floor = new AbstractOperatingSystem.UptimeFloor();
        // Nothing known yet
        assertThat(floor.next(0L, 0L), is(0L));
        // A source value is reported as is
        assertThat(floor.next(100L, 10 * second), is(100L));
        assertThat(floor.next(105L, 15 * second), is(105L));
        // The clock is set back an hour: the uptime goes on from the last value by the elapsed time
        assertThat(floor.next(105L - 3600L, 17 * second), is(107L));
        // Polls closer together than a second still advance
        long ticks = 17 * second;
        for (int i = 0; i < 4; i++) {
            ticks += second / 2;
            floor.next(107L - 3600L, ticks);
        }
        assertThat(floor.next(107L - 3600L, ticks), is(109L));
        // A source that cannot be read, or reads lower, never lowers the value
        assertThat(floor.next(0L, ticks), is(109L));
        // A higher source value takes over again
        assertThat(floor.next(500L, ticks + second), is(500L));
        assertThat(floor.next(500L, ticks + 2 * second), is(501L));
    }

    static class StubProcess implements OSProcess {
        private final int pid;
        private final int ppid;
        private final long startTime;

        StubProcess(int pid) {
            this(pid, 0L);
        }

        StubProcess(int pid, long startTime) {
            this(pid, 0, startTime);
        }

        StubProcess(int pid, int ppid, long startTime) {
            this.pid = pid;
            this.ppid = ppid;
            this.startTime = startTime;
        }

        @Override
        public int getProcessID() {
            return pid;
        }

        @Override
        public int getParentProcessID() {
            return ppid;
        }

        @Override
        public String getName() {
            return "stub";
        }

        @Override
        public String getPath() {
            return "";
        }

        @Override
        public String getCommandLine() {
            return "";
        }

        @Override
        public List<String> getArguments() {
            return Collections.emptyList();
        }

        @Override
        public Map<String, String> getEnvironmentVariables() {
            return Collections.emptyMap();
        }

        @Override
        public String getCurrentWorkingDirectory() {
            return "";
        }

        @Override
        public String getUser() {
            return "";
        }

        @Override
        public String getUserID() {
            return "";
        }

        @Override
        public String getGroup() {
            return "";
        }

        @Override
        public String getGroupID() {
            return "";
        }

        @Override
        public State getState() {
            return State.RUNNING;
        }

        @Override
        public int getThreadCount() {
            return 0;
        }

        @Override
        public int getPriority() {
            return 0;
        }

        @Override
        public long getVirtualSize() {
            return 0;
        }

        @Override
        public long getResidentMemory() {
            return 0;
        }

        @Override
        public long getKernelTime() {
            return 0;
        }

        @Override
        public long getUserTime() {
            return 0;
        }

        @Override
        public long getUpTime() {
            return 0;
        }

        @Override
        public long getStartTime() {
            return startTime;
        }

        @Override
        public long getBytesRead() {
            return 0;
        }

        @Override
        public long getBytesWritten() {
            return 0;
        }

        @Override
        public long getOpenFiles() {
            return 0;
        }

        @Override
        public long getSoftOpenFileLimit() {
            return 0;
        }

        @Override
        public long getHardOpenFileLimit() {
            return 0;
        }

        @Override
        public double getProcessCpuLoadCumulative() {
            return 0;
        }

        @Override
        public double getProcessCpuLoadBetweenTicks(@Nullable OSProcess proc) {
            return 0;
        }

        @Override
        public int getBitness() {
            return 64;
        }

        @Override
        public long getAffinityMask() {
            return 0;
        }

        @Override
        public boolean updateAttributes() {
            return false;
        }

        @Override
        public List<OSThread> getThreadDetails() {
            return Collections.emptyList();
        }
    }

    @Test
    void testInstalledApplicationsDefaultEmpty() {
        assertThat(createOS(Collections.emptyList()).getInstalledApplications(), is(empty()));
    }

    @Test
    void testInstalledApplicationsCachedAndUnmodifiable() {
        AtomicInteger queries = new AtomicInteger();
        AbstractOperatingSystem os = createOS(Collections.emptyList(), () -> {
            queries.incrementAndGet();
            // A platform's query returns a list it built, which callers must not be able to change
            return new ArrayList<>(List.of(new ApplicationInfo("pkg", "1.0", "vendor", 0L, null)));
        });
        List<ApplicationInfo> apps = os.getInstalledApplications();
        assertThat(apps, hasSize(1));
        assertThrows(UnsupportedOperationException.class, apps::clear);
        assertThat(os.getInstalledApplications(), sameInstance(apps));
        assertThat(queries.get(), is(1));
    }

    @Test
    void testAvailableUpdatesDefaultNone() {
        AvailableUpdates updates = createOS(Collections.emptyList()).getAvailableUpdates();
        assertThat(updates, sameInstance(AvailableUpdates.NONE));
        assertThat(updates.getLastChecked(), is(0L));
        assertThat(updates.getUpdates(), is(empty()));
    }

    @Test
    void testAvailableUpdatesCachedAndUnmodifiable() {
        AtomicInteger queries = new AtomicInteger();
        AbstractOperatingSystem os = createOS(Collections.emptyList(), null, () -> {
            queries.incrementAndGet();
            return new AvailableUpdates(1_700_000_000_000L, new ArrayList<>(
                    List.of(new SoftwareUpdate("pkg", "1.0", "1.1", SoftwareUpdate.Classification.SECURITY, null))));
        }, new AtomicInteger(), false);
        AvailableUpdates updates = os.getAvailableUpdates();
        assertThat(updates.getLastChecked(), is(1_700_000_000_000L));
        assertThat(updates.getUpdates(), hasSize(1));
        assertThrows(UnsupportedOperationException.class, updates.getUpdates()::clear);
        assertThrows(UnsupportedOperationException.class,
                () -> updates.getUpdates().get(0).getAdditionalInfo().put("k", "v"));
        assertThat(os.getAvailableUpdates(), sameInstance(updates));
        assertThat(queries.get(), is(1));
    }
}
