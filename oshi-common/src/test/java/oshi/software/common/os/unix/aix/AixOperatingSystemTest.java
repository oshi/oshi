/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.software.common.os.unix.aix;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.is;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

import oshi.driver.common.unix.aix.AixPerfstatProcess;
import oshi.software.os.InternetProtocolStats;
import oshi.software.os.NetworkParams;
import oshi.software.os.OSProcess;
import oshi.software.os.OSService;
import oshi.util.tuples.Quartet;

class AixOperatingSystemTest {

    @Test
    void testParseServices() {
        // lssrc -a: header row, active subsystems (with/without a Group column), and an inoperative one
        List<OSService> services = AixOperatingSystem.parseServices(List.of(//
                "Subsystem         Group            PID          Status", //
                " syslogd          ras              4194320      active", //
                " inetd            5218374          active", // 3-token active form (no group column)
                " portmap          portmap                       inoperative"));
        Map<String, OSService> byName = services.stream()
                .collect(Collectors.toMap(OSService::getName, Function.identity()));

        OSService syslogd = byName.get("syslogd");
        OSService inetd = byName.get("inetd");
        OSService portmap = byName.get("portmap");
        assertNotNull(syslogd);
        assertNotNull(inetd);
        assertNotNull(portmap);
        assertThat(syslogd.getProcessID(), is(4194320));
        assertThat(syslogd.getState(), is(OSService.State.RUNNING));
        assertThat(inetd.getProcessID(), is(5218374));
        assertThat(inetd.getState(), is(OSService.State.RUNNING));
        assertThat(portmap.getProcessID(), is(0));
        assertThat(portmap.getState(), is(OSService.State.STOPPED));
    }

    @Test
    void testParseServicesHeaderOnlyOrEmpty() {
        assertThat(AixOperatingSystem.parseServices(List.of("Subsystem Group PID Status")), is(empty()));
        assertThat(AixOperatingSystem.parseServices(Collections.emptyList()), is(empty()));
    }

    @Test
    void testResolveBootTimeMillis() {
        long now = 1_600_000_000_000L;
        long whoBootTime = 1_500_000_000_000L;
        long upTime = 10_000_000L;

        // The up time duration is unambiguous, so it wins even when who -b also parsed
        assertThat(AixOperatingSystem.resolveBootTimeMillis(whoBootTime, upTime, now), is(now - upTime));
        assertThat(AixOperatingSystem.resolveBootTimeMillis(0L, upTime, now), is(now - upTime));
        // who -b is consulted only when the uptime command gave nothing
        assertThat(AixOperatingSystem.resolveBootTimeMillis(whoBootTime, 0L, now), is(whoBootTime));
    }

    @Test
    void testResolveBootTimeMillisTreatsZeroUpTimeAsUnknown() {
        long now = 1_600_000_000_000L;
        // who -b unparseable (its AIX output carries no year) and the uptime command failed. Reporting now - 0 would
        // claim the system booted this instant and pin uptime to zero, so both failing must yield "unknown" instead.
        assertThat(AixOperatingSystem.resolveBootTimeMillis(0L, 0L, now), is(0L));
        // A who -b value below the 1000 ms floor is treated as unusable rather than as a boot time in 1970
        assertThat(AixOperatingSystem.resolveBootTimeMillis(999L, 0L, now), is(0L));
    }

    @Test
    void testCpuMem() {
        AixPerfstatProcess stat = process(4194320L, 1);
        stat.ucpu_time = 1234.9;
        stat.scpu_time = 56.2;
        stat.real_inuse = 2048L;
        stat.proc_real_mem_data = 100L;
        stat.proc_real_mem_text = 28L;
        // perfstat_process reports CPU time in milliseconds and memory in KB
        Quartet<Long, Long, Long, Long> cpuMem = AixOperatingSystem.cpuMem(stat);
        assertThat("user time", cpuMem.getA(), is(1234L));
        assertThat("kernel time", cpuMem.getB(), is(56L));
        assertThat("resident set size", cpuMem.getC(), is(2_097_152L));
        assertThat("private resident memory", cpuMem.getD(), is(131_072L));
    }

    @Test
    void testThreadCount() {
        // Sums every process's threads; 417 is what ps -e -o thcount= totalled on the AIX 7.3 box these came from
        StubAixOperatingSystem os = new StubAixOperatingSystem("",
                new AixPerfstatProcess[] { process(1L, 1), process(2L, 30), process(3L, 386) });
        assertThat(os.getThreadCount(), is(417));
        assertThat(new StubAixOperatingSystem("", new AixPerfstatProcess[0]).getThreadCount(), is(0));
    }

    @Test
    void testFamilyVersionInfoReadsBuildFromOsBuild() {
        // OSBuild from perfstat_partition_config on AIX 7.3: a build date and time, then the build itself
        assertThat(new StubAixOperatingSystem("Apr 21 2023 13:58:32 2316B_73B", new AixPerfstatProcess[0])
                .queryFamilyVersionInfo().getB().getBuildNumber(), is("2316B_73B"));
        assertThat(new StubAixOperatingSystem("2316B_73B", new AixPerfstatProcess[0]).queryFamilyVersionInfo().getB()
                .getBuildNumber(), is("2316B_73B"));
    }

    private static AixPerfstatProcess process(long pid, long threads) {
        AixPerfstatProcess stat = new AixPerfstatProcess();
        stat.pid = pid;
        stat.num_threads = threads;
        return stat;
    }

    /** Serves fixed perfstat results; the methods these tests do not reach are unsupported. */
    private static final class StubAixOperatingSystem extends AixOperatingSystem {
        private final String osBuild;
        private final AixPerfstatProcess[] processes;

        StubAixOperatingSystem(String osBuild, AixPerfstatProcess[] processes) {
            this.osBuild = osBuild;
            this.processes = processes;
        }

        @Override
        protected AixPerfstatProcess[] queryPerfstatProcesses() {
            return processes.clone();
        }

        @Override
        protected @Nullable AixPerfstatProcess queryPerfstatProcess(int pid) {
            for (AixPerfstatProcess p : processes) {
                if (p.pid == pid) {
                    return p;
                }
            }
            return null;
        }

        @Override
        protected int queryPerfstatProcessCount() {
            return processes.length;
        }

        @Override
        protected String queryOsBuildRaw() {
            return osBuild;
        }

        @Override
        protected boolean is64BitKernel() {
            return true;
        }

        @Override
        protected OSProcess createProcess(int pid, Quartet<Long, Long, Long, Long> cpuMem) {
            throw new UnsupportedOperationException();
        }

        @Override
        public int getProcessId() {
            throw new UnsupportedOperationException();
        }

        @Override
        public int getThreadId() {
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
}
