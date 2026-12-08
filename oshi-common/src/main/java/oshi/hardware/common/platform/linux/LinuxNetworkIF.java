/*
 * Copyright 2020-2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.hardware.common.platform.linux;

import java.io.File;
import java.net.NetworkInterface;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.jspecify.annotations.Nullable;

import oshi.annotation.concurrent.ThreadSafe;
import oshi.hardware.NetworkIF;
import oshi.hardware.common.AbstractNetworkIF;
import oshi.util.FileUtil;
import oshi.util.ParseUtil;
import oshi.util.Util;
import oshi.util.linux.ProcPath;
import oshi.util.linux.SysPath;
import oshi.util.linux.UdevData;

/**
 * LinuxNetworks class.
 */
@ThreadSafe
public abstract class LinuxNetworkIF extends AbstractNetworkIF {

    private static final int PROC_NET_DEV_FIELDS = 16;
    // Indices of the /proc/net/dev counters used
    private static final int RX_BYTES = 0;
    private static final int RX_PACKETS = 1;
    private static final int RX_ERRS = 2;
    private static final int TX_BYTES = 8;
    private static final int TX_PACKETS = 9;
    private static final int TX_ERRS = 10;
    private static final int TX_COLLS = 13;

    private volatile int ifType;
    private volatile boolean connectorPresent;
    private volatile String ifAlias = "";
    private volatile IfOperStatus ifOperStatus = IfOperStatus.UNKNOWN;

    /**
     * Creates a LinuxNetworkIF.
     *
     * @param netint     the network interface
     * @param model      the model string
     * @param procNetDev every interface's counters from {@code /proc/net/dev}, read once for the whole list
     * @throws InstantiationException if the interface cannot be instantiated
     */
    protected LinuxNetworkIF(NetworkInterface netint, String model, ProcNetDev procNetDev)
            throws InstantiationException {
        super(netint, model);
        updateAttributes(procNetDev);
    }

    /**
     * Every interface's counters from one read of {@code /proc/net/dev}, and when it was read.
     */
    protected static final class ProcNetDev {
        private final long timeStamp;
        private final Map<String, long[]> counters;

        private ProcNetDev(long timeStamp, Map<String, long[]> counters) {
            this.timeStamp = timeStamp;
            this.counters = counters;
        }
    }

    /**
     * Creates a platform-specific {@link LinuxNetworkIF} from a {@link NetworkInterface} and the counters of every
     * interface.
     */
    @FunctionalInterface
    protected interface LinuxNetworkIFFactory {
        /**
         * Creates an interface.
         *
         * @param netint     the network interface
         * @param procNetDev every interface's counters from {@code /proc/net/dev}
         * @return the interface
         * @throws InstantiationException if the interface cannot be instantiated
         */
        NetworkIF create(NetworkInterface netint, ProcNetDev procNetDev) throws InstantiationException;
    }

    /**
     * Gets the network interfaces, reading {@code /proc/net/dev} once for all of them.
     *
     * @param includeLocalInterfaces include local interfaces in the result
     * @param factory                creates each interface
     * @return the interfaces
     */
    protected static List<NetworkIF> getNetworks(boolean includeLocalInterfaces, LinuxNetworkIFFactory factory) {
        ProcNetDev procNetDev = queryProcNetDev();
        return getNetworks(includeLocalInterfaces, netint -> factory.create(netint, procNetDev));
    }

    /**
     * Reads the vendor and model that udev's hardware database assigned to an interface, from the udev database rather
     * than libudev. The kernel's own {@code uevent} file never carries these {@code *_FROM_DATABASE} properties; udev
     * adds them.
     *
     * @param name the interface name
     * @return vendor + model string, or the interface name if udev has no record
     */
    protected static String queryIfModelFromUdevData(String name) {
        return queryIfModelFromUdevData(name, SysPath.NET, UdevData.RUN_UDEV_DATA);
    }

    /**
     * Reads an interface's vendor and model from the given sysfs and udev database directories. Package-private for
     * testing.
     *
     * @param name        the interface name
     * @param netPath     the sysfs network class directory, ending in a slash
     * @param udevDataDir the udev database directory, ending in a slash
     * @return vendor + model string, or the interface name if udev has no record
     */
    static String queryIfModelFromUdevData(String name, String netPath, String udevDataDir) {
        int ifindex = ParseUtil.parseIntOrDefault(FileUtil.getStringFromFile(netPath + name + "/ifindex").trim(), 0);
        Map<String, String> properties = UdevData.queryNetworkInterface(udevDataDir, ifindex);
        return formatModel(properties.get("ID_VENDOR_FROM_DATABASE"), properties.get("ID_MODEL_FROM_DATABASE"), name);
    }

    /**
     * Formats a vendor/model pair into a display string, falling back to the interface name when no model is present.
     *
     * @param vendor   the vendor string, may be {@code null} or blank
     * @param model    the model string, may be {@code null} or blank
     * @param fallback the value to return when {@code model} is blank (typically the interface name)
     * @return {@code "vendor model"}, {@code "model"}, or {@code fallback}
     */
    protected static String formatModel(@Nullable String vendor, @Nullable String model, String fallback) {
        if (model == null || model.isEmpty()) {
            return fallback;
        }
        return Util.isBlank(vendor) ? model : vendor + " " + model;
    }

    @Override
    public int getIfType() {
        return this.ifType;
    }

    @Override
    public boolean isConnectorPresent() {
        return this.connectorPresent;
    }

    @Override
    public String getIfAlias() {
        return ifAlias;
    }

    @Override
    public IfOperStatus getIfOperStatus() {
        return ifOperStatus;
    }

    @Override
    public synchronized boolean updateAttributes() {
        return updateAttributes(queryProcNetDev());
    }

    private synchronized boolean updateAttributes(ProcNetDev procNetDev) {
        String name = SysPath.NET + getName();
        try {
            File ifDir = new File(name + "/statistics");
            if (!ifDir.isDirectory()) {
                return false;
            }
        } catch (SecurityException e) {
            return false;
        }

        this.ifType = FileUtil.getIntFromFile(name + "/type");
        this.connectorPresent = FileUtil.getIntFromFile(name + "/carrier") > 0;
        // One row of /proc/net/dev replaces seven of sysfs's per-counter files
        long[] counters = procNetDev.counters.get(getName());
        if (counters != null) {
            // The counters are as of the read, which a list shares
            this.timeStamp = procNetDev.timeStamp;
            this.bytesRecv = counters[RX_BYTES];
            this.packetsRecv = counters[RX_PACKETS];
            this.inErrors = counters[RX_ERRS];
            this.bytesSent = counters[TX_BYTES];
            this.packetsSent = counters[TX_PACKETS];
            this.outErrors = counters[TX_ERRS];
            this.collisions = counters[TX_COLLS];
        } else {
            this.timeStamp = System.currentTimeMillis();
            this.bytesSent = FileUtil.getUnsignedLongFromFile(name + "/statistics/tx_bytes");
            this.bytesRecv = FileUtil.getUnsignedLongFromFile(name + "/statistics/rx_bytes");
            this.packetsSent = FileUtil.getUnsignedLongFromFile(name + "/statistics/tx_packets");
            this.packetsRecv = FileUtil.getUnsignedLongFromFile(name + "/statistics/rx_packets");
            this.outErrors = FileUtil.getUnsignedLongFromFile(name + "/statistics/tx_errors");
            this.inErrors = FileUtil.getUnsignedLongFromFile(name + "/statistics/rx_errors");
            this.collisions = FileUtil.getUnsignedLongFromFile(name + "/statistics/collisions");
        }
        // Not from /proc/net/dev, whose drop column adds rx_missed_errors to rx_dropped
        this.inDrops = FileUtil.getUnsignedLongFromFile(name + "/statistics/rx_dropped");
        long speedMbps = FileUtil.getUnsignedLongFromFile(name + "/speed");
        // speed may be -1 from file.
        this.speed = speedMbps < 0 ? 0 : speedMbps * 1000000L;
        this.ifAlias = FileUtil.getStringFromFile(name + "/ifalias");
        this.ifOperStatus = parseIfOperStatus(FileUtil.getStringFromFile(name + "/operstate"));

        return true;
    }

    private static ProcNetDev queryProcNetDev() {
        long timeStamp = System.currentTimeMillis();
        return new ProcNetDev(timeStamp, parseProcNetDev(FileUtil.readFile(ProcPath.NET_DEV, false)));
    }

    /**
     * Parses every interface's counters from the contents of {@code /proc/net/dev}. Package-private for testing.
     * <p>
     * After two header lines, each line is the interface name, a colon, eight receive counters (bytes, packets, errs,
     * drop, fifo, frame, compressed, multicast) and eight transmit counters (bytes, packets, errs, drop, fifo, colls,
     * carrier, compressed). Older kernels print no space after the colon.
     *
     * @param lines the lines of {@code /proc/net/dev}
     * @return the sixteen counters of each interface in file order, keyed by interface name
     */
    static Map<String, long[]> parseProcNetDev(List<String> lines) {
        Map<String, long[]> procNetDev = new HashMap<>();
        for (String line : lines) {
            int colon = line.indexOf(':');
            if (colon <= 0) {
                continue;
            }
            String[] fields = ParseUtil.whitespaces.split(line.substring(colon + 1).trim(), -1);
            if (fields.length >= PROC_NET_DEV_FIELDS) {
                long[] counters = new long[PROC_NET_DEV_FIELDS];
                for (int i = 0; i < PROC_NET_DEV_FIELDS; i++) {
                    counters[i] = ParseUtil.parseUnsignedLongOrDefault(fields[i], 0L);
                }
                procNetDev.put(line.substring(0, colon).trim(), counters);
            }
        }
        return procNetDev;
    }

    /**
     * Parses the operational status from a sysfs operstate string.
     *
     * @param operState the operstate string
     * @return the parsed IfOperStatus
     */
    protected static IfOperStatus parseIfOperStatus(String operState) {
        switch (operState) {
            case "up":
                return IfOperStatus.UP;
            case "down":
                return IfOperStatus.DOWN;
            case "testing":
                return IfOperStatus.TESTING;
            case "dormant":
                return IfOperStatus.DORMANT;
            case "notpresent":
                return IfOperStatus.NOT_PRESENT;
            case "lowerlayerdown":
                return IfOperStatus.LOWER_LAYER_DOWN;
            case "unknown":
            default:
                return IfOperStatus.UNKNOWN;
        }
    }
}
