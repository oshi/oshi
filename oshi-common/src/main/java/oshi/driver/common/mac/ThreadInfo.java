/*
 * Copyright 2020-2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.driver.common.mac;

import static oshi.software.os.OSProcess.State.OTHER;
import static oshi.software.os.OSProcess.State.RUNNING;
import static oshi.software.os.OSProcess.State.SLEEPING;
import static oshi.software.os.OSProcess.State.STOPPED;
import static oshi.software.os.OSProcess.State.WAITING;
import static oshi.software.os.OSProcess.State.ZOMBIE;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.jspecify.annotations.Nullable;

import oshi.annotation.concurrent.Immutable;
import oshi.annotation.concurrent.ThreadSafe;
import oshi.software.os.OSProcess.State;
import oshi.util.ExecutingCommand;
import oshi.util.ParseUtil;

/**
 * Utility to query threads for a process
 */
@ThreadSafe
public final class ThreadInfo {

    private static final Pattern PS_M = Pattern.compile(
            "\\D+(\\d+).+(\\d+\\.\\d)\\s+(\\w)\\s+(\\d+)\\D+(\\d+:\\d{2}\\.\\d{2})\\s+(\\d+:\\d{2}\\.\\d{2}).+");

    private ThreadInfo() {
    }

    /** The size in bytes of {@code struct proc_threadinfo}, which {@code PROC_PIDTHREADINFO} fills. */
    public static final int PROC_THREADINFO_SIZE = 112;

    // struct proc_threadinfo: uint64_t pth_user_time and pth_system_time in nanoseconds, then int32_t pth_cpu_usage,
    // pth_policy, pth_run_state, pth_flags, pth_sleep_time, pth_curpri, pth_priority, pth_maxpriority, then the name
    private static final int OFF_USER_TIME = 0;
    private static final int OFF_SYSTEM_TIME = 8;
    private static final int OFF_CPU_USAGE = 16;
    private static final int OFF_POLICY = 20;
    private static final int OFF_RUN_STATE = 24;
    private static final int OFF_CURPRI = 36;
    private static final int OFF_PRIORITY = 40;
    // Scheduling policies; ps reports the current priority of a timeshare thread and the base priority of the others
    private static final int POLICY_TIMESHARE = 1;
    // pth_cpu_usage is scaled so that 1000 is one CPU, which ps prints as 100%
    private static final double TH_USAGE_SCALE = 1000d;

    /**
     * Parses the {@code struct proc_threadinfo} of each thread of a process, as {@code PROC_PIDTHREADINFO} returns them
     * for the handles {@code PROC_PIDLISTTHREADS} lists. Each thread's ID is its index in that listing, as
     * {@link #queryTaskThreads(int)} numbers the threads {@code ps} prints in the same order.
     *
     * @param threadInfos the structures, in native byte order, in listing order; one that is null or short is skipped
     *                    but still takes its index
     * @return the thread statistics
     */
    public static List<ThreadStats> parseThreadInfos(List<byte @Nullable []> threadInfos) {
        List<ThreadStats> taskThreads = new ArrayList<>(threadInfos.size());
        for (int tid = 0; tid < threadInfos.size(); tid++) {
            byte[] info = threadInfos.get(tid);
            if (info == null || info.length < PROC_THREADINFO_SIZE) {
                continue;
            }
            ByteBuffer buf = ByteBuffer.wrap(info).order(ByteOrder.nativeOrder());
            taskThreads.add(new ThreadStats(tid, buf.getInt(OFF_CPU_USAGE) * 100d / TH_USAGE_SCALE,
                    stateChar(buf.getInt(OFF_RUN_STATE)), buf.getLong(OFF_SYSTEM_TIME) / 1_000_000L,
                    buf.getLong(OFF_USER_TIME) / 1_000_000L,
                    buf.getInt(OFF_POLICY) == POLICY_TIMESHARE ? buf.getInt(OFF_CURPRI) : buf.getInt(OFF_PRIORITY)));
        }
        return taskThreads;
    }

    /**
     * Tests whether the thread handles {@code PROC_PIDLISTTHREADS} returned can each name one thread. A handle is the
     * thread's {@code cthread_self} value, which is zero until the thread sets up its thread-local storage, and
     * {@code PROC_PIDTHREADINFO} reads the first thread holding a value, so a zero or repeated handle would read one
     * thread for another.
     *
     * @param handles the handles
     * @return true if every handle is nonzero and distinct
     */
    public static boolean handlesAreDistinct(long[] handles) {
        Set<Long> seen = new HashSet<>();
        for (long handle : handles) {
            if (handle == 0L || !seen.add(handle)) {
                return false;
            }
        }
        return true;
    }

    /**
     * Maps a thread's {@code pth_run_state} to the state letter {@code ps} prints for it.
     */
    private static char stateChar(int runState) {
        switch (runState) {
            case 1: // TH_STATE_RUNNING
                return 'R';
            case 2: // TH_STATE_STOPPED
                return 'T';
            case 3: // TH_STATE_WAITING
                return 'S';
            case 4: // TH_STATE_UNINTERRUPTIBLE
                return 'U';
            case 5: // TH_STATE_HALTED
                return 'H';
            default:
                return '?';
        }
    }

    /**
     * Queries thread statistics for a process.
     *
     * @param pid the process ID
     * @return a list of thread statistics
     */
    public static List<ThreadStats> queryTaskThreads(int pid) {
        String pidStr = " " + pid + " ";
        List<ThreadStats> taskThreads = new ArrayList<>();
        // The fallback when the threads cannot be read natively. The M switch lists every thread on the system,
        // with no way to filter by process.
        List<String> psThread = ExecutingCommand.runNative("ps -awwxM").stream().filter(s -> s.contains(pidStr))
                .collect(Collectors.toList());
        int tid = 0;
        for (String thread : psThread) {
            Matcher m = PS_M.matcher(thread);
            if (m.matches() && pid == ParseUtil.parseIntOrDefault(m.group(1), -1)) {
                double cpu = ParseUtil.parseDoubleOrDefault(m.group(2), 0d);
                char state = m.group(3).charAt(0);
                int pri = ParseUtil.parseIntOrDefault(m.group(4), 0);
                long sTime = ParseUtil.parseDHMSOrDefault(m.group(5), 0L);
                long uTime = ParseUtil.parseDHMSOrDefault(m.group(6), 0L);
                taskThreads.add(new ThreadStats(tid++, cpu, state, sTime, uTime, pri));
            }
        }
        return taskThreads;
    }

    /**
     * Class to encapsulate mach thread info
     */
    @Immutable
    public static class ThreadStats {
        private final int threadId;
        private final long userTime;
        private final long systemTime;
        private final long upTime;
        private final State state;
        private final int priority;

        /**
         * Creates a ThreadStats instance.
         *
         * @param tid   the thread ID
         * @param cpu   the CPU usage percentage
         * @param state the thread state character
         * @param sTime the system time
         * @param uTime the user time
         * @param pri   the priority
         */
        public ThreadStats(int tid, double cpu, char state, long sTime, long uTime, int pri) {
            this.threadId = tid;
            this.userTime = uTime;
            this.systemTime = sTime;
            // user + system / uptime = cpu/100
            // so: uptime = user+system / cpu/100
            this.upTime = (long) ((uTime + sTime) / (cpu / 100d + 0.0005));
            switch (state) {
                case 'I':
                case 'S':
                    this.state = SLEEPING;
                    break;
                case 'U':
                    this.state = WAITING;
                    break;
                case 'R':
                    this.state = RUNNING;
                    break;
                case 'Z':
                    this.state = ZOMBIE;
                    break;
                case 'T':
                    this.state = STOPPED;
                    break;
                default:
                    this.state = OTHER;
                    break;
            }
            this.priority = pri;
        }

        /**
         * Gets the threadId.
         *
         * @return the threadId
         */
        public int getThreadId() {
            return threadId;
        }

        /**
         * Gets the userTime.
         *
         * @return the userTime
         */
        public long getUserTime() {
            return userTime;
        }

        /**
         * Gets the systemTime.
         *
         * @return the systemTime
         */
        public long getSystemTime() {
            return systemTime;
        }

        /**
         * Gets the upTime.
         *
         * @return the upTime
         */
        public long getUpTime() {
            return upTime;
        }

        /**
         * Gets the state.
         *
         * @return the state
         */
        public State getState() {
            return state;
        }

        /**
         * Gets the priority.
         *
         * @return the priority
         */
        public int getPriority() {
            return priority;
        }
    }
}
