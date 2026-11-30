/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.driver.common.mac;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import org.junit.jupiter.api.Test;

import oshi.driver.common.mac.ThreadInfo.ThreadStats;
import oshi.software.os.OSProcess.State;

public class ThreadInfoTest {

    @Test
    void testThreadStatsStateSleeping() {
        ThreadStats ts = new ThreadStats(0, 1.0, 'S', 100L, 200L, 31);
        assertThat(ts.getState(), is(State.SLEEPING));
        // Also test 'I' (idle/sleeping)
        ThreadStats ti = new ThreadStats(1, 0.5, 'I', 50L, 100L, 20);
        assertThat(ti.getState(), is(State.SLEEPING));
    }

    @Test
    void testThreadStatsStateRunning() {
        ThreadStats ts = new ThreadStats(0, 50.0, 'R', 1000L, 2000L, 31);
        assertThat(ts.getState(), is(State.RUNNING));
    }

    @Test
    void testThreadStatsStateWaiting() {
        ThreadStats ts = new ThreadStats(0, 0.1, 'U', 10L, 20L, 15);
        assertThat(ts.getState(), is(State.WAITING));
    }

    @Test
    void testThreadStatsStateZombie() {
        ThreadStats ts = new ThreadStats(0, 0.0, 'Z', 0L, 0L, 0);
        assertThat(ts.getState(), is(State.ZOMBIE));
    }

    @Test
    void testThreadStatsStateStopped() {
        ThreadStats ts = new ThreadStats(0, 0.0, 'T', 500L, 1000L, 10);
        assertThat(ts.getState(), is(State.STOPPED));
    }

    @Test
    void testThreadStatsStateOther() {
        ThreadStats ts = new ThreadStats(0, 0.0, 'X', 0L, 0L, 0);
        assertThat(ts.getState(), is(State.OTHER));
    }

    @Test
    void testThreadStatsAccessors() {
        ThreadStats ts = new ThreadStats(5, 25.0, 'R', 3000L, 7000L, 47);
        assertThat(ts.getThreadId(), is(5));
        assertThat(ts.getUserTime(), is(7000L));
        assertThat(ts.getSystemTime(), is(3000L));
        assertThat(ts.getPriority(), is(47));
        // upTime = (user+system) / (cpu/100 + 0.0005) = 10000 / 0.2505 ≈ 39920
        assertThat(ts.getUpTime(), is((long) ((7000L + 3000L) / (25.0 / 100d + 0.0005))));
    }

    /**
     * Builds a {@code struct proc_threadinfo} as {@code PROC_PIDTHREADINFO} returns it.
     *
     * @param userNanos   user time in nanoseconds
     * @param systemNanos system time in nanoseconds
     * @param cpuUsage    CPU usage, where 1000 is one CPU
     * @param runState    the {@code TH_STATE_*} run state
     * @param curpri      the current priority
     * @return the structure, in native byte order
     */
    public static byte[] threadInfo(long userNanos, long systemNanos, int cpuUsage, int runState, int curpri) {
        return threadInfo(userNanos, systemNanos, cpuUsage, 1, runState, curpri);
    }

    /**
     * Builds a {@code struct proc_threadinfo} with a given scheduling policy; its base priority is ten below the
     * current priority.
     *
     * @param userNanos   user time in nanoseconds
     * @param systemNanos system time in nanoseconds
     * @param cpuUsage    CPU usage, where 1000 is one CPU
     * @param policy      the {@code POLICY_*} scheduling policy
     * @param runState    the {@code TH_STATE_*} run state
     * @param curpri      the current priority
     * @return the structure, in native byte order
     */
    public static byte[] threadInfo(long userNanos, long systemNanos, int cpuUsage, int policy, int runState,
            int curpri) {
        ByteBuffer buf = ByteBuffer.allocate(ThreadInfo.PROC_THREADINFO_SIZE).order(ByteOrder.nativeOrder());
        buf.putInt(20, policy);
        buf.putLong(0, userNanos);
        buf.putLong(8, systemNanos);
        buf.putInt(16, cpuUsage);
        buf.putInt(24, runState);
        buf.putInt(36, curpri);
        // pth_priority, the base priority
        buf.putInt(40, curpri - 10);
        buf.put(48, (byte) 'x');
        return buf.array();
    }

    @Test
    void testParseThreadInfos() {
        List<ThreadStats> threads = ThreadInfo
                .parseThreadInfos(Arrays.asList(threadInfo(3_000_000_000L, 1_000_000_000L, 1000, 1, 47),
                        threadInfo(5_000_000L, 0L, 0, 2, 31), threadInfo(0L, 0L, 0, 3, 31),
                        threadInfo(0L, 0L, 0, 4, 31), threadInfo(0L, 0L, 0, 5, 31), threadInfo(0L, 0L, 0, 9, 31)));
        assertThat(threads.size(), is(6));
        ThreadStats first = threads.get(0);
        assertThat(first.getThreadId(), is(0));
        assertThat(first.getUserTime(), is(3_000L));
        assertThat(first.getSystemTime(), is(1_000L));
        assertThat(first.getPriority(), is(47));
        assertThat(first.getState(), is(State.RUNNING));
        // One full CPU for 4 s of CPU time means it has been up about 4 s
        assertThat(first.getUpTime() / 100, is(39L));
        assertThat(threads.get(1).getUserTime(), is(5L));
        assertThat(threads.get(1).getState(), is(State.STOPPED));
        assertThat(threads.get(2).getState(), is(State.SLEEPING));
        assertThat(threads.get(3).getState(), is(State.WAITING));
        // ps prints a halted thread as H, which is no state OSHI names
        assertThat(threads.get(4).getState(), is(State.OTHER));
        assertThat(threads.get(5).getState(), is(State.OTHER));
    }

    @Test
    void testParseThreadInfosReportsThePriorityPsDoes() {
        // A timeshare thread reports its current priority; round-robin and FIFO threads their base priority
        List<ThreadStats> threads = ThreadInfo.parseThreadInfos(Arrays.asList(threadInfo(0L, 0L, 0, 1, 3, 47),
                threadInfo(0L, 0L, 0, 2, 3, 47), threadInfo(0L, 0L, 0, 4, 3, 47)));
        assertThat(threads.get(0).getPriority(), is(47));
        assertThat(threads.get(1).getPriority(), is(37));
        assertThat(threads.get(2).getPriority(), is(37));
    }

    @Test
    void testHandlesAreDistinct() {
        assertThat(ThreadInfo.handlesAreDistinct(new long[] { 8534647392L, 6103347424L }), is(true));
        assertThat(ThreadInfo.handlesAreDistinct(new long[0]), is(true));
        assertThat("A thread without thread-local storage has handle zero",
                ThreadInfo.handlesAreDistinct(new long[] { 8534647392L, 0L }), is(false));
        assertThat("Two threads sharing a handle would both read the first",
                ThreadInfo.handlesAreDistinct(new long[] { 0L, 0L }), is(false));
        assertThat(ThreadInfo.handlesAreDistinct(new long[] { 7L, 9L, 7L }), is(false));
    }

    @Test
    void testParseThreadInfosSkipsUnreadableThreadsButKeepsTheirIndex() {
        List<ThreadStats> threads = ThreadInfo.parseThreadInfos(
                Arrays.asList(null, new byte[ThreadInfo.PROC_THREADINFO_SIZE - 1], threadInfo(0L, 0L, 0, 3, 31)));
        assertThat(threads.size(), is(1));
        assertThat(threads.get(0).getThreadId(), is(2));
        assertThat(ThreadInfo.parseThreadInfos(Collections.emptyList()).isEmpty(), is(true));
    }
}
