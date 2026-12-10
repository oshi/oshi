/*
 * Copyright 2022-2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.driver.unix.aix.perfstat;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.emptyString;
import static org.hamcrest.Matchers.greaterThan;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.lessThanOrEqualTo;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;

import com.sun.jna.Native;
import com.sun.jna.platform.unix.aix.Perfstat;
import com.sun.jna.platform.unix.aix.Perfstat.perfstat_cpu_t;
import com.sun.jna.platform.unix.aix.Perfstat.perfstat_cpu_total_t;
import com.sun.jna.platform.unix.aix.Perfstat.perfstat_disk_t;
import com.sun.jna.platform.unix.aix.Perfstat.perfstat_id_t;
import com.sun.jna.platform.unix.aix.Perfstat.perfstat_memory_total_t;
import com.sun.jna.platform.unix.aix.Perfstat.perfstat_netinterface_t;
import com.sun.jna.platform.unix.aix.Perfstat.perfstat_partition_config_t;
import com.sun.jna.platform.unix.aix.Perfstat.perfstat_protocol_t;

import oshi.driver.common.unix.aix.AixPerfstatDisk;
import oshi.driver.common.unix.aix.AixPerfstatNetInterface;
import oshi.driver.common.unix.aix.AixPerfstatProcess;
import oshi.driver.common.unix.aix.AixPerfstatProtocol;
import oshi.hardware.common.platform.unix.aix.AixCentralProcessor.CpuTickRow;

@EnabledOnOs(OS.AIX)
class PerfstatJNATest {
    @Test
    void testQueryConfig() {
        perfstat_partition_config_t config = PerfstatConfigJNA.queryConfig();
        assertThat("Should have at least one logical CPU", config.lcpus, greaterThan(0));
    }

    @Test
    void testQueryCpu() {
        CpuTickRow[] cpus = PerfstatCpuJNA.queryCpu();
        assertThat("Should have at least one CPU", cpus.length, greaterThan(0));
        perfstat_cpu_t cpu0 = new perfstat_cpu_t();
        assertThat("Should match the structure count", cpus.length,
                is(Perfstat.INSTANCE.perfstat_cpu(null, null, cpu0.size(), 0)));
        for (CpuTickRow cpu : cpus) {
            assertThat("Should have at least one idle tick", cpu.idle, greaterThan(0L));
        }

        perfstat_cpu_total_t total = PerfstatCpuJNA.queryCpuTotal();
        assertThat("Should have at least one idle tick", total.idle, greaterThan(0L));

        long affinity = PerfstatCpuJNA.queryCpuAffinityMask();
        assertThat("Should have at least one CPU", affinity, greaterThan(0L));
    }

    @Test
    void testQueryDiskStats() {
        AixPerfstatDisk[] disks = PerfstatDiskJNA.queryDiskStats();
        assertThat("Should have at least one disk", disks.length, greaterThan(0));
        // The fields that do not move must match a read of the whole structure
        perfstat_disk_t disk0 = new perfstat_disk_t();
        int total = Perfstat.INSTANCE.perfstat_disk(null, null, disk0.size(), 0);
        perfstat_disk_t[] structs = (perfstat_disk_t[]) disk0.toArray(total);
        int n = Perfstat.INSTANCE.perfstat_disk(new perfstat_id_t(), structs, disk0.size(), total);
        assertThat("Should read the same disks", disks.length, is(n));
        for (int i = 0; i < n; i++) {
            assertThat(disks[i].name, is(Native.toString(structs[i].name)));
            assertThat(disks[i].description, is(Native.toString(structs[i].description)));
            assertThat(disks[i].size, is(structs[i].size));
            assertThat(disks[i].bsize, is(structs[i].bsize));
        }
        for (AixPerfstatDisk disk : disks) {
            // Virtual disks may give 0 capacity but also have 0 time
            if (disk.time == 0) {
                assertThat("Should have a nonnegative disk capacity", disk.size, greaterThanOrEqualTo(0L));
            } else {
                assertThat("Should have a nonzero disk capacity", disk.size, greaterThan(0L));
            }
        }
    }

    @Test
    void testQueryMemory() {
        perfstat_memory_total_t mem = PerfstatMemoryJNA.queryMemoryTotal();
        assertThat("Should have nonzero memory", mem.real_total, greaterThan(0L));
    }

    @Test
    void testQueryNetInterface() {
        AixPerfstatNetInterface[] nets = PerfstatNetInterfaceJNA.queryNetInterfaces();
        assertThat("Should have at least one interface", nets.length, greaterThan(0));
        for (AixPerfstatNetInterface net : nets) {
            assertThat("Should have a nonempty name", net.name, not(emptyString()));
        }
        perfstat_netinterface_t net0 = new perfstat_netinterface_t();
        int total = Perfstat.INSTANCE.perfstat_netinterface(null, null, net0.size(), 0);
        perfstat_netinterface_t[] structs = (perfstat_netinterface_t[]) net0.toArray(total);
        int n = Perfstat.INSTANCE.perfstat_netinterface(new perfstat_id_t(), structs, net0.size(), total);
        assertThat("Should read the same interfaces", nets.length, is(n));
        for (int i = 0; i < n; i++) {
            assertThat(nets[i].name, is(Native.toString(structs[i].name)));
            assertThat(nets[i].type, is(structs[i].type));
            assertThat(nets[i].bitrate, is(structs[i].bitrate));
        }
    }

    @Test
    void testQueryProcesses() {
        AixPerfstatProcess[] procs = PerfstatProcessJNA.queryProcesses();
        assertThat("Should have at least one process", procs.length, greaterThan(0));
        for (AixPerfstatProcess proc : procs) {
            assertThat("Should have at least one thread", proc.num_threads, greaterThan(0L));
        }
        int pid = Math.toIntExact(ProcessHandle.current().pid());
        AixPerfstatProcess self = PerfstatProcessJNA.queryProcess(pid);
        assertNotNull(self, "Should find this process");
        assertThat(self.pid, is((long) pid));
        assertThat("This process should have threads", self.num_threads, greaterThan(0L));
        assertThat("This process should have used CPU time", self.ucpu_time + self.scpu_time, greaterThan(0d));
    }

    @Test
    void testQueryProtocol() {
        AixPerfstatProtocol[] protos = PerfstatProtocolJNA.queryProtocols();
        assertThat("Should have at least one protocol", protos.length, greaterThan(0));
        List<String> validProtos = """
                ip
                ipv6
                icmp
                icmpv6
                udp
                tcp
                rpc
                nfs
                nfsv2
                nfsv3
                nfsv4
                """.lines().toList();
        for (AixPerfstatProtocol proto : protos) {
            assertTrue(validProtos.contains(proto.name), "Protocol must be in defined list of names");
        }
        perfstat_protocol_t proto0 = new perfstat_protocol_t();
        int total = Perfstat.INSTANCE.perfstat_protocol(null, null, proto0.size(), 0);
        perfstat_protocol_t[] structs = (perfstat_protocol_t[]) proto0.toArray(total);
        int n = Perfstat.INSTANCE.perfstat_protocol(new perfstat_id_t(), structs, proto0.size(), total);
        assertThat("Should read the same protocols", protos.length, is(n));
        for (int i = 0; i < n; i++) {
            assertThat(protos[i].name, is(Native.toString(structs[i].name)));
            if ("tcp".equals(protos[i].name)) {
                // Counters only grow, and the structure was read second
                assertThat(protos[i].tcpEstablished, lessThanOrEqualTo(structs[i].u.tcp.established));
                assertThat(protos[i].tcpIpackets, lessThanOrEqualTo(structs[i].u.tcp.ipackets));
                assertThat("Should have received TCP packets", protos[i].tcpIpackets, greaterThan(0L));
            } else if ("udp".equals(protos[i].name)) {
                assertThat(protos[i].udpOpackets, lessThanOrEqualTo(structs[i].u.udp.opackets));
            }
        }
    }
}
