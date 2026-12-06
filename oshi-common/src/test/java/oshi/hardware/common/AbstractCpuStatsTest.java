/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.hardware.common;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

class AbstractCpuStatsTest {

    private static final class CountingCpuStats extends AbstractCpuStats {
        private int releases;

        @Override
        protected long[] querySystemCpuLoadTicks() {
            return new long[] { 1L };
        }

        @Override
        protected long[][] queryProcessorCpuLoadTicks() {
            return new long[][] { { 2L } };
        }

        @Override
        protected long[] queryCurrentFreq() {
            return new long[] { 3L };
        }

        @Override
        protected long queryContextSwitches() {
            return 4L;
        }

        @Override
        protected long queryInterrupts() {
            return 5L;
        }

        @Override
        protected void release() {
            releases++;
        }
    }

    @Test
    void testReadsWhileOpen() {
        CountingCpuStats stats = new CountingCpuStats();
        assertThat(stats.isClosed(), is(false));
        assertThat(stats.getSystemCpuLoadTicks()[0], is(1L));
        assertThat(stats.getProcessorCpuLoadTicks()[0][0], is(2L));
        assertThat(stats.getCurrentFreq()[0], is(3L));
        assertThat(stats.getContextSwitches(), is(4L));
        assertThat(stats.getInterrupts(), is(5L));
        stats.close();
    }

    @Test
    void testCloseReleasesOnceAndRejectsReads() {
        CountingCpuStats stats = new CountingCpuStats();
        stats.close();
        stats.close();
        assertThat(stats.isClosed(), is(true));
        assertThat(stats.releases, is(1));
        assertThrows(IllegalStateException.class, stats::getSystemCpuLoadTicks);
        assertThrows(IllegalStateException.class, stats::getProcessorCpuLoadTicks);
        assertThrows(IllegalStateException.class, stats::getCurrentFreq);
        assertThrows(IllegalStateException.class, stats::getContextSwitches);
        assertThrows(IllegalStateException.class, stats::getInterrupts);
    }
}
