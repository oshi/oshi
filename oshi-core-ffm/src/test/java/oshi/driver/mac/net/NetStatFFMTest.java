/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.driver.mac.net;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.anEmptyMap;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.net.NetworkInterface;
import java.net.SocketException;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;

import oshi.driver.common.mac.IFdata;

@EnabledOnOs(OS.MAC)
class NetStatFFMTest {
    @Test
    void testQueryIfData() {
        assertThat("IfData map should not be empty.", NetStatFFM.queryIFdata(-1), is(not(anEmptyMap())));
    }

    @Test
    void testQueryIfDataByIndex() throws SocketException {
        // The loopback interface does not come and go between the two queries, as others may
        NetworkInterface loopback = NetworkInterface.getByName("lo0");
        assumeTrue(loopback != null, "No lo0 interface");
        int index = loopback.getIndex();
        IFdata fromAll = NetStatFFM.queryIFdata(-1).get(index);
        assertNotNull(fromAll);

        Map<Integer, IFdata> one = NetStatFFM.queryIFdata(index);
        assertThat("Querying one index should return that index alone.", one.keySet(), contains(index));
        IFdata single = one.get(index);
        assertNotNull(single);
        assertThat("Interface type should match the full listing.", single.getIfType(), is(fromAll.getIfType()));
    }

    @Test
    void testQueryIfDataUnknownIndex() {
        // The kernel numbers interfaces from 1, so index 0 never names one
        assertThat("An index with no interface should return no data.", NetStatFFM.queryIFdata(0), is(anEmptyMap()));
    }
}
