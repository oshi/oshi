/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.hardware.common.platform.linux;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.is;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static oshi.util.TestFileUtil.writeFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import oshi.hardware.NetworkIF.IfOperStatus;

class LinuxNetworkIFTest {

    // -------------------------------------------------------------------------
    // queryIfModelFromUdevData
    // -------------------------------------------------------------------------

    private static String model(Path tempDir, @Nullable String ifindex, @Nullable String udevRecord)
            throws IOException {
        Path sys = Files.createDirectories(tempDir.resolve("sys"));
        Path udev = Files.createDirectories(tempDir.resolve("udev"));
        if (ifindex != null) {
            Path eth0 = Files.createDirectories(sys.resolve("eth0"));
            writeFile(eth0.resolve("ifindex"), ifindex);
            // The kernel uevent file never carries the hwdb properties, so it must not be what is read
            writeFile(eth0.resolve("uevent"),
                    "INTERFACE=eth0\nIFINDEX=" + ifindex + "\nID_MODEL_FROM_DATABASE=Not From Uevent");
        }
        if (udevRecord != null) {
            writeFile(udev.resolve("n2"), udevRecord);
        }
        return LinuxNetworkIF.queryIfModelFromUdevData("eth0", sys + "/", udev + "/");
    }

    @Test
    void testQueryIfModelVendorAndModel(@TempDir Path tempDir) throws IOException {
        assertThat(model(tempDir, "2", "I:1700000000\nE:ID_NET_NAME_PATH=enp3s0\n"
                + "E:ID_VENDOR_FROM_DATABASE=Intel Corporation\nE:ID_MODEL_FROM_DATABASE=Ethernet Controller I225-V\n"
                + "G:systemd"), is("Intel Corporation Ethernet Controller I225-V"));
    }

    @Test
    void testQueryIfModelOnlyModel(@TempDir Path tempDir) throws IOException {
        assertThat(model(tempDir, "2", "E:ID_MODEL_FROM_DATABASE=RTL8111/8168/8411"), is("RTL8111/8168/8411"));
    }

    @Test
    void testQueryIfModelNoUdevRecord(@TempDir Path tempDir) throws IOException {
        // A host without udevd, such as a container: the interface name, never the uevent text
        assertThat(model(tempDir, "2", null), is("eth0"));
    }

    @Test
    void testQueryIfModelNoIfindex(@TempDir Path tempDir) throws IOException {
        assertThat(model(tempDir, null, "E:ID_MODEL_FROM_DATABASE=RTL8111/8168/8411"), is("eth0"));
    }

    @Test
    void testQueryIfModelRecordWithoutModel(@TempDir Path tempDir) throws IOException {
        assertThat(model(tempDir, "2", "E:ID_NET_DRIVER=e1000e"), is("eth0"));
    }

    // -------------------------------------------------------------------------
    // parseIfOperStatus — all cases
    // -------------------------------------------------------------------------

    @Test
    void testParseIfOperStatusUp() {
        assertThat(LinuxNetworkIF.parseIfOperStatus("up"), is(IfOperStatus.UP));
    }

    @Test
    void testParseIfOperStatusDown() {
        assertThat(LinuxNetworkIF.parseIfOperStatus("down"), is(IfOperStatus.DOWN));
    }

    @Test
    void testParseIfOperStatusTesting() {
        assertThat(LinuxNetworkIF.parseIfOperStatus("testing"), is(IfOperStatus.TESTING));
    }

    @Test
    void testParseIfOperStatusDormant() {
        assertThat(LinuxNetworkIF.parseIfOperStatus("dormant"), is(IfOperStatus.DORMANT));
    }

    @Test
    void testParseIfOperStatusNotPresent() {
        assertThat(LinuxNetworkIF.parseIfOperStatus("notpresent"), is(IfOperStatus.NOT_PRESENT));
    }

    @Test
    void testParseIfOperStatusLowerLayerDown() {
        assertThat(LinuxNetworkIF.parseIfOperStatus("lowerlayerdown"), is(IfOperStatus.LOWER_LAYER_DOWN));
    }

    @Test
    void testParseIfOperStatusUnknown() {
        assertThat(LinuxNetworkIF.parseIfOperStatus("unknown"), is(IfOperStatus.UNKNOWN));
    }

    @Test
    void testParseIfOperStatusUnrecognized() {
        assertThat(LinuxNetworkIF.parseIfOperStatus("somethingelse"), is(IfOperStatus.UNKNOWN));
    }

    // -------------------------------------------------------------------------
    // parseProcNetDev
    // -------------------------------------------------------------------------

    private static final List<String> PROC_NET_DEV = List.of(
            "Inter-|   Receive                                                |  Transmit",
            " face |bytes    packets errs drop fifo frame compressed multicast|bytes    packets errs drop fifo colls carrier compressed",
            "    lo:  123456     789    0    0    0     0          0         0   123456     789    0    0    0     0       0          0",
            "  eth0: 18446744073709551615 2000 3 4 5 6 7 8 9000 10000 11 12 13 14 15 16",
            "eth1:42 1 0 0 0 0 0 0 43 2 0 0 0 0 0 0");

    @Test
    void testParseProcNetDev() {
        Map<String, long[]> procNetDev = LinuxNetworkIF.parseProcNetDev(PROC_NET_DEV);
        assertThat(procNetDev.keySet(), containsInAnyOrder("lo", "eth0", "eth1"));
        long[] eth0 = procNetDev.get("eth0");
        assertNotNull(eth0);
        assertThat(eth0.length, is(16));
        // Counters are unsigned 64-bit
        assertThat(eth0[0], is(-1L));
        assertThat(eth0[1], is(2000L));
        assertThat(eth0[2], is(3L));
        assertThat(eth0[8], is(9000L));
        assertThat(eth0[9], is(10000L));
        assertThat(eth0[10], is(11L));
        assertThat(eth0[13], is(14L));
        long[] lo = procNetDev.get("lo");
        assertNotNull(lo);
        assertThat(lo[8], is(123456L));
    }

    @Test
    void testParseProcNetDevNoSpaceAfterColon() {
        long[] eth1 = LinuxNetworkIF.parseProcNetDev(PROC_NET_DEV).get("eth1");
        assertNotNull(eth1);
        assertThat(eth1[0], is(42L));
        assertThat(eth1[8], is(43L));
    }

    @Test
    void testParseProcNetDevShortOrEmpty() {
        assertThat(LinuxNetworkIF.parseProcNetDev(List.of("eth0: 1 2 3")).isEmpty(), is(true));
        assertThat(LinuxNetworkIF.parseProcNetDev(List.of()).isEmpty(), is(true));
    }
}
