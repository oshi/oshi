/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.hardware.platform.mac;

import static oshi.ffm.platform.mac.SystemConfigurationFunctions.SCNetworkInterfaceCopyAll;
import static oshi.ffm.platform.mac.SystemConfigurationFunctions.SCNetworkInterfaceGetBSDName;
import static oshi.ffm.platform.mac.SystemConfigurationFunctions.SCNetworkInterfaceGetLocalizedDisplayName;
import static oshi.util.ExceptionUtil.getOrDefault;

import java.lang.foreign.MemorySegment;
import java.net.NetworkInterface;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import oshi.annotation.concurrent.ThreadSafe;
import oshi.driver.common.mac.IFdata;
import oshi.driver.mac.net.NetStatFFM;
import oshi.ffm.platform.mac.CoreFoundation.CFArrayRef;
import oshi.ffm.platform.mac.CoreFoundation.CFStringRef;
import oshi.hardware.NetworkIF;
import oshi.hardware.common.platform.mac.MacNetworkIF;

/**
 * MacNetworks FFM implementation.
 */
@ThreadSafe
public final class MacNetworkIfFFM extends MacNetworkIF {

    private static final Logger LOG = LoggerFactory.getLogger(MacNetworkIfFFM.class);

    public MacNetworkIfFFM(NetworkInterface netint, Map<Integer, IFdata> data, Map<String, String> displayNames)
            throws InstantiationException {
        super(netint, displayNames.getOrDefault(netint.getName(), netint.getName()));
        updateNetworkStats(data);
    }

    /**
     * Maps the BSD name of each interface System Configuration knows to its localized display name. One listing serves
     * every interface.
     */
    private static Map<String, String> queryIfDisplayNames() {
        Map<String, String> displayNames = new HashMap<>();
        return getOrDefault(() -> {
            MemorySegment ifArray = SCNetworkInterfaceCopyAll();
            if (ifArray.equals(MemorySegment.NULL)) {
                return displayNames;
            }
            CFArrayRef cfArray = new CFArrayRef(ifArray);
            try (cfArray) {
                int count = cfArray.getCount();
                for (int i = 0; i < count; i++) {
                    MemorySegment pNetIf = cfArray.getValueAtIndex(i);
                    MemorySegment cfNameSeg = SCNetworkInterfaceGetBSDName(pNetIf);
                    MemorySegment cfDisplayNameSeg = SCNetworkInterfaceGetLocalizedDisplayName(pNetIf);
                    if (!cfNameSeg.equals(MemorySegment.NULL) && !cfDisplayNameSeg.equals(MemorySegment.NULL)) {
                        // The first entry for a name wins, as when each interface searched the list for itself
                        displayNames.putIfAbsent(CFStringRef.stringValue(cfNameSeg),
                                CFStringRef.stringValue(cfDisplayNameSeg));
                    }
                }
            }
            return displayNames;
        }, displayNames, LOG, "Failed to query SC network interface display names");
    }

    public static List<NetworkIF> getNetworks(boolean includeLocalInterfaces) {
        Map<Integer, IFdata> data = NetStatFFM.queryIFdata(-1);
        Map<String, String> displayNames = queryIfDisplayNames();
        return getNetworks(includeLocalInterfaces, ni -> new MacNetworkIfFFM(ni, data, displayNames));
    }

    @Override
    protected Map<Integer, IFdata> queryIFdata(int index) {
        return NetStatFFM.queryIFdata(index);
    }

    @Override
    protected int queryMediaStatus(String ifName) {
        return NetStatFFM.queryMediaStatus(ifName);
    }
}
