/*
 * Copyright 2020-2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.hardware.common.platform.linux;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.function.ToLongFunction;

import org.jspecify.annotations.Nullable;

import oshi.annotation.concurrent.ThreadSafe;
import oshi.hardware.GraphicsCard;
import oshi.hardware.common.AbstractGraphicsCard;
import oshi.util.Constants;
import oshi.util.ExecutingCommand;
import oshi.util.FileUtil;
import oshi.util.ParseUtil;
import oshi.util.driver.linux.Devicetree;
import oshi.util.linux.UdevData;
import oshi.util.tuples.Pair;
import oshi.util.tuples.Triplet;

/**
 * Graphics card info obtained by lspci or lshw, or from the DRM devices in sysfs where neither is installed, with
 * dynamic metrics from sysfs DRM driver files.
 */
@ThreadSafe
public abstract class LinuxGraphicsCard extends AbstractGraphicsCard {

    /** A DRM card's underlying device, and a PCI device's ID, both under the name {@code device}. */
    private static final String DEVICE = "/device";

    private static final String DRM_PATH = "/sys/class/drm/";

    // sysfs path for this card's device directory, e.g. /sys/class/drm/card0/device
    // Empty string if this card has no associated DRM sysfs entry.
    private final String drmDevicePath;

    // Driver name detected from the sysfs driver symlink, e.g. "amdgpu", "i915", "xe", "nvidia"
    private final String driverName;

    // PCI bus ID string for NVML correlation, e.g. "0000:01:00.0". Empty if unknown.
    private final String pciBusId;

    /**
     * Constructor for LinuxGraphicsCard
     *
     * @param name          The name
     * @param deviceId      The device ID
     * @param vendor        The vendor
     * @param versionInfo   The version info
     * @param vram          The VRAM
     * @param drmDevicePath sysfs device path for this card, or empty string if unavailable
     * @param driverName    driver name (e.g. "amdgpu"), or empty string if unknown
     * @param pciBusId      PCI bus ID for NVML correlation, or empty string if unknown
     */
    protected LinuxGraphicsCard(String name, String deviceId, String vendor, String versionInfo, long vram,
            String drmDevicePath, String driverName, String pciBusId) {
        super(name, deviceId, vendor, versionInfo, vram);
        this.drmDevicePath = drmDevicePath;
        this.driverName = driverName;
        this.pciBusId = pciBusId;
    }

    /**
     * Returns the sysfs device path.
     *
     * @return sysfs device path
     */
    protected String getDrmDevicePath() {
        return drmDevicePath;
    }

    /**
     * Returns the driver name.
     *
     * @return driver name
     */
    protected String getDriverName() {
        return driverName;
    }

    /**
     * Returns the PCI bus ID.
     *
     * @return PCI bus ID
     */
    protected String getPciBusId() {
        return pciBusId;
    }

    /**
     * Parsed graphics card attributes used to construct concrete subclass instances.
     */
    public static class Attrs {
        private final String name;
        private final String deviceId;
        private final String vendor;
        private final String versionInfo;
        private final long vram;
        private final String drmDevicePath;
        private final String driverName;
        private final String pciBusId;

        Attrs(String name, String deviceId, String vendor, String versionInfo, long vram, String drmDevicePath,
                String driverName, String pciBusId) {
            this.name = name;
            this.deviceId = deviceId;
            this.vendor = vendor;
            this.versionInfo = versionInfo;
            this.vram = vram;
            this.drmDevicePath = drmDevicePath;
            this.driverName = driverName;
            this.pciBusId = pciBusId;
        }

        /**
         * Gets the name.
         *
         * @return the name
         */
        public String getName() {
            return name;
        }

        /**
         * Gets the device ID.
         *
         * @return the device ID
         */
        public String getDeviceId() {
            return deviceId;
        }

        /**
         * Gets the vendor.
         *
         * @return the vendor
         */
        public String getVendor() {
            return vendor;
        }

        /**
         * Gets the version info.
         *
         * @return the version info
         */
        public String getVersionInfo() {
            return versionInfo;
        }

        /**
         * Gets the VRAM in bytes.
         *
         * @return the VRAM in bytes
         */
        public long getVram() {
            return vram;
        }

        /**
         * Gets the DRM device path.
         *
         * @return the DRM device path
         */
        public String getDrmDevicePath() {
            return drmDevicePath;
        }

        /**
         * Gets the driver name.
         *
         * @return the driver name
         */
        public String getDriverName() {
            return driverName;
        }

        /**
         * Gets the PCI bus ID.
         *
         * @return the PCI bus ID
         */
        public String getPciBusId() {
            return pciBusId;
        }
    }

    /**
     * Returns the total VRAM for a card from sysfs when the driver publishes it, falling back to the size parsed from
     * lspci or lshw.
     *
     * <p>
     * The lspci and lshw values are memory BAR sizes, which are the aperture the card exposes to the host rather than
     * the memory it has. amdgpu publishes the real total, so read that when it is there. NVML takes precedence on
     * NVIDIA cards, so a backend that has an NVML lookup calls this only after that lookup comes back empty.
     *
     * @param attrs the parsed attributes for the card
     * @return VRAM in bytes, or 0 if no source reported it
     */
    protected static long vramTotal(Attrs attrs) {
        if (!attrs.getDrmDevicePath().isEmpty() && "amdgpu".equals(attrs.getDriverName().toLowerCase(Locale.ROOT))) {
            long total = FileUtil.getLongFromFile(attrs.getDrmDevicePath() + "/mem_info_vram_total", -1L);
            if (total > 0) {
                return total;
            }
        }
        return attrs.getVram();
    }

    /**
     * Queries graphics cards from lspci/lshw and constructs instances using the provided factory.
     *
     * @param factory function that creates a concrete {@link GraphicsCard} from parsed attributes
     * @return list of graphics cards
     */
    public static List<GraphicsCard> getGraphicsCards(Function<Attrs, GraphicsCard> factory) {
        List<GraphicsCard> cardList = getGraphicsCardsFromLspci(factory);
        if (cardList.isEmpty()) {
            cardList = getGraphicsCardsFromLshw(factory);
        }
        if (cardList.isEmpty()) {
            cardList = getGraphicsCardsFromDrm(factory, DRM_PATH, UdevData.RUN_UDEV_DATA);
        }
        return cardList;
    }

    /**
     * Lists the graphics cards the kernel's DRM subsystem drives, for hosts with neither lspci nor lshw, and for the
     * GPUs of an ARM system-on-chip, which are not PCI devices. A PCI card is named from udev's hardware database, as
     * lspci would name it; a system-on-chip GPU by its devicetree {@code compatible} string.
     *
     * @param factory     function that creates a concrete {@link GraphicsCard} from parsed attributes
     * @param drmPath     the DRM class directory, ending in a slash
     * @param udevDataDir the udev database directory, ending in a slash
     * @return list of graphics cards
     */
    static List<GraphicsCard> getGraphicsCardsFromDrm(Function<Attrs, GraphicsCard> factory, String drmPath,
            String udevDataDir) {
        List<GraphicsCard> cardList = new ArrayList<>();
        File[] cards = new File(drmPath).listFiles(f -> f.getName().matches("card\\d+"));
        if (cards == null) {
            return cardList;
        }
        Arrays.sort(cards, Comparator.comparingInt(f -> ParseUtil.getFirstIntValue(f.getName())));
        for (File card : cards) {
            String devicePath = card.getAbsolutePath() + DEVICE;
            String driver = readDriverName(devicePath + "/driver");
            // simpledrm only drives the framebuffer the firmware left behind
            if (driver.isEmpty() || "simple-framebuffer".equals(driver) || "simpledrm".equals(driver)) {
                continue;
            }
            Map<String, String> uevent = FileUtil.getKeyValueMapFromFile(devicePath + "/uevent", "=");
            String slot = uevent.getOrDefault("PCI_SLOT_NAME", "");
            String name = Constants.UNKNOWN;
            String deviceId = Constants.UNKNOWN;
            String vendor = Constants.UNKNOWN;
            String versionInfo = Constants.UNKNOWN;
            if (!slot.isEmpty()) {
                Map<String, String> udev = UdevData.queryDevice(udevDataDir, "pci", slot);
                String vendorId = FileUtil.getStringFromFile(devicePath + "/vendor").trim();
                deviceId = ParseUtil.getStringValueOrUnknown(FileUtil.getStringFromFile(devicePath + DEVICE).trim());
                name = ParseUtil.getStringValueOrUnknown(udev.get("ID_MODEL_FROM_DATABASE"));
                String vendorName = ParseUtil.getStringValueOrEmpty(udev.get("ID_VENDOR_FROM_DATABASE")).trim();
                if (!vendorName.isEmpty()) {
                    vendor = vendorId.isEmpty() ? vendorName : vendorName + " (" + vendorId + ")";
                } else {
                    vendor = ParseUtil.getStringValueOrUnknown(vendorId);
                }
                String revision = FileUtil.getStringFromFile(devicePath + "/revision").trim();
                if (revision.startsWith("0x")) {
                    versionInfo = "Rev:\t" + revision.substring(2);
                }
            } else {
                String compatible = ParseUtil.getStringValueOrEmpty(uevent.get("OF_COMPATIBLE_0")).trim();
                if (!compatible.isEmpty()) {
                    name = compatible;
                    vendor = ParseUtil.getStringValueOrUnknown(Devicetree.queryVendor(compatible));
                }
            }
            cardList.add(factory.apply(new Attrs(name, deviceId, vendor, versionInfo, 0L, devicePath, driver, slot)));
        }
        return cardList;
    }

    // Faster, use as primary
    private static List<GraphicsCard> getGraphicsCardsFromLspci(Function<Attrs, GraphicsCard> factory) {
        return getGraphicsCardsFromLspci(ExecutingCommand.runNative("lspci -vnnmm"), factory,
                slot -> queryLspciMemorySize(ExecutingCommand.runNative("lspci -v -s " + slot)),
                LinuxGraphicsCard::findDrmInfo);
    }

    /**
     * Parse graphics card information from lspci machine-readable output.
     *
     * @param lspci      output of {@code lspci -vnnmm}
     * @param factory    function that creates a concrete {@link GraphicsCard} from parsed attributes
     * @param vramLookup function to look up VRAM for a PCI slot address
     * @param drmLookup  function to look up DRM info for a PCI slot address
     * @return list of graphics cards
     */
    static List<GraphicsCard> getGraphicsCardsFromLspci(List<String> lspci, Function<Attrs, GraphicsCard> factory,
            ToLongFunction<String> vramLookup, Function<@Nullable String, Triplet<String, String, String>> drmLookup) {
        List<GraphicsCard> cardList = new ArrayList<>();
        String name = Constants.UNKNOWN;
        String deviceId = Constants.UNKNOWN;
        String vendor = Constants.UNKNOWN;
        List<String> versionInfoList = new ArrayList<>();
        boolean found = false;
        String slot = null;
        String lookupDevice = null;
        for (String line : lspci) {
            String[] split = line.trim().split(":", 2);
            String prefix = split[0];
            // Skip until we reach a display controller class
            if (prefix.equals("Class") && isDisplayClass(split.length > 1 ? split[1].trim() : "")) {
                found = true;
                lookupDevice = slot;
                name = Constants.UNKNOWN;
                deviceId = Constants.UNKNOWN;
                vendor = Constants.UNKNOWN;
                versionInfoList.clear();
            } else if (prefix.equals("Slot") && split.length > 1) {
                // Capture PCI slot address (e.g. "01:00.0") for use with lspci -s
                slot = split[1].trim();
            }
            if (found) {
                if (split.length < 2) {
                    // Save previous card
                    Triplet<String, String, String> drmInfo = drmLookup.apply(lookupDevice);
                    cardList.add(factory.apply(new Attrs(name, deviceId, vendor,
                            versionInfoList.isEmpty() ? Constants.UNKNOWN : String.join(", ", versionInfoList),
                            lookupDevice != null ? vramLookup.applyAsLong(lookupDevice) : 0L, drmInfo.getA(),
                            drmInfo.getB(), drmInfo.getC())));
                    versionInfoList.clear();
                    found = false;
                } else {
                    if (prefix.equals("Device")) {
                        Pair<String, String> pair = ParseUtil.parseLspciMachineReadable(split[1].trim());
                        if (pair != null) {
                            name = pair.getA();
                            deviceId = "0x" + pair.getB();
                        }
                    } else if (prefix.equals("Vendor")) {
                        Pair<String, String> pair = ParseUtil.parseLspciMachineReadable(split[1].trim());
                        if (pair != null) {
                            vendor = pair.getA() + " (0x" + pair.getB() + ")";
                        } else {
                            vendor = split[1].trim();
                        }
                    } else if (prefix.equals("Rev")) {
                        versionInfoList.add(line.trim());
                    }
                }
            }
        }
        // If we haven't yet written the last card do so now
        if (found) {
            Triplet<String, String, String> drmInfo = drmLookup.apply(lookupDevice);
            cardList.add(factory.apply(new Attrs(name, deviceId, vendor,
                    versionInfoList.isEmpty() ? Constants.UNKNOWN : String.join(", ", versionInfoList),
                    lookupDevice != null ? vramLookup.applyAsLong(lookupDevice) : 0L, drmInfo.getA(), drmInfo.getB(),
                    drmInfo.getC())));
        }
        return cardList;
    }

    /**
     * Parse prefetchable memory size from lspci verbose output.
     *
     * @param lspciMem output of {@code lspci -v -s <device>}
     * @return total prefetchable memory size in bytes
     */
    static long queryLspciMemorySize(List<String> lspciMem) {
        long vram = 0L;
        for (String mem : lspciMem) {
            if (mem.contains(" prefetchable")) {
                vram += ParseUtil.parseLspciMemorySize(mem);
            }
        }
        return vram;
    }

    // Slower, use as backup
    private static List<GraphicsCard> getGraphicsCardsFromLshw(Function<Attrs, GraphicsCard> factory) {
        return getGraphicsCardsFromLshw(ExecutingCommand.runPrivilegedNative("lshw -C display"), factory,
                LinuxGraphicsCard::findDrmInfo);
    }

    /**
     * Parse graphics card information from lshw output.
     *
     * @param lshw      output of {@code lshw -C display}
     * @param factory   function that creates a concrete {@link GraphicsCard} from parsed attributes
     * @param drmLookup function to look up DRM info for a PCI slot address
     * @return list of graphics cards
     */
    static List<GraphicsCard> getGraphicsCardsFromLshw(List<String> lshw, Function<Attrs, GraphicsCard> factory,
            Function<@Nullable String, Triplet<String, String, String>> drmLookup) {
        List<GraphicsCard> cardList = new ArrayList<>();
        String name = Constants.UNKNOWN;
        String deviceId = Constants.UNKNOWN;
        String vendor = Constants.UNKNOWN;
        List<String> versionInfoList = new ArrayList<>();
        long vram = 0;
        int cardNum = 0;
        String busInfo = null;
        for (String line : lshw) {
            String[] split = line.trim().split(":", 2);
            if (split[0].startsWith("*-display")) {
                // Save previous card
                if (cardNum++ > 0) {
                    Triplet<String, String, String> drmInfo = drmLookup.apply(busInfo);
                    cardList.add(factory.apply(new Attrs(name, deviceId, vendor,
                            versionInfoList.isEmpty() ? Constants.UNKNOWN : String.join(", ", versionInfoList), vram,
                            drmInfo.getA(), drmInfo.getB(), drmInfo.getC())));
                }
                name = Constants.UNKNOWN;
                deviceId = Constants.UNKNOWN;
                vendor = Constants.UNKNOWN;
                vram = 0;
                versionInfoList.clear();
                busInfo = null;
            } else if (split.length == 2) {
                String prefix = split[0];
                if (prefix.equals("product")) {
                    name = split[1].trim();
                } else if (prefix.equals("vendor")) {
                    vendor = split[1].trim();
                } else if (prefix.equals("version")) {
                    versionInfoList.add(line.trim());
                } else if (prefix.startsWith("resources")) {
                    vram = ParseUtil.parseLshwResourceString(split[1].trim());
                } else if (prefix.equals("bus info")) {
                    // lshw reports PCI slot as "pci@0000:01:00.0"; the value contains multiple
                    // colons so we locate the first colon in the original line to get the full value.
                    int colonIdx = line.indexOf(':');
                    String raw = colonIdx >= 0 ? line.substring(colonIdx + 1).trim() : "";
                    busInfo = raw.startsWith("pci@") ? raw.substring(4) : raw;
                }
            }
        }
        if (cardNum > 0) {
            Triplet<String, String, String> drmInfo = drmLookup.apply(busInfo);
            cardList.add(factory.apply(new Attrs(name, deviceId, vendor,
                    versionInfoList.isEmpty() ? Constants.UNKNOWN : String.join(", ", versionInfoList), vram,
                    drmInfo.getA(), drmInfo.getB(), drmInfo.getC())));
        }
        return cardList;
    }

    /**
     * Tests whether an lspci {@code Class:} field value denotes a display controller.
     * <p>
     * A plain substring test for "VGA" is not sufficient: PCI class 0x0000 is rendered as "Non-VGA unclassified
     * device", which contains "VGA" but is not a graphics card. When the numeric class code is present (lspci
     * {@code -nn}) it is authoritative; PCI base class 0x03 is Display controller.
     *
     * @param classValue the trimmed value of an lspci {@code Class:} line
     * @return true if the class denotes a display controller
     */
    static boolean isDisplayClass(String classValue) {
        Pair<String, String> pair = ParseUtil.parseLspciMachineReadable(classValue);
        if (pair != null && pair.getB().length() >= 2) {
            return pair.getB().startsWith("03");
        }
        return classValue.startsWith("VGA compatible controller") || classValue.startsWith("3D controller")
                || classValue.startsWith("Display controller");
    }

    /**
     * Finds the sysfs DRM device path, driver name, and PCI bus ID for a GPU by matching against the PCI slot address
     * from the uevent file under each DRM card's device directory.
     *
     * <p>
     * When {@code pciSlot} is non-null, each card's {@code device/uevent} file is read and the {@code PCI_SLOT_NAME}
     * key is compared against the supplied slot (e.g. {@code "0000:01:00.0"} or {@code "01:00.0"}, which means domain
     * {@code 0000}). The first card whose slot matches is returned. If no match is found, or if {@code pciSlot} is null
     * (lshw path), the first card with a non-empty driver symlink is returned as a best-effort fallback.
     *
     * @param pciSlot the PCI slot address from lspci (e.g. {@code "01:00.0"}), or {@code null} to use first-match
     * @return triplet of (drmDevicePath, driverName, pciBusId), all empty strings if not found
     */
    private static Triplet<String, String, String> findDrmInfo(@Nullable String pciSlot) {
        return findDrmInfo(pciSlot, DRM_PATH);
    }

    /**
     * Finds the sysfs DRM device path, driver name, and PCI bus ID for a GPU.
     *
     * @param pciSlot the PCI slot address, or {@code null} to use first-match
     * @param drmPath the base DRM sysfs directory path
     * @return triplet of (drmDevicePath, driverName, pciBusId), all empty strings if not found
     */
    static Triplet<String, String, String> findDrmInfo(@Nullable String pciSlot, String drmPath) {
        File drmDir = new File(drmPath);
        File[] cards = drmDir.listFiles(f -> f.getName().matches("card\\d+"));
        if (cards == null) {
            return new Triplet<>("", "", "");
        }
        Triplet<String, String, String> firstWithDriver = null;
        for (File card : cards) {
            String devicePath = card.getAbsolutePath() + DEVICE;
            String driver = readDriverName(devicePath + "/driver");
            if (driver.isEmpty()) {
                continue;
            }
            String slotName = readUeventValue(devicePath + "/uevent", "PCI_SLOT_NAME");
            if (firstWithDriver == null) {
                firstWithDriver = new Triplet<>(devicePath, driver, slotName);
            }
            // Attempt PCI slot match via uevent
            if (pciSlot != null && isSamePciSlot(slotName, pciSlot)) {
                return new Triplet<>(devicePath, driver, slotName);
            }
        }
        if (pciSlot != null) {
            // We had a slot to match on and no DRM card claimed it, so this card has no DRM node (e.g. a GPU bound to
            // vfio-pci). Returning another card's path would attribute that card's driver and metrics to this one.
            return new Triplet<>("", "", "");
        }
        // No slot to match on: fall back to the first card with a driver symlink
        return firstWithDriver != null ? firstWithDriver : new Triplet<>("", "", "");
    }

    /**
     * Compares a sysfs PCI slot name, which always has a domain, with one from lspci, which omits the default domain
     * {@code 0000}. A suffix match would let {@code "0001:01:00.0"} claim {@code "01:00.0"} on a multi-domain host.
     *
     * @param slotName the {@code PCI_SLOT_NAME} from sysfs, e.g. {@code "0000:01:00.0"}
     * @param pciSlot  the slot from lspci or lshw, e.g. {@code "01:00.0"} or {@code "0001:01:00.0"}
     * @return whether both name the same device
     */
    static boolean isSamePciSlot(String slotName, String pciSlot) {
        boolean hasDomain = pciSlot.indexOf(':') != pciSlot.lastIndexOf(':');
        return slotName.equalsIgnoreCase(hasDomain ? pciSlot : "0000:" + pciSlot);
    }

    /**
     * Reads a key=value entry from a sysfs uevent file.
     *
     * @param ueventPath absolute path to the uevent file
     * @param key        the key to look up (e.g. {@code "PCI_SLOT_NAME"})
     * @return the value string, or empty string if not found
     */
    static String readUeventValue(String ueventPath, String key) {
        List<String> lines = FileUtil.readFile(ueventPath);
        String prefix = key + "=";
        for (String line : lines) {
            if (line.startsWith(prefix)) {
                return line.substring(prefix.length()).trim();
            }
        }
        return "";
    }

    static String readDriverName(String driverSymlink) {
        String target = FileUtil.readSymlinkTarget(new File(driverSymlink));
        if (target == null || target.isEmpty()) {
            return "";
        }
        // The symlink target resolves to a driver directory,
        // e.g. "../../../bus/pci/drivers/amdgpu"; the last path segment is the driver name.
        String name = FileUtil.getFileName(target);
        return name.isEmpty() ? target : name;
    }
}
