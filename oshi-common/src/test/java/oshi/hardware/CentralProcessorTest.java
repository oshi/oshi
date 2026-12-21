/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.hardware;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.notNullValue;

import org.junit.jupiter.api.Test;

import oshi.hardware.CentralProcessor.LogicalProcessor;
import oshi.hardware.CentralProcessor.PhysicalProcessor;
import oshi.hardware.CentralProcessor.ProcessorCache;
import oshi.hardware.CentralProcessor.ProcessorIdentifier;
import oshi.hardware.CentralProcessor.TickType;
import oshi.util.Constants;

class CentralProcessorTest {

    @Test
    void testLogicalProcessorThreeArg() {
        LogicalProcessor lp = new LogicalProcessor(2, 1, 0);
        assertThat(lp.getProcessorNumber(), is(2));
        assertThat(lp.getPhysicalProcessorNumber(), is(1));
        assertThat(lp.getPhysicalPackageNumber(), is(0));
        assertThat(lp.getNumaNode(), is(0));
        assertThat(lp.getProcessorGroup(), is(0));
        assertThat(lp.toString(), containsString("2"));
    }

    @Test
    void testLogicalProcessorFourArg() {
        LogicalProcessor lp = new LogicalProcessor(3, 1, 0, 1);
        assertThat(lp.getNumaNode(), is(1));
        assertThat(lp.getProcessorGroup(), is(0));
    }

    @Test
    void testLogicalProcessorFiveArg() {
        LogicalProcessor lp = new LogicalProcessor(4, 2, 1, 0, 1);
        assertThat(lp.getProcessorGroup(), is(1));
    }

    @Test
    void testPhysicalProcessorTwoArg() {
        PhysicalProcessor pp = new PhysicalProcessor(0, 1);
        assertThat(pp.getPhysicalPackageNumber(), is(0));
        assertThat(pp.getPhysicalProcessorNumber(), is(1));
        assertThat(pp.getEfficiency(), is(0));
        assertThat(pp.getIdString(), is(""));
        assertThat(pp.toString(), containsString("0/1"));
    }

    @Test
    void testPhysicalProcessorFourArg() {
        PhysicalProcessor pp = new PhysicalProcessor(1, 2, 3, "ARM Cortex-A78");
        assertThat(pp.getEfficiency(), is(3));
        assertThat(pp.getIdString(), is("ARM Cortex-A78"));
    }

    @Test
    void testProcessorCacheGetters() {
        ProcessorCache cache = new ProcessorCache(2, 8, 64, 262144, ProcessorCache.Type.UNIFIED);
        assertThat(cache.getLevel(), is((byte) 2));
        assertThat(cache.getAssociativity(), is((byte) 8));
        assertThat(cache.getLineSize(), is((short) 64));
        assertThat(cache.getCacheSize(), is(262144));
        assertThat(cache.getType(), is(ProcessorCache.Type.UNIFIED));
        assertThat(cache.toString(), containsString("L2"));
    }

    @Test
    void testProcessorCacheAssociativityIsUnsigned() {
        // The shared L3 of an IBM z16 is 180-way, which does not fit a signed byte
        ProcessorCache l3 = new ProcessorCache(3, 180, 256, 377_487_360L, ProcessorCache.Type.UNIFIED);
        assertThat(Byte.toUnsignedInt(l3.getAssociativity()), is(180));
        assertThat(l3.toString(), containsString("180-way associativity"));
        assertThat(new ProcessorCache(1, 0xFF, 64, 32768, ProcessorCache.Type.DATA).toString(),
                containsString("full associativity"));
        assertThat(new ProcessorCache(1, 0, 64, 32768, ProcessorCache.Type.DATA).toString(),
                containsString("unknown associativity"));
    }

    @Test
    void testProcessorCacheSizeClampsToIntRange() {
        // A long size past the int range is held at the maximum rather than wrapping, which would make 4 GiB + 32 KiB
        // read as 32 KiB
        ProcessorCache huge = new ProcessorCache(3, 16, 64, (4L << 30) + 32768, ProcessorCache.Type.UNIFIED);
        assertThat(huge.getCacheSize(), is(Integer.MAX_VALUE));
        ProcessorCache edge = new ProcessorCache(3, 16, 64, (long) Integer.MAX_VALUE, ProcessorCache.Type.UNIFIED);
        assertThat(edge.getCacheSize(), is(Integer.MAX_VALUE));
    }

    @Test
    void testProcessorCacheEqualsAndHashCode() {
        ProcessorCache a = new ProcessorCache(1, 4, 64, 32768, ProcessorCache.Type.DATA);
        ProcessorCache b = new ProcessorCache(1, 4, 64, 32768, ProcessorCache.Type.DATA);
        ProcessorCache c = new ProcessorCache(1, 4, 64, 32768, ProcessorCache.Type.INSTRUCTION);
        assertThat(a, is(b));
        assertThat(a.hashCode(), is(b.hashCode()));
        assertThat(a, is(not(c)));
        assertThat(a, is(not((Object) null)));
        assertThat(a, is(a));
    }

    @Test
    void testProcessorCacheTypeToString() {
        assertThat(ProcessorCache.Type.UNIFIED.toString(), is("Unified"));
        assertThat(ProcessorCache.Type.INSTRUCTION.toString(), is("Instruction"));
        assertThat(ProcessorCache.Type.DATA.toString(), is("Data"));
        assertThat(ProcessorCache.Type.TRACE.toString(), is("Trace"));
    }

    @Test
    void testProcessorIdentifier() {
        ProcessorIdentifier id = new ProcessorIdentifier("GenuineIntel", "Intel(R) Core(TM) i7 @ 3.60GHz", "6", "158",
                "10", "BFEBFBFF000906EA", true);
        assertThat(id.getVendor(), is("GenuineIntel"));
        assertThat(id.getName(), containsString("Intel"));
        assertThat(id.getFamily(), is("6"));
        assertThat(id.getModel(), is("158"));
        assertThat(id.getStepping(), is("10"));
        assertThat(id.getProcessorID(), is("BFEBFBFF000906EA"));
        assertThat(id.isCpu64bit(), is(true));
        assertThat(id.getVendorFreq(), is(3_600_000_000L));
        assertThat(id.getIdentifier(), containsString("Intel64"));
        assertThat(id.getMicroarchitecture(), is(notNullValue()));
        assertThat(id.toString(), containsString("Intel64"));
    }

    @Test
    void testProcessorIdentifierWithExplicitFreq() {
        ProcessorIdentifier id = new ProcessorIdentifier("AuthenticAMD", "AMD Ryzen 9", "25", "80", "0",
                "AABBCCDD11223344", true, 4_000_000_000L);
        assertThat(id.getVendorFreq(), is(4_000_000_000L));
    }

    /**
     * A platform-derived microarchitecture only fills a gap. An entry in the architecture table always wins, because it
     * may carry a curated name that a derivation cannot reproduce, such as the M3 Pro's.
     */
    @Test
    void testArchitectureTableWinsOverDerivedMicroarchitecture() {
        ProcessorIdentifier id = new ProcessorIdentifier("Apple Inc.", "Apple M2 Max", "0xda33d83d", "0", "0",
                "0100000cda33d83d", true, -1L, "ARM64 SoC: Derived + Value");
        assertThat(id.getMicroarchitecture(), is("ARM64 SoC: Avalanche + Blizzard"));
    }

    @Test
    void testDerivedMicroarchitectureFillsTableGap() {
        ProcessorIdentifier id = new ProcessorIdentifier("Apple Inc.", "Apple M99", "0x00000000", "0", "0",
                "0100000c00000000", true, -1L, "ARM64 SoC: Hydra + Coyote");
        assertThat("An unlisted chip is described rather than reported unknown", id.getMicroarchitecture(),
                is("ARM64 SoC: Hydra + Coyote"));
    }

    @Test
    void testArmMicroarchitectureFromPartNumber() {
        // The fields as /proc/cpuinfo gives them on a Neoverse N1: implementer, architecture, part, variant+revision
        ProcessorIdentifier id = new ProcessorIdentifier("0x41", "", "8", "0xd0c", "r3p1", "413FD0C100000000", true);
        assertThat(id.getVendor(), is("ARM"));
        assertThat(id.getIdentifier(), is("ARM Family 8 Model 0xd0c Stepping r3p1"));
        assertThat(id.getMicroarchitecture(), is("Neoverse-N1"));
    }

    @Test
    void testS390MicroarchitectureFromMachineType() {
        // The fields LinuxCentralProcessor builds from /proc/cpuinfo on a z16 KVM guest
        ProcessorIdentifier id = new ProcessorIdentifier("IBM/S390", "IBM z16", "", "3932", "", "FF12DFD83932", true);
        assertThat(id.getMicroarchitecture(), is("z16"));
        ProcessorIdentifier unknown = new ProcessorIdentifier("IBM/S390", "IBM/S390 1234", "", "1234", "", "", true);
        assertThat(unknown.getMicroarchitecture(), is(Constants.UNKNOWN));
    }

    @Test
    void testMicroarchitectureUnknownWhenTableMissesAndNothingDerived() {
        ProcessorIdentifier id = new ProcessorIdentifier("Apple Inc.", "Apple M99", "0x00000000", "0", "0",
                "0100000c00000000", true, -1L, null);
        assertThat(id.getMicroarchitecture(), is(Constants.UNKNOWN));
    }

    @Test
    void testTickTypeIndex() {
        assertThat(TickType.USER.getIndex(), is(0));
        assertThat(TickType.NICE.getIndex(), is(1));
        assertThat(TickType.SYSTEM.getIndex(), is(2));
        assertThat(TickType.IDLE.getIndex(), is(3));
        assertThat(TickType.IOWAIT.getIndex(), is(4));
        assertThat(TickType.IRQ.getIndex(), is(5));
        assertThat(TickType.SOFTIRQ.getIndex(), is(6));
        assertThat(TickType.STEAL.getIndex(), is(7));
    }
}
