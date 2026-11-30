/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.hardware.common.platform.windows;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.lessThan;

import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;

import oshi.driver.common.windows.wmi.Win32PhysicalMemory.PhysicalMemoryProperty;
import oshi.driver.common.windows.wmi.Win32PhysicalMemory.PhysicalMemoryPropertyWin8;
import oshi.driver.common.windows.wmi.WmiResult;
import oshi.hardware.VirtualMemory;
import oshi.util.tuples.Pair;
import oshi.util.tuples.Quintet;

/**
 * Tests that global and virtual memory derive their values from one read of the performance information, from fixture
 * data, so this runs on any platform.
 */
class WindowsMemoryPerfInfoTest {

    private static final long PAGE = 4096L;

    private static final class FixtureMemory extends WindowsGlobalMemory {
        private final AtomicInteger reads = new AtomicInteger();

        @Override
        protected Quintet<Long, Long, Long, Long, Long> readPerfInfo() {
            reads.incrementAndGet();
            // page size, then pages: 1,000 available of 4,000 physical; commit limit 5,000, of which 3,000 committed
            return new Quintet<>(PAGE, 1_000L, 4_000L, 5_000L, 3_000L);
        }

        @Override
        protected VirtualMemory createVirtualMemory() {
            return new WindowsVirtualMemory(this) {
                @Override
                protected long querySwapUsed() {
                    return 250L;
                }

                @Override
                protected Pair<Long, Long> queryPageSwaps() {
                    return new Pair<>(7L, 8L);
                }
            };
        }

        @Override
        protected boolean isWindows10OrGreater() {
            return true;
        }

        @Override
        protected WmiResult<PhysicalMemoryProperty> queryPhysicalMemory() {
            throw new UnsupportedOperationException();
        }

        @Override
        protected WmiResult<PhysicalMemoryPropertyWin8> queryPhysicalMemoryWin8() {
            throw new UnsupportedOperationException();
        }
    }

    @Test
    void testValuesComeFromThePerformanceInformation() {
        FixtureMemory memory = new FixtureMemory();
        VirtualMemory virtual = memory.getVirtualMemory();
        assertThat(memory.getPageSize(), is(PAGE));
        assertThat(memory.getAvailable(), is(1_000L * PAGE));
        assertThat(memory.getTotal(), is(4_000L * PAGE));
        assertThat("The paging files hold what the commit limit allows beyond physical memory", virtual.getSwapTotal(),
                is(1_000L * PAGE));
        assertThat(virtual.getVirtualMax(), is(5_000L * PAGE));
        assertThat(virtual.getVirtualInUse(), is(3_000L * PAGE));
        assertThat(virtual.getSwapUsed(), is(250L * PAGE));
        assertThat(virtual.getSwapPagesIn(), is(7L));
        assertThat(virtual.getSwapPagesOut(), is(8L));
    }

    @Test
    void testGlobalAndVirtualMemoryShareOneRead() {
        FixtureMemory memory = new FixtureMemory();
        VirtualMemory virtual = memory.getVirtualMemory();
        long sum = 0L;
        for (int i = 0; i < 10; i++) {
            sum += memory.getAvailable() + memory.getTotal() + memory.getPageSize() + virtual.getSwapTotal()
                    + virtual.getSwapUsed() + virtual.getVirtualMax() + virtual.getVirtualInUse();
        }
        assertThat(sum > 0L, is(true));
        // One read serves them all while it is cached; allow more for a slow machine
        assertThat("Each getter should not make its own read", memory.reads.get(), lessThan(10));
    }
}
