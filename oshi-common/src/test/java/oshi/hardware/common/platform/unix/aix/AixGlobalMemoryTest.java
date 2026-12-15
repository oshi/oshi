/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.hardware.common.platform.unix.aix;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;

import java.util.List;

import org.junit.jupiter.api.Test;

import oshi.hardware.PhysicalMemory;
import oshi.hardware.VirtualMemory;
import oshi.util.Constants;

class AixGlobalMemoryTest {

    @Test
    void testDimmWithoutPhysicalLocationIsNotDropped() {
        List<String> fixture = List.of(//
                "Memory DIMM:", //
                "Hardware Location Code......U78AA.001.WZSG8EJ-P1-C14-C1", //
                "Part Number.................78P0555", //
                "Size........................16384", //
                "Memory DIMM:", //
                "Hardware Location Code......U78AA.001.WZSG8EJ-P1-C15-C2", //
                "Size........................8192", //
                "Physical Location: U78AA.001.WZSG8EJ-P1-C15-C2");

        List<PhysicalMemory> result = new TestAixGlobalMemory(fixture).getPhysicalMemory();

        assertThat(result, hasSize(2));
        assertThat(result.get(0).getBankLabel(), is("U78AA.001.WZSG8EJ-P1-C14-C1"));
        assertThat(result.get(0).getCapacity(), is(16384L * 1024 * 1024));
        assertThat(result.get(0).getPartNumber(), is("78P0555"));
        assertThat(result.get(1).getBankLabel(), is("U78AA.001.WZSG8EJ-P1-C15-C2"));
        assertThat(result.get(1).getCapacity(), is(8192L * 1024 * 1024));
        assertThat(result.get(1).getPartNumber(), is(Constants.UNKNOWN));
    }

    @Test
    void testTrailingDimmWithoutPhysicalLocationIsNotDropped() {
        List<String> fixture = List.of(//
                "Memory DIMM:", //
                "Hardware Location Code......U78AA.001.WZSG8EJ-P2-C1", //
                "Size........................4096");

        List<PhysicalMemory> result = new TestAixGlobalMemory(fixture).getPhysicalMemory();

        assertThat(result, hasSize(1));
        assertThat(result.get(0).getBankLabel(), is("U78AA.001.WZSG8EJ-P2-C1"));
        assertThat(result.get(0).getCapacity(), is(4096L * 1024 * 1024));
    }

    @Test
    void testDimmFlushedBeforeMemoryModule() {
        List<String> fixture = List.of(//
                "Memory DIMM:", //
                "Hardware Location Code......U78AA.001.WZSG8EJ-P3-C1", //
                "Part Number.................78P0556", //
                "Size........................4096", //
                "memory-module", //
                "Node: N1", //
                "Physical Location: U78AA.001.WZSG8EJ-P3-C2", //
                "Size........................8192", //
                "Hardware Location Code......U78AA.001.WZSG8EJ-P3-C2");

        List<PhysicalMemory> result = new TestAixGlobalMemory(fixture).getPhysicalMemory();

        assertThat(result, hasSize(2));
        assertThat(result.get(0).getBankLabel(), is("U78AA.001.WZSG8EJ-P3-C1"));
        assertThat(result.get(0).getCapacity(), is(4096L * 1024 * 1024));
        assertThat(result.get(0).getPartNumber(), is("78P0556"));
        assertThat(result.get(1).getBankLabel(), is("N1/U78AA.001.WZSG8EJ-P3-C2"));
        assertThat(result.get(1).getCapacity(), is(8192L * 1024 * 1024));
    }

    @Test
    void testDimmFlushedBeforeNonMemoryBlock() {
        List<String> fixture = List.of(//
                "Memory DIMM:", //
                "Hardware Location Code......U78CB.001.WZS06R8-P1-C31", //
                "FRU Number..................00VK302", //
                "Part Number.................00VK302", //
                "Size........................0065536", //
                "10-WAY PROC CUOD:", //
                "Hardware Location Code......U78CB.001.WZS06R8-P1-C32", //
                "FRU Number..................00FX518", //
                "Part Number.................00FX740", //
                "Physical Location: U78CB.001.WZS06R8-P1-C32");

        List<PhysicalMemory> result = new TestAixGlobalMemory(fixture).getPhysicalMemory();

        assertThat(result, hasSize(1));
        assertThat(result.get(0).getBankLabel(), is("U78CB.001.WZS06R8-P1-C31"));
        assertThat(result.get(0).getCapacity(), is(65536L * 1024 * 1024));
        assertThat(result.get(0).getPartNumber(), is("00VK302"));
    }

    @Test
    void testIncompleteMemoryModuleDoesNotConsumeNextDimm() {
        List<String> fixture = List.of(//
                "memory-module", //
                "Node: N1", //
                "Physical Location: U78AA.001.WZSG8EJ-P5-C1", //
                "Size........................4096", //
                "Memory DIMM:", //
                "Hardware Location Code......U78AA.001.WZSG8EJ-P5-C2", //
                "Part Number.................78P0557", //
                "Size........................8192", //
                "Physical Location: U78AA.001.WZSG8EJ-P5-C2");

        List<PhysicalMemory> result = new TestAixGlobalMemory(fixture).getPhysicalMemory();

        assertThat(result, hasSize(1));
        assertThat(result.get(0).getBankLabel(), is("U78AA.001.WZSG8EJ-P5-C2"));
        assertThat(result.get(0).getCapacity(), is(8192L * 1024 * 1024));
        assertThat(result.get(0).getPartNumber(), is("78P0557"));
    }

    @Test
    void testZeroCapacityDimmIsIgnored() {
        List<String> fixture = List.of(//
                "Memory DIMM:", //
                "Hardware Location Code......U78AA.001.WZSG8EJ-P4-C1", //
                "Memory DIMM:", //
                "Hardware Location Code......U78AA.001.WZSG8EJ-P4-C2", //
                "Size........................4096");

        List<PhysicalMemory> result = new TestAixGlobalMemory(fixture).getPhysicalMemory();

        assertThat(result, hasSize(1));
        assertThat(result.get(0).getBankLabel(), is("U78AA.001.WZSG8EJ-P4-C2"));
        assertThat(result.get(0).getCapacity(), is(4096L * 1024 * 1024));
    }

    private static final class TestAixGlobalMemory extends AixGlobalMemory {

        TestAixGlobalMemory(List<String> lscfg) {
            super(() -> lscfg);
        }

        @Override
        protected long queryRealAvail() {
            return 0L;
        }

        @Override
        protected long queryRealTotal() {
            return 0L;
        }

        @Override
        public VirtualMemory getVirtualMemory() {
            throw new UnsupportedOperationException("not exercised by this test");
        }
    }
}
