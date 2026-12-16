/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.hardware.common.platform.unix;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.aMapWithSize;
import static org.hamcrest.Matchers.anEmptyMap;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasEntry;
import static org.hamcrest.Matchers.hasKey;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import oshi.hardware.NetworkIF;
import oshi.hardware.NetworkIF.IfOperStatus;
import oshi.util.driver.unix.Ifconfig;

class BsdNetworkIFTest {

    // Every interface the fixtures below list, as ifconfig would name them
    private static final List<String> NAMES = List.of("vtnet0", "lo0", "bge0", "bge1", "bge2", "vioif0", "npflog0",
            "vlan1");

    @Test
    void testParseNetstatFreeBsd() {
        Map<String, Long> stats = BsdNetworkIF.parseNetstat(
                """
                        Name     Mtu Network                   Address                           Ipkts Ierrs Idrop      Ibytes     Opkts Oerrs      Obytes  Coll
                        vtnet0  9000 <Link#1>                  00:15:5d:c4:00:30              15029012     0     3  1610916560   1018784     1  1718869087     2
                        vtnet0     - 192.168.0.0/16            192.168.4.30                     336987     -     -    23723765    260196     -    46815572     -
                        """
                        .lines().toList());
        assertThat(stats, is(aMapWithSize(8)));
        assertThat(stats, hasEntry("Ipkts", 15_029_012L));
        assertThat(stats, hasEntry("Idrop", 3L));
        assertThat(stats, hasEntry("Ibytes", 1_610_916_560L));
        assertThat(stats, hasEntry("Opkts", 1_018_784L));
        assertThat(stats, hasEntry("Oerrs", 1L));
        assertThat(stats, hasEntry("Obytes", 1_718_869_087L));
        assertThat(stats, hasEntry("Coll", 2L));
    }

    @Test
    void testParseNetstatDragonFly() {
        // No Idrop column; the virtio driver counts bytes but not packets on the link-level row
        Map<String, Long> stats = BsdNetworkIF.parseNetstat("""
                Name    Mtu   Network       Address            Ipkts Ierrs     Ibytes    Opkts Oerrs     Obytes  Coll
                vtnet0  1500  <Link#1>    fa:16:3e:47:64:29        0     0 52967869005        0     0 35703541052     0
                vtnet0  1500  140.211.167.1 140-211-167-212 20457260     - 9971032506 32796892     - 35243602884     -
                """.lines().toList());
        assertThat(stats, is(aMapWithSize(7)));
        assertThat(stats, not(hasKey("Idrop")));
        assertThat(stats, hasEntry("Ibytes", 52_967_869_005L));
        assertThat(stats, hasEntry("Obytes", 35_703_541_052L));
        assertThat(stats, hasEntry("Ipkts", 0L));
    }

    @Test
    void testParseNetstatEmptyAddress() {
        // DragonFly BSD's loopback link-level row has no address
        Map<String, Long> stats = BsdNetworkIF.parseNetstat("""
                Name    Mtu   Network       Address            Ipkts Ierrs     Ibytes    Opkts Oerrs     Obytes  Coll
                lo0     16384 <Link#2>                       6650884     0  998481532  6650884     0  998481532     0
                """.lines().toList());
        assertThat(stats, hasEntry("Ipkts", 6_650_884L));
        assertThat(stats, hasEntry("Ibytes", 998_481_532L));
        assertThat(stats, hasEntry("Obytes", 998_481_532L));
        assertThat(stats, hasEntry("Coll", 0L));
    }

    @Test
    void testParseNetstatOpenBsd() {
        // OpenBSD prints only the byte counts with -b, and the packet counts under other headings without it
        Map<String, Long> bytes = BsdNetworkIF.parseNetstat("""
                Name    Mtu   Network     Address               Ibytes     Obytes
                bge2    1500  <Link>      74:86:7a:d0:13:c0  386813736  849298713
                bge2    1500  46.23.83.68 46.23.83.68        386813736  849298713
                """.lines().toList());
        assertThat(bytes, is(aMapWithSize(2)));
        assertThat(bytes, hasEntry("Ibytes", 386_813_736L));
        assertThat(bytes, hasEntry("Obytes", 849_298_713L));

        Map<String, Long> packets = BsdNetworkIF.parseNetstat("""
                Name    Mtu   Network     Address              Ipkts Ifail    Opkts Ofail Colls
                bge2    1500  <Link>      74:86:7a:d0:13:c0  2025726     0  1065503     1     0
                """.lines().toList());
        assertThat(packets, hasEntry("Ipkts", 2_025_726L));
        assertThat(packets, hasEntry("Ofail", 1L));
        assertThat(packets, hasEntry("Colls", 0L));

        Map<String, Long> loopback = BsdNetworkIF.parseNetstat("""
                Name    Mtu   Network     Address               Ibytes     Obytes
                lo0     32768 <Link>                          70038229   70038229
                """.lines().toList());
        assertThat(loopback, hasEntry("Ibytes", 70_038_229L));
    }

    @Test
    void testParseNetstatNetBsd() {
        // Like OpenBSD, NetBSD prints only the byte counts with -b; without it, the packet counts and Colls
        Map<String, Long> bytes = BsdNetworkIF.parseNetstat("""
                Name  Mtu   Network       Address               Ibytes     Obytes
                vioif 1500  <Link>        00:15:5d:c4:00:28 8419940203  684694279
                vioif 1500  fe80::/64     fe80::215:5dff:fe 8419940203  684694279
                """.lines().toList());
        assertThat(bytes, is(aMapWithSize(2)));
        assertThat(bytes, hasEntry("Ibytes", 8_419_940_203L));
        assertThat(bytes, hasEntry("Obytes", 684_694_279L));

        Map<String, Long> packets = BsdNetworkIF.parseNetstat("""
                Name  Mtu   Network       Address              Ipkts Ierrs    Opkts Oerrs Colls
                vioif 1500  <Link>        00:15:5d:c4:00:28 106586638     1  2503607     0     0
                vioif 1500  fe80::/64     fe80::215:5dff:fe 106586638     1  2503607     0     0
                """.lines().toList());
        assertThat(packets, is(aMapWithSize(5)));
        assertThat(packets, hasEntry("Ipkts", 106_586_638L));
        assertThat(packets, hasEntry("Ierrs", 1L));
        assertThat(packets, hasEntry("Opkts", 2_503_607L));
        assertThat(packets, hasEntry("Oerrs", 0L));
        assertThat(packets, hasEntry("Colls", 0L));

        // The loopback and npflog link-level rows have no address
        Map<String, Long> loopback = BsdNetworkIF.parseNetstat("""
                Name  Mtu   Network       Address               Ibytes     Obytes
                lo0   33624 <Link>                           178247481  178247481
                lo0   33624 127/8         127.0.0.1          178247481  178247481
                """.lines().toList());
        assertThat(loopback, hasEntry("Ibytes", 178_247_481L));
        assertThat(loopback, hasEntry("Obytes", 178_247_481L));
        Map<String, Long> npflog = BsdNetworkIF.parseNetstat("""
                Name  Mtu   Network       Address              Ipkts Ierrs    Opkts Oerrs Colls
                npflo 0     <Link>                                 0     0  1988557     0     0
                """.lines().toList());
        assertThat(npflog, hasEntry("Ipkts", 0L));
        assertThat(npflog, hasEntry("Opkts", 1_988_557L));
    }

    @Test
    void testParseNetstatNoLinkRow() {
        assertThat(BsdNetworkIF.parseNetstat(Collections.emptyList()), is(anEmptyMap()));
        // netstat: interface does not exist
        assertThat(
                BsdNetworkIF.parseNetstat(
                        Collections.singletonList("Name    Mtu   Network     Address               Ibytes     Obytes")),
                is(anEmptyMap()));
        assertThat(BsdNetworkIF.parseNetstat(Collections.singletonList("garbage")), is(anEmptyMap()));
    }

    private static long speed(String media) {
        return BsdNetworkIF.parseMediaSpeed(List.of("vtnet0: flags=1008843<UP,BROADCAST,RUNNING> metric 0 mtu 9000",
                "\t" + media, "\tstatus: active"));
    }

    @Test
    void testParseMediaSpeed() {
        // FreeBSD 16.0-CURRENT, a virtio NIC and a Realtek one
        assertThat(speed("media: Ethernet autoselect (10Gbase-T <full-duplex>)"), is(10_000_000_000L));
        assertThat(speed("media: Ethernet autoselect (1000baseT <full-duplex>)"), is(1_000_000_000L));
        // OpenBSD 7.9, with flow control after the duplex
        assertThat(speed("media: Ethernet autoselect (1000baseT full-duplex,rxpause,txpause)"), is(1_000_000_000L));
        // Other Ethernet spellings, and a wireless rate
        assertThat(speed("media: Ethernet autoselect (2500Base-T <full-duplex>)"), is(2_500_000_000L));
        assertThat(speed("media: Ethernet autoselect (100baseTX <full-duplex>)"), is(100_000_000L));
        assertThat(speed("media: IEEE802.11 autoselect (OFDM/54Mbps mode 11g)"), is(54_000_000L));
        // Fixed media, with no parentheses
        assertThat(speed("media: Ethernet 10Gbase-SR <full-duplex>"), is(10_000_000_000L));
        // The active type, in parentheses, rather than the configured one before it
        assertThat(speed("media: Ethernet 1000baseT <full-duplex> (100baseTX <full-duplex>)"), is(100_000_000L));
        // No link: OpenBSD prints (none), FreeBSD leaves the parentheses off
        assertThat(speed("media: Ethernet autoselect (none)"), is(0L));
        assertThat(speed("media: Ethernet autoselect"), is(0L));
        // Fixed media names its rate with nothing connected; the status says there is no link
        assertThat(BsdNetworkIF.parseMediaSpeed(List.of("em0: flags=8802<BROADCAST,SIMPLEX,MULTICAST> mtu 1500",
                "\tmedia: Ethernet 1000baseT <full-duplex>", "\tstatus: no carrier")), is(0L));
        assertThat(BsdNetworkIF.parseMediaSpeed(List.of("wlan0: flags=8843<UP,BROADCAST,RUNNING> mtu 1500",
                "\tmedia: IEEE802.11 autoselect (OFDM/54Mbps mode 11g)", "\tstatus: no network")), is(0L));
        // A wireless interface that is up is "associated", not "active"
        assertThat(
                BsdNetworkIF.parseMediaSpeed(List.of("wlan0: flags=8843<UP,BROADCAST,RUNNING> mtu 1500",
                        "\tmedia: IEEE802.11 autoselect (OFDM/54Mbps mode 11g)", "\tstatus: associated")),
                is(54_000_000L));
        // No media line at all, as for NetBSD's virtio interface
        assertThat(BsdNetworkIF.parseMediaSpeed(List.of("vioif0: flags=0x8843<UP,BROADCAST,RUNNING> mtu 1500")),
                is(0L));
        assertThat(BsdNetworkIF.parseMediaSpeed(Collections.emptyList()), is(0L));
    }

    // Captured from vmactions VMs after "ifconfig <if> description ...", "ifconfig lo1 create" and "ifconfig lo1 down"
    private static final List<String> FREEBSD_VTNET = """
            vtnet0: flags=1008843<UP,BROADCAST,RUNNING,SIMPLEX,MULTICAST,LOWER_UP> metric 0 mtu 1500
            \tdescription: uplink
            \tmedia: Ethernet autoselect (10Gbase-T <full-duplex>)
            \tstatus: active
            """.lines().toList();
    private static final List<String> FREEBSD_LO0 = """
            lo0: flags=1008049<UP,LOOPBACK,RUNNING,MULTICAST,LOWER_UP> metric 0 mtu 16384
            \tdescription: my loop back
            """.lines().toList();
    private static final List<String> FREEBSD_LO1_DOWN = List
            .of("lo1: flags=8008<LOOPBACK,MULTICAST> metric 0 mtu 16384");
    private static final List<String> NETBSD_LO0 = """
            lo0: flags=0x8049<UP,LOOPBACK,RUNNING,MULTICAST> mtu 33624
            \tdescription: "my loop back"
            \tstatus: active
            """.lines().toList();
    private static final List<String> NETBSD_LO1_DOWN = """
            lo1: flags=0x8048<LOOPBACK,RUNNING,MULTICAST> mtu 33624
            \tstatus: active
            """.lines().toList();
    private static final List<String> OPENBSD_ENC0 = """
            enc0: flags=0<>
            \tstatus: active
            """.lines().toList();

    @Test
    void testParseDescription() {
        assertThat(BsdNetworkIF.parseDescription(FREEBSD_VTNET), is("uplink"));
        assertThat(BsdNetworkIF.parseDescription(FREEBSD_LO0), is("my loop back"));
        assertThat(BsdNetworkIF.parseDescription(NETBSD_LO0), is("my loop back"));
        assertThat(BsdNetworkIF.parseDescription(FREEBSD_LO1_DOWN), is(""));
        assertThat(BsdNetworkIF.parseDescription(Collections.emptyList()), is(""));
    }

    @Test
    void testParseOperStatus() {
        assertThat(Ifconfig.parseOperStatus(FREEBSD_VTNET), is(IfOperStatus.UP));
        // No media, so no status line: RUNNING decides
        assertThat(Ifconfig.parseOperStatus(FREEBSD_LO0), is(IfOperStatus.UP));
        assertThat(Ifconfig.parseOperStatus(FREEBSD_LO1_DOWN), is(IfOperStatus.DOWN));
        assertThat(Ifconfig.parseOperStatus(NETBSD_LO0), is(IfOperStatus.UP));
        // The status line says active, but the interface is not UP
        assertThat(Ifconfig.parseOperStatus(NETBSD_LO1_DOWN), is(IfOperStatus.DOWN));
        assertThat(Ifconfig.parseOperStatus(OPENBSD_ENC0), is(IfOperStatus.DOWN));
        assertThat(Ifconfig.parseOperStatus(List.of("em0: flags=8843<UP,BROADCAST,RUNNING> mtu 1500",
                "\tmedia: Ethernet autoselect (none)", "\tstatus: no carrier")), is(IfOperStatus.DOWN));
        assertThat(
                Ifconfig.parseOperStatus(
                        List.of("wlan0: flags=8843<UP,BROADCAST,RUNNING> mtu 1500", "\tstatus: associated")),
                is(IfOperStatus.UP));
        assertThat(statusOf("down"), is(IfOperStatus.DOWN));
        assertThat(statusOf("no network"), is(IfOperStatus.DOWN));
        assertThat(statusOf("master"), is(IfOperStatus.UP));
        assertThat(statusOf("backup"), is(IfOperStatus.DORMANT));
        assertThat(statusOf("unknown"), is(IfOperStatus.UNKNOWN));
        assertThat(statusOf("invalid"), is(IfOperStatus.UNKNOWN));
        assertThat(Ifconfig.parseOperStatus(Collections.emptyList()), is(IfOperStatus.UNKNOWN));
    }

    private static final String NETBSD_BYTES = """
            Name  Mtu   Network       Address               Ibytes     Obytes
            vioif 1500  <Link>        00:15:5d:c4:00:28 41805596427 2776794699
            vioif 1500  fe80::/64     fe80::215:5dff:fe 41805596427 2776794699
            vioif 1500  192.168/16    192.168.4.28      41805596427 2776794699
            lo0   33624 <Link>                           592851452  592851452
            lo0   33624 127/8         127.0.0.1          592851452  592851452
            npflo 0     <Link>                                   0  748050244
            """;

    private static final String NETBSD_PACKETS = """
            Name  Mtu   Network       Address              Ipkts Ierrs    Opkts Oerrs Colls
            vioif 1500  <Link>        00:15:5d:c4:00:28 382985910   255 14159555     0     0
            vioif 1500  fe80::/64     fe80::215:5dff:fe 382985910   255 14159555     0     0
            lo0   33624 <Link>                           3287629     0  3287629     0     0
            npflo 0     <Link>                                 0     0  5534906     0     0
            """;

    private static final String NETBSD_IFCONFIG = """
            vioif0: flags=0x8843<UP,BROADCAST,RUNNING,SIMPLEX,MULTICAST> mtu 1500
            \tec_capabilities=0x1<VLAN_MTU>
            \taddress: 00:15:5d:c4:00:28
            \tstatus: active
            \tinet 192.168.4.28/16 broadcast 192.168.255.255 flags 0
            lo0: flags=0x8049<UP,LOOPBACK,RUNNING,MULTICAST> mtu 33624
            \tstatus: active
            \tinet 127.0.0.1/8 flags 0
            npflog0: flags=0x1<UP>
            """;

    @Test
    void testParseNetstatAllFreeBsd() {
        Map<String, Map<String, Long>> rows = BsdNetworkIF.parseNetstatAll(
                """
                        Name     Mtu Network                   Address                           Ipkts Ierrs Idrop      Ibytes     Opkts Oerrs      Obytes  Coll
                        vtnet0  9000 <Link#1>                  00:15:5d:c4:00:30              13476105     0     0  1254774648    697090     0  1040749383     0
                        vtnet0     - 192.168.0.0/16            192.168.4.30                     291580     -     -    21409301    232628     -    40838552     -
                        lo0    65535 <Link#2>                  lo0                              431995     0     0    73978854    431995     0    73978854     0
                        lo0        - 127.0.0.0/8               127.0.0.1                          1141     -     -       63061      1141     -       63061     -
                        """
                        .lines().toList());
        assertThat(rows, is(aMapWithSize(2)));
        Map<String, Long> vtnet0 = BsdNetworkIF.findRow(rows, "vtnet0", -1, NAMES);
        assertThat(vtnet0, hasEntry("Ibytes", 1_254_774_648L));
        assertThat(vtnet0, hasEntry("Opkts", 697_090L));
        assertThat(BsdNetworkIF.findRow(rows, "lo0", -1, NAMES), hasEntry("Ipkts", 431_995L));
    }

    @Test
    void testParseNetstatAllDragonFlyEmptyAddress() {
        Map<String, Map<String, Long>> rows = BsdNetworkIF.parseNetstatAll("""
                Name    Mtu   Network       Address            Ipkts Ierrs     Ibytes    Opkts Oerrs     Obytes  Coll
                vtnet0  1500  <Link#1>    fa:16:3e:47:64:29        0     0 16530635886        0     0 9669314489     0
                vtnet0  1500  140.211.167.1 140.211.167.212  8271329     - 7206883632 10258221     - 9525548859     -
                lo0     16384 <Link#2>                       1357552     0  203930364  1357552     0  203930364     0
                lo0     16384 127           127.0.0.1        1357282     -  203909814  1357282     -  203909814     -
                """.lines().toList());
        assertThat(BsdNetworkIF.findRow(rows, "vtnet0", -1, NAMES), hasEntry("Ibytes", 16_530_635_886L));
        assertThat(BsdNetworkIF.findRow(rows, "lo0", 7, NAMES), hasEntry("Obytes", 203_930_364L));
    }

    @Test
    void testParseNetstatAllOpenBsdDownInterface() {
        Map<String, Map<String, Long>> rows = BsdNetworkIF.parseNetstatAll("""
                Name    Mtu   Network     Address              Ipkts Ifail    Opkts Ofail Colls
                lo0     32768 <Link>                         4580846     0  4580846     0     0
                lo0     32768 127/8       127.0.0.1          4580846     0  4580846     0     0
                bge0*   1500  <Link>      74:86:7a:d0:13:c2        0     0        0     0     0
                bge2    1500  <Link>      74:86:7a:d0:13:c0 14270656     0  9502687     1     0
                bge2    1500  46.23.83.68 46.23.83.68       14270656     0  9502687     1     0
                """.lines().toList());
        assertThat(rows, is(aMapWithSize(3)));
        assertThat(BsdNetworkIF.findRow(rows, "bge0", 7, NAMES), hasEntry("Ipkts", 0L));
        assertThat(BsdNetworkIF.findRow(rows, "bge2", 7, NAMES), hasEntry("Ofail", 1L));
        // An interface netstat did not list
        assertThat(BsdNetworkIF.findRow(rows, "bge1", 7, NAMES), is(anEmptyMap()));
    }

    @Test
    void testFindRowTruncatedName() {
        List<String> netstat = NETBSD_BYTES.lines().toList();
        Map<String, Map<String, Long>> rows = BsdNetworkIF.parseNetstatAll(netstat);
        // NetBSD prints five characters of the name
        int width = BsdNetworkIF.nameWidth(netstat);
        assertThat(width, is(5));
        assertThat(BsdNetworkIF.findRow(rows, "vioif0", width, NAMES), hasEntry("Ibytes", 41_805_596_427L));
        assertThat(BsdNetworkIF.findRow(rows, "npflog0", width, NAMES), hasEntry("Obytes", 748_050_244L));
        assertThat(BsdNetworkIF.findRow(rows, "lo0", width, NAMES), hasEntry("Ibytes", 592_851_452L));
        // Two interfaces truncated to the same name cannot be told apart
        Map<String, Map<String, Long>> two = BsdNetworkIF.parseNetstatAll("""
                Name  Mtu   Network       Address               Ibytes     Obytes
                vioif 1500  <Link>        00:15:5d:c4:00:28 41805596427 2776794699
                vioif 1500  <Link>        00:15:5d:c4:00:29        100        200
                """.lines().toList());
        assertThat(BsdNetworkIF.findRow(two, "vioif0", 5, NAMES), is(anEmptyMap()));
        assertThat(BsdNetworkIF.findRow(two, "vioif1", 5, NAMES), is(anEmptyMap()));
    }

    @Test
    void testFindRowRejectsShortPrefix() {
        // FreeBSD does not cut names, so vlan1's row is not vlan10's, even if vlan10 was created after netstat ran
        List<String> freeBsd = """
                Name    Mtu Network        Address               Ipkts Ierrs Idrop     Ibytes    Opkts Oerrs     Obytes  Coll
                vlan1  1500 <Link#3>       00:15:5d:c4:00:31        10     0     0       1000       20     0       2000     0
                """
                .lines().toList();
        Map<String, Map<String, Long>> rows = BsdNetworkIF.parseNetstatAll(freeBsd);
        int width = BsdNetworkIF.nameWidth(freeBsd);
        assertThat(BsdNetworkIF.findRow(rows, "vlan1", width, NAMES), hasEntry("Ibytes", 1000L));
        assertThat(BsdNetworkIF.findRow(rows, "vlan10", width, NAMES), is(anEmptyMap()));
        // On NetBSD a name shorter than five characters is printed whole, so it is not a cut name either
        Map<String, Map<String, Long>> netBsd = BsdNetworkIF.parseNetstatAll(NETBSD_BYTES.lines().toList());
        assertThat(BsdNetworkIF.findRow(netBsd, "lo01", 5, NAMES), is(anEmptyMap()));
        assertThat(BsdNetworkIF.nameWidth(List.of("garbage")), is(-1));
        assertThat(BsdNetworkIF.nameWidth(List.of()), is(-1));
        assertThat(BsdNetworkIF.nameWidth(List.of("Name    Mtu   Network     Address              Ipkts Ifail")),
                is(7));
    }

    @Test
    void testFindRowCutNameSharedByTwoInterfaces() {
        // vlan10 was listed by netstat; vlan11 was created before ifconfig ran, so the row cannot be told apart
        Map<String, Map<String, Long>> rows = BsdNetworkIF.parseNetstatAll("""
                Name  Mtu   Network       Address               Ibytes     Obytes
                vlan1 1500  <Link>        00:15:5d:c4:00:28        100        200
                """.lines().toList());
        assertThat(BsdNetworkIF.findRow(rows, "vlan10", 5, List.of("vlan10")), hasEntry("Ibytes", 100L));
        assertThat(BsdNetworkIF.findRow(rows, "vlan10", 5, List.of("vlan10", "vlan11")), is(anEmptyMap()));
        assertThat(BsdNetworkIF.findRow(rows, "vlan11", 5, List.of("vlan10", "vlan11")), is(anEmptyMap()));
        // A name exactly as wide as the column may be complete or cut, so it needs the same check
        assertThat(BsdNetworkIF.findRow(rows, "vlan1", 5, List.of("vlan1")), hasEntry("Ibytes", 100L));
        assertThat(BsdNetworkIF.findRow(rows, "vlan1", 5, List.of("vlan1", "vlan10")), is(anEmptyMap()));
    }

    @Test
    void testParseIfconfigAll() {
        Map<String, List<String>> blocks = BsdNetworkIF.parseIfconfigAll(NETBSD_IFCONFIG.lines().toList());
        assertThat(blocks.keySet(), containsInAnyOrder("vioif0", "lo0", "npflog0"));
        List<String> vioif0 = blocks.get("vioif0");
        assertNotNull(vioif0);
        assertThat(vioif0.size(), is(5));
        assertThat(Ifconfig.parseOperStatus(vioif0), is(IfOperStatus.UP));
        assertThat(blocks.get("npflog0"), is(List.of("npflog0: flags=0x1<UP>")));
    }

    @Test
    void testSnapshotMergesByteAndPacketCounts() {
        BsdNetworkIF.Snapshot snapshot = new BsdNetworkIF.Snapshot(NETBSD_BYTES.lines().toList(),
                NETBSD_PACKETS.lines().toList(), NETBSD_IFCONFIG.lines().toList(), 1L);
        Map<String, Long> stats = snapshot.getStats("vioif0");
        assertThat(stats, hasEntry("Ibytes", 41_805_596_427L));
        assertThat(stats, hasEntry("Ipkts", 382_985_910L));
        assertThat(stats, hasEntry("Ierrs", 255L));
        assertThat(snapshot.getIfconfig("vioif0").isEmpty(), is(false));
        // Without the packet row, the interface falls back to its own commands
        BsdNetworkIF.Snapshot noPackets = new BsdNetworkIF.Snapshot(NETBSD_BYTES.lines().toList(),
                Collections.emptyList(), NETBSD_IFCONFIG.lines().toList(), 1L);
        assertThat(noPackets.getStats("vioif0"), is(anEmptyMap()));
        assertThat(noPackets.getIfconfig("wm0"), is(Collections.emptyList()));
    }

    private static IfOperStatus statusOf(String status) {
        return Ifconfig.parseOperStatus(
                List.of("gif0: flags=0x8051<UP,POINTOPOINT,RUNNING,MULTICAST> mtu 1280", "\tstatus: " + status));
    }

    @Test
    void testSnapshotAppliesFreeBsdColumns() throws InstantiationException, SocketException {
        // FreeBSD's -b prints every counter, Idrop included, so no second netstat runs. The counter values differ from
        // one another so that a column read into the wrong field shows.
        NetworkInterface netint = loopback();
        String name = netint.getName();
        NetworkIF nif = new BsdNetworkIF(netint,
                new BsdNetworkIF.Snapshot(netstat(name,
                        "Mtu Network   Address            Ipkts Ierrs Idrop     Ibytes   Opkts Oerrs     Obytes Coll",
                        "1500 <Link#1> 00:15:5d:c4:00:30 15029012   7     3 1610916560 1018784   1 1718869087    2",
                        "1500 192.168.0.0/16 192.168.4.30 336987  -     -   23723765  260196   -   46815572    -"),
                        Collections.emptyList(),
                        ifconfig(name, "1008843<UP,BROADCAST,RUNNING,SIMPLEX,MULTICAST,LOWER_UP>",
                                "description: uplink", "media: Ethernet autoselect (10Gbase-T <full-duplex>)",
                                "status: active"),
                        1234L));
        assertThat(nif.getBytesRecv(), is(1_610_916_560L));
        assertThat(nif.getBytesSent(), is(1_718_869_087L));
        assertThat(nif.getPacketsRecv(), is(15_029_012L));
        assertThat(nif.getPacketsSent(), is(1_018_784L));
        assertThat(nif.getInErrors(), is(7L));
        assertThat(nif.getOutErrors(), is(1L));
        assertThat(nif.getCollisions(), is(2L));
        assertThat(nif.getInDrops(), is(3L));
        assertThat(nif.getSpeed(), is(10_000_000_000L));
        assertThat(nif.getIfAlias(), is("uplink"));
        assertThat(nif.getIfOperStatus(), is(IfOperStatus.UP));
        assertThat(nif.getTimeStamp(), is(1234L));
    }

    @Test
    void testSnapshotAppliesOpenBsdColumns() throws InstantiationException, SocketException {
        // OpenBSD's -b prints only the byte counts; the packet counts come from the second netstat, whose error and
        // collision columns are Ifail, Ofail and Colls, and which has no Idrop
        NetworkInterface netint = loopback();
        String name = netint.getName();
        NetworkIF nif = new BsdNetworkIF(netint,
                new BsdNetworkIF.Snapshot(
                        netstat(name, "Mtu Network Address               Ibytes    Obytes",
                                "1500 <Link>  74:86:7a:d0:13:c0  386813736 849298713",
                                "1500 46.23.83.68 46.23.83.68    386813736 849298713"),
                        netstat(name, "Mtu Network Address              Ipkts Ifail   Opkts Ofail Colls",
                                "1500 <Link>  74:86:7a:d0:13:c0 2025726     4 1065503     1     5"),
                        ifconfig(name, "8843<UP,BROADCAST,RUNNING,SIMPLEX,MULTICAST>", "description: uplink",
                                "media: Ethernet autoselect (1000baseT full-duplex,rxpause,txpause)", "status: active"),
                        1234L));
        assertThat(nif.getBytesRecv(), is(386_813_736L));
        assertThat(nif.getBytesSent(), is(849_298_713L));
        assertThat(nif.getPacketsRecv(), is(2_025_726L));
        assertThat(nif.getPacketsSent(), is(1_065_503L));
        assertThat(nif.getInErrors(), is(4L));
        assertThat(nif.getOutErrors(), is(1L));
        assertThat(nif.getCollisions(), is(5L));
        assertThat(nif.getInDrops(), is(0L));
        assertThat(nif.getSpeed(), is(1_000_000_000L));
        assertThat(nif.getIfAlias(), is("uplink"));
        assertThat(nif.getIfOperStatus(), is(IfOperStatus.UP));
    }

    @Test
    void testSnapshotAppliesNetBsdColumns() throws InstantiationException, SocketException {
        // NetBSD's second netstat names the error columns as FreeBSD does, but the collision column as OpenBSD does
        NetworkInterface netint = loopback();
        String name = netint.getName();
        NetworkIF nif = new BsdNetworkIF(netint,
                new BsdNetworkIF.Snapshot(
                        netstat(name, "Mtu Network Address               Ibytes     Obytes",
                                "1500 <Link>  00:15:5d:c4:00:28 41805596427 2776794699"),
                        netstat(name, "Mtu Network Address              Ipkts Ierrs    Opkts Oerrs Colls",
                                "1500 <Link>  00:15:5d:c4:00:28 382985910   255 14159555     6     8"),
                        ifconfig(name, "0x8843<UP,BROADCAST,RUNNING,SIMPLEX,MULTICAST>", "description: \"uplink\"",
                                "status: active"),
                        1234L));
        assertThat(nif.getBytesRecv(), is(41_805_596_427L));
        assertThat(nif.getPacketsRecv(), is(382_985_910L));
        assertThat(nif.getPacketsSent(), is(14_159_555L));
        assertThat(nif.getInErrors(), is(255L));
        assertThat(nif.getOutErrors(), is(6L));
        assertThat(nif.getCollisions(), is(8L));
        assertThat(nif.getInDrops(), is(0L));
        // A virtio interface prints no media line
        assertThat(nif.getSpeed(), is(0L));
        assertThat(nif.getIfAlias(), is("uplink"));
        assertThat(nif.getIfOperStatus(), is(IfOperStatus.UP));
    }

    /** The test host's loopback interface, standing in for a BSD interface of the same name. */
    private static NetworkInterface loopback() throws SocketException {
        NetworkInterface netint = NetworkInterface.getByInetAddress(InetAddress.getLoopbackAddress());
        assertNotNull(netint);
        return netint;
    }

    /**
     * Builds {@code netstat -i} output for one interface. The Name column is padded wider than the name, so the name
     * reads as printed whole, whatever the test host calls its loopback.
     */
    private static List<String> netstat(String name, String header, String... rows) {
        int width = Math.max(name.length(), "Name".length()) + 2;
        List<String> lines = new ArrayList<>();
        lines.add("Name" + " ".repeat(width - "Name".length()) + header);
        for (String row : rows) {
            lines.add(name + "  " + row);
        }
        return lines;
    }

    /** Builds {@code ifconfig -a} output for one interface. */
    private static List<String> ifconfig(String name, String flags, String... lines) {
        List<String> ifconfig = new ArrayList<>();
        ifconfig.add(name + ": flags=" + flags + " mtu 1500");
        for (String line : lines) {
            ifconfig.add("\t" + line);
        }
        return ifconfig;
    }
}
