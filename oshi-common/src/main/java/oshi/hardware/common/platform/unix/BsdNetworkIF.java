/*
 * Copyright 2021-2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.hardware.common.platform.unix;

import java.net.NetworkInterface;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import oshi.annotation.concurrent.Immutable;
import oshi.annotation.concurrent.ThreadSafe;
import oshi.hardware.NetworkIF;
import oshi.hardware.common.AbstractNetworkIF;
import oshi.util.ExecutingCommand;
import oshi.util.ParseUtil;
import oshi.util.driver.unix.Ifconfig;

/**
 * BsdNetworkIF applicable to FreeBSD, DragonFly BSD, NetBSD and OpenBSD.
 */
@ThreadSafe
public final class BsdNetworkIF extends AbstractNetworkIF {

    // The rate of an Ethernet media type (1000baseT, 10Gbase-T, 2500Base-T) or a wireless one (OFDM/54Mbps)
    // The lookbehind stops find() from retrying inside a number, so the scan stays linear
    private static final String MEDIA_RATE = "(?i)(?<!\\d)(\\d++(?:\\.\\d++)?+)";
    private static final String MEDIA_UNIT = "([GM]?+)(?:base|bps)";
    private static final String DESCRIPTION = "description:";
    private static final Pattern MEDIA_SPEED = Pattern.compile(MEDIA_RATE + MEDIA_UNIT); // NOSONAR java:S8786 - linear

    private volatile String ifAlias = "";
    private volatile IfOperStatus ifOperStatus = IfOperStatus.UNKNOWN;

    /**
     * Constructs a new {@code BsdNetworkIF}.
     *
     * @param netint the underlying network interface
     * @throws InstantiationException if the instance could not be constructed
     */
    public BsdNetworkIF(NetworkInterface netint) throws InstantiationException {
        super(netint);
        updateAttributes();
    }

    /**
     * Constructs a new {@code BsdNetworkIF} from command output read once for every interface, running this interface's
     * own commands only if it cannot be found there.
     *
     * @param netint   the underlying network interface
     * @param snapshot the {@code netstat} and {@code ifconfig} output for all interfaces
     * @throws InstantiationException if the instance could not be constructed
     */
    BsdNetworkIF(NetworkInterface netint, Snapshot snapshot) throws InstantiationException {
        super(netint);
        Map<String, Long> stats = snapshot.getStats(getName());
        List<String> ifconfig = snapshot.getIfconfig(getName());
        if (stats.containsKey("Ibytes") && !ifconfig.isEmpty()) {
            apply(stats, ifconfig, snapshot.timeStamp);
        } else {
            updateAttributes();
        }
    }

    /**
     * Gets all network interfaces on this machine. Each command runs once for all of them, rather than once per
     * interface.
     *
     * @param includeLocalInterfaces include local interfaces in the result
     * @return A list of {@link NetworkIF} objects representing the interfaces
     */
    public static List<NetworkIF> getNetworks(boolean includeLocalInterfaces) {
        Snapshot snapshot = Snapshot.query();
        return getNetworks(includeLocalInterfaces, netint -> new BsdNetworkIF(netint, snapshot));
    }

    @Override
    public String getIfAlias() {
        return this.ifAlias;
    }

    @Override
    public IfOperStatus getIfOperStatus() {
        return this.ifOperStatus;
    }

    @Override
    public synchronized boolean updateAttributes() {
        Map<String, Long> stats = parseNetstat(ExecutingCommand.runNative("netstat -bnI " + getName()));
        long now = System.currentTimeMillis();
        if (!stats.containsKey("Ibytes")) {
            // No update
            this.timeStamp = now;
            return false;
        }
        if (!stats.containsKey("Ipkts")) {
            // OpenBSD's and NetBSD's -b prints only the byte counts
            stats.putAll(parseNetstat(ExecutingCommand.runNative("netstat -nI " + getName())));
        }
        apply(stats, ExecutingCommand.runNative("/sbin/ifconfig " + getName()), now);
        return true;
    }

    private synchronized void apply(Map<String, Long> stats, List<String> ifconfig, long now) {
        this.timeStamp = now;
        this.bytesRecv = stats.getOrDefault("Ibytes", 0L);
        this.bytesSent = stats.getOrDefault("Obytes", 0L);
        this.packetsRecv = stats.getOrDefault("Ipkts", 0L);
        this.packetsSent = stats.getOrDefault("Opkts", 0L);
        // OpenBSD names the error columns differently, and OpenBSD and NetBSD the collision column
        this.inErrors = stats.getOrDefault("Ierrs", stats.getOrDefault("Ifail", 0L));
        this.outErrors = stats.getOrDefault("Oerrs", stats.getOrDefault("Ofail", 0L));
        this.collisions = stats.getOrDefault("Coll", stats.getOrDefault("Colls", 0L));
        this.inDrops = stats.getOrDefault("Idrop", 0L);
        this.speed = parseMediaSpeed(ifconfig);
        this.ifAlias = parseDescription(ifconfig);
        this.ifOperStatus = Ifconfig.parseOperStatus(ifconfig);
    }

    /**
     * Parses the description an administrator set with {@code ifconfig <interface> description <text>}. Package-private
     * for testing.
     * <p>
     * FreeBSD, DragonFly BSD and OpenBSD print {@code description: uplink}, and NetBSD {@code description: "uplink"}.
     *
     * @param ifconfig the lines emitted by {@code ifconfig <interface>}
     * @return the description, or an empty string if none is set
     */
    static String parseDescription(List<String> ifconfig) {
        for (String line : ifconfig) {
            String trimmed = line.trim();
            if (trimmed.startsWith(DESCRIPTION)) {
                String descr = trimmed.substring(DESCRIPTION.length()).trim();
                if (descr.length() >= 2 && descr.charAt(0) == '"' && descr.charAt(descr.length() - 1) == '"') {
                    descr = descr.substring(1, descr.length() - 1);
                }
                return descr;
            }
        }
        return "";
    }

    /**
     * Parses the link speed from the {@code media:} line of {@code ifconfig <interface>}. Package-private for testing.
     * <p>
     * The active media type is in parentheses when the interface autoselects, as in
     * {@code media: Ethernet autoselect (10Gbase-T <full-duplex>)} on FreeBSD or
     * {@code media: Ethernet autoselect (1000baseT full-duplex,rxpause,txpause)} on OpenBSD; otherwise the line names
     * the fixed media type itself. An Ethernet type gives its rate before {@code base}, in megabits unless marked
     * {@code G}, and a wireless one in {@code Mbps}. An interface with no link shows {@code (none)} or no parentheses,
     * and one without media, such as a virtio interface on NetBSD, no line at all. A fixed media type names its rate
     * whether or not anything is connected, so a {@code status:} of {@code no carrier}, or {@code no network} for a
     * wireless interface, reports 0 as well.
     *
     * @param ifconfig the lines emitted by {@code ifconfig <interface>}
     * @return the link speed in bits per second, or 0 if none is shown
     */
    static long parseMediaSpeed(List<String> ifconfig) {
        long speed = 0L;
        for (String line : ifconfig) {
            String trimmed = line.trim();
            if (trimmed.startsWith("status: no ")) {
                // "no carrier" or "no network": fixed media still names a rate with nothing plugged in
                return 0L;
            }
            if (speed == 0L && trimmed.startsWith("media:")) {
                speed = parseMediaRate(trimmed);
            }
        }
        return speed;
    }

    private static long parseMediaRate(String mediaLine) {
        String media = mediaLine;
        int open = media.indexOf('(');
        int close = media.lastIndexOf(')');
        if (open >= 0 && close > open) {
            media = media.substring(open + 1, close);
        }
        Matcher m = MEDIA_SPEED.matcher(media);
        if (m.find()) {
            double rate = ParseUtil.parseDoubleOrDefault(m.group(1), 0d);
            return (long) (rate * ("G".equalsIgnoreCase(m.group(2)) ? 1_000_000_000L : 1_000_000L));
        }
        return 0L;
    }

    /**
     * Parses the link-level row of {@code netstat -I <interface>} into its counters, keyed by column heading.
     * <p>
     * The counters follow the Name, Mtu, Network and Address columns, but which ones appear varies: FreeBSD prints an
     * Idrop column that DragonFly BSD does not, and OpenBSD and NetBSD print only the byte counts with {@code -b}. The
     * values are matched to the headings from the end of the row, because the Address column is empty on some loopback
     * rows.
     *
     * @param netstat the lines emitted by {@code netstat -I <interface>}, with or without {@code -b}
     * @return a map of column headings to counter values, empty if the output has no link-level row
     */
    static Map<String, Long> parseNetstat(List<String> netstat) {
        Map<String, Long> stats = new HashMap<>();
        if (netstat.size() < 2) {
            return stats;
        }
        String[] header = ParseUtil.whitespaces.split(netstat.get(0).trim(), -1);
        parseRow(header, ParseUtil.whitespaces.split(netstat.get(1).trim(), -1), stats);
        return stats;
    }

    /**
     * Parses one row of {@code netstat -i} output into its counters, keyed by column heading.
     *
     * @param header the heading row, split on whitespace
     * @param row    the row, split on whitespace
     * @param stats  the map to put the counters in; left unchanged if the row is too short
     */
    private static void parseRow(String[] header, String[] row, Map<String, Long> stats) {
        int firstCounter = Arrays.asList(header).indexOf("Address") + 1;
        int counters = header.length - firstCounter;
        // The row needs at least the name and every counter
        if (firstCounter == 0 || row.length <= counters) {
            return;
        }
        for (int i = 0; i < counters; i++) {
            stats.put(header[firstCounter + i],
                    ParseUtil.parseUnsignedLongOrDefault(row[row.length - counters + i], 0L));
        }
    }

    /**
     * Parses the link-level rows of {@code netstat -i} for every interface into their counters, keyed by the name
     * {@code netstat} printed. Package-private for testing.
     * <p>
     * That name may be truncated: NetBSD prints five characters and OpenBSD seven, so {@code vioif0} appears as
     * {@code vioif}; see {@link #nameWidth(List)}. A name printed on more than one link-level row cannot tell its
     * interfaces apart and is left out. OpenBSD marks a down interface's name with {@code *}, which is dropped.
     *
     * @param netstat the lines emitted by {@code netstat -i}, with or without {@code -b}
     * @return a map of printed names to maps of column headings to counter values
     */
    static Map<String, Map<String, Long>> parseNetstatAll(List<String> netstat) {
        Map<String, Map<String, Long>> rows = new HashMap<>();
        Set<String> repeated = new HashSet<>();
        if (netstat.isEmpty()) {
            return rows;
        }
        String[] header = ParseUtil.whitespaces.split(netstat.get(0).trim(), -1);
        int network = Arrays.asList(header).indexOf("Network");
        for (String line : netstat.subList(1, netstat.size())) {
            String[] row = ParseUtil.whitespaces.split(line.trim(), -1);
            if (network < 0 || row.length <= network || !row[network].startsWith("<Link")) {
                continue;
            }
            String name = row[0].endsWith("*") ? row[0].substring(0, row[0].length() - 1) : row[0];
            Map<String, Long> stats = new HashMap<>();
            parseRow(header, row, stats);
            if (rows.put(name, stats) != null) {
                repeated.add(name);
            }
        }
        rows.keySet().removeAll(repeated);
        return rows;
    }

    /**
     * Finds the width {@code netstat -i} cuts interface names to: the Name column's, which ends one space before the
     * Mtu heading. NetBSD prints five characters and OpenBSD seven. FreeBSD widens the column to fit the longest name,
     * so nothing is cut. Package-private for testing.
     *
     * @param netstat the lines emitted by {@code netstat -i}
     * @return the width, or -1 if the heading does not show it
     */
    static int nameWidth(List<String> netstat) {
        if (netstat.isEmpty() || !netstat.get(0).startsWith("Name")) {
            return -1;
        }
        return netstat.get(0).indexOf(" Mtu");
    }

    /**
     * Finds an interface's row among those {@link #parseNetstatAll(List)} parsed. A name narrower than the Name column
     * is printed whole and matched exactly. A name that fills the column may have been cut short, so its row is taken
     * only if no other interface's name begins the same way, since {@code netstat} may not have listed every interface
     * {@code ifconfig} later did. Package-private for testing.
     *
     * @param rows      the rows, keyed by printed name
     * @param name      the interface's full name
     * @param width     the width of the Name column, from {@link #nameWidth(List)}
     * @param fullNames the full names of every interface
     * @return the row's counters, or an empty map if no row is certainly this interface's
     */
    static Map<String, Long> findRow(Map<String, Map<String, Long>> rows, String name, int width,
            Collection<String> fullNames) {
        if (width <= 0 || name.length() < width) {
            // Printed whole
            Map<String, Long> exact = rows.get(name);
            return exact == null ? Collections.emptyMap() : Collections.unmodifiableMap(exact);
        }
        // A name filling the column may have been cut, so the row is this interface's only if no other name could
        // have printed the same way
        String cut = name.substring(0, width);
        Map<String, Long> found = rows.get(cut);
        if (found == null || fullNames.stream().filter(n -> n.startsWith(cut)).count() != 1) {
            return Collections.emptyMap();
        }
        return Collections.unmodifiableMap(found);
    }

    /**
     * Splits the output of {@code ifconfig -a} into each interface's lines, keyed by interface name. Package-private
     * for testing.
     *
     * @param ifconfig the lines emitted by {@code ifconfig -a}
     * @return a map of interface names to their lines, the first being the {@code name: flags=} line
     */
    static Map<String, List<String>> parseIfconfigAll(List<String> ifconfig) {
        Map<String, List<String>> blocks = new HashMap<>();
        List<String> current = null;
        for (String line : ifconfig) {
            if (!line.isEmpty() && !Character.isWhitespace(line.charAt(0))) {
                int colon = line.indexOf(':');
                if (colon > 0) {
                    current = new ArrayList<>();
                    blocks.put(line.substring(0, colon), current);
                } else {
                    current = null;
                }
            }
            if (current != null) {
                current.add(line);
            }
        }
        return blocks;
    }

    /**
     * The {@code netstat} and {@code ifconfig} output for every interface, read once for a listing.
     */
    @Immutable
    static final class Snapshot {
        private final Map<String, Map<String, Long>> bytes;
        private final int bytesWidth;
        private final Map<String, Map<String, Long>> packets;
        private final int packetsWidth;
        private final Map<String, List<String>> ifconfig;
        private final long timeStamp;

        Snapshot(List<String> netstatBytes, List<String> netstatPackets, List<String> ifconfigAll, long timeStamp) {
            this.bytes = parseNetstatAll(netstatBytes);
            this.bytesWidth = nameWidth(netstatBytes);
            this.packets = parseNetstatAll(netstatPackets);
            this.packetsWidth = nameWidth(netstatPackets);
            this.ifconfig = parseIfconfigAll(ifconfigAll);
            this.timeStamp = timeStamp;
        }

        /**
         * Runs the commands. The packet counts need their own {@code netstat} only where {@code -b} prints just the
         * byte counts, as OpenBSD and NetBSD do.
         *
         * @return the snapshot
         */
        static Snapshot query() {
            List<String> netstatBytes = ExecutingCommand.runNative("netstat -bni");
            boolean hasPackets = !netstatBytes.isEmpty() && netstatBytes.get(0).contains("Ipkts");
            List<String> netstatPackets = hasPackets ? Collections.emptyList()
                    : ExecutingCommand.runNative("netstat -ni");
            List<String> ifconfigAll = ExecutingCommand.runNative("/sbin/ifconfig -a");
            return new Snapshot(netstatBytes, netstatPackets, ifconfigAll, System.currentTimeMillis());
        }

        Map<String, Long> getStats(String name) {
            Map<String, Long> stats = new HashMap<>(findRow(this.bytes, name, this.bytesWidth, this.ifconfig.keySet()));
            if (!stats.isEmpty() && !stats.containsKey("Ipkts")) {
                Map<String, Long> pkts = findRow(this.packets, name, this.packetsWidth, this.ifconfig.keySet());
                if (pkts.isEmpty()) {
                    return new HashMap<>();
                }
                stats.putAll(pkts);
            }
            return stats;
        }

        List<String> getIfconfig(String name) {
            return this.ifconfig.getOrDefault(name, Collections.emptyList());
        }
    }
}
