/*
 * Copyright 2020-2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.software.common.os.unix.aix;

import static oshi.software.os.OSProcess.State.INVALID;
import static oshi.util.Memoizer.defaultExpiration;
import static oshi.util.Memoizer.memoize;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Supplier;

import org.jspecify.annotations.Nullable;

import oshi.annotation.concurrent.ThreadSafe;
import oshi.driver.common.unix.ProcAddressSpace;
import oshi.driver.common.unix.aix.AixLwpsInfo;
import oshi.driver.common.unix.aix.AixPerfstatProcess;
import oshi.driver.common.unix.aix.AixPsInfo;
import oshi.driver.common.unix.aix.PsInfo;
import oshi.software.common.os.unix.AbstractProcOSProcess;
import oshi.software.os.OSThread;
import oshi.util.Constants;
import oshi.util.ParseUtil;
import oshi.util.UserGroupInfo;
import oshi.util.tuples.Pair;
import oshi.util.tuples.Quartet;

/**
 * Abstract base for AIX OSProcess. The {@code /proc} parsing, command-line/env memoization, thread enumeration, and
 * field assignment are shared (via {@link AbstractProcOSProcess}); concrete subclasses (JNA/FFM) provide the perfstat
 * lookup, the {@code rlimit} read, the affinity supplier, and the {@code /proc/<pid>/as} address space.
 */
@ThreadSafe
public abstract class AixOSProcess extends AbstractProcOSProcess {

    private final Supplier<@Nullable AixPsInfo> psinfo = memoize(this::queryPsInfoMemo, defaultExpiration());
    private final AixOperatingSystem os;

    /**
     * Constructs a new {@code AixOSProcess}.
     *
     * @param pid    the process ID
     * @param cpuMem the CPU and memory counters for this process
     * @param os     the owning operating system, which looks up this process's perfstat statistics on update
     */
    protected AixOSProcess(int pid, Quartet<Long, Long, Long, Long> cpuMem, AixOperatingSystem os) {
        super(pid);
        this.os = os;
        updateAttributes(cpuMem);
    }

    private @Nullable AixPsInfo queryPsInfoMemo() {
        return PsInfo.queryPsInfo(this.getProcessID());
    }

    @Override
    protected Pair<List<String>, Map<String, String>> queryCommandlineEnvironment() {
        // The result is kept for the life of this object, so read psinfo afresh rather than the memoized copy, which
        // may predate an exec. If the process execs during the read, the addresses belonged to the old image, and if
        // the first psinfo read failed there were none: read again with the later psinfo.
        int pid = getProcessID();
        AixPsInfo before = PsInfo.queryPsInfo(pid);
        Pair<List<String>, Map<String, String>> result = PsInfo.queryArgsEnv(pid, before, this::openAddressSpace);
        AixPsInfo after = PsInfo.queryPsInfo(pid);
        if (!sameImage(before, after)) {
            result = PsInfo.queryArgsEnv(pid, after, this::openAddressSpace);
        }
        return result;
    }

    /**
     * Tests whether a read made with the earlier of two {@code psinfo} reads of a process stands, that is, whether the
     * process did not exec between them. An exec replaces the command and moves the argument and environment tables.
     *
     * @param before the earlier read, or {@code null} if it failed
     * @param after  the later read, or {@code null} if it failed
     * @return {@code true} if both describe the same image, or if the later read failed; {@code false} if the image
     *         changed, or if only the later read succeeded
     */
    static boolean sameImage(@Nullable AixPsInfo before, @Nullable AixPsInfo after) {
        if (after == null) {
            return true;
        }
        if (before == null) {
            return false;
        }
        return before.pr_argc == after.pr_argc && before.pr_argv == after.pr_argv && before.pr_envp == after.pr_envp
                && Arrays.equals(before.pr_psargs, after.pr_psargs);
    }

    @Override
    public long getSoftOpenFileLimit() {
        return getProcessID() == this.os.getProcessId() ? queryRlimitNofile(true) : -1L;
    }

    @Override
    public long getHardOpenFileLimit() {
        return getProcessID() == this.os.getProcessId() ? queryRlimitNofile(false) : -1L;
    }

    /**
     * Reads the current process's soft or hard open-file limit via {@code getrlimit(RLIMIT_NOFILE)}. Only called when
     * this process is the current one.
     *
     * @param soft {@code true} for the soft limit, {@code false} for the hard limit
     * @return the limit, or {@code -1} if unavailable
     */
    protected abstract long queryRlimitNofile(boolean soft);

    @Override
    protected String processFlagsCommand() {
        return "procflags ";
    }

    @Override
    protected OSThread createThread(int lwpid) {
        return new AixOSThread(getProcessID(), lwpid);
    }

    @Override
    public long getAffinityMask() {
        long mask = 0L;
        File directory = new File(String.format(Locale.ROOT, "/proc/%d/lwp", getProcessID()));
        File[] numericFiles = directory.listFiles(file -> Constants.DIGITS.matcher(file.getName()).matches());
        if (numericFiles == null) {
            return mask;
        }
        for (File lwpidFile : numericFiles) {
            int lwpidNum = ParseUtil.parseIntOrDefault(lwpidFile.getName(), 0);
            AixLwpsInfo info = PsInfo.queryLwpsInfo(getProcessID(), lwpidNum);
            if (info != null) {
                mask |= info.pr_bindpro;
            }
        }
        mask &= getCpuAffinityMask();
        return mask;
    }

    @Override
    public boolean updateAttributes() {
        AixPerfstatProcess stat = this.os.getPerfstatProcess(getProcessID());
        if (stat == null) {
            this.state = INVALID;
            return false;
        }
        return updateAttributes(AixOperatingSystem.cpuMem(stat));
    }

    /**
     * Applies the perfstat-derived CPU and memory quartet to this process. Concrete subclasses arrange a
     * {@code Quartet<ucpu_time(ms), scpu_time(ms), real_inuse(bytes), proc_real_mem_data+text(bytes)>} from their data
     * source and call this. Returns true on success; sets {@code state = INVALID} and returns false otherwise.
     *
     * @param cpuMem the quartet of (userTime, kernelTime, residentSetSize, privateResidentMemory)
     * @return {@code true} if attributes were updated
     */
    protected synchronized boolean updateAttributes(Quartet<Long, Long, Long, Long> cpuMem) {
        AixPsInfo info = psinfo.get();
        if (info == null) {
            this.state = INVALID;
            return false;
        }
        long now = System.currentTimeMillis();
        this.state = AixProcessState.getStateFromOutput((char) info.pr_lwp.pr_sname);
        this.parentProcessID = (int) info.pr_ppid;
        this.userID = Long.toString(info.pr_euid);
        this.user = UserGroupInfo.getUser(this.userID);
        this.groupID = Long.toString(info.pr_egid);
        this.group = UserGroupInfo.getGroupName(this.groupID);
        this.threadCount = info.pr_nlwp;
        this.priority = info.pr_lwp.pr_pri;
        this.virtualSize = info.pr_size * 1024;
        this.residentSetSize = info.pr_rssize * 1024;
        this.startTime = info.pr_start.tv_sec * 1000L + info.pr_start.tv_nsec / 1_000_000L;
        long elapsedTime = now - this.startTime;
        this.upTime = elapsedTime < 1L ? 1L : elapsedTime;
        this.userTime = cpuMem.getA();
        this.kernelTime = cpuMem.getB();
        if (cpuMem.getC() > 0) {
            this.residentSetSize = cpuMem.getC();
            this.privateResidentMemory = cpuMem.getD();
        } else {
            this.privateResidentMemory = this.residentSetSize;
        }
        this.commandLineBackup = ParseUtil.decodeNulTerminated(info.pr_psargs, StandardCharsets.US_ASCII);
        this.path = ParseUtil.whitespaces.split(commandLineBackup, -1)[0];
        this.name = this.path.substring(this.path.lastIndexOf('/') + 1);
        if (this.name.isEmpty()) {
            this.name = ParseUtil.decodeNulTerminated(info.pr_fname, StandardCharsets.US_ASCII);
        }
        return true;
    }

    /**
     * Opens this process's {@code /proc/<pid>/as} address space for reading.
     *
     * @param pageSize the memory page size in bytes
     * @return the open address space, or {@code null} if it could not be opened (e.g. insufficient permission)
     */
    protected abstract @Nullable ProcAddressSpace openAddressSpace(long pageSize);

    /**
     * Returns the per-process CPU affinity mask (from {@code PerfstatCpu.queryCpuAffinityMask}).
     *
     * @return affinity mask
     */
    protected abstract long getCpuAffinityMask();
}
