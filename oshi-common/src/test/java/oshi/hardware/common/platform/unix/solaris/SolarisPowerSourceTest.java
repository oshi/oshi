/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.hardware.common.platform.unix.solaris;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.closeTo;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;

import java.util.Collections;
import java.util.List;

import org.junit.jupiter.api.Test;

import oshi.hardware.PowerSource;
import oshi.hardware.PowerSource.CapacityUnits;
import oshi.hardware.common.platform.unix.solaris.SolarisPowerSource.BatteryReadings;

/**
 * Tests the {@link SolarisPowerSource} battery math on constructed kstat readings.
 */
class SolarisPowerSourceTest {

    private static List<PowerSource> build(BatteryReadings readings) {
        return SolarisPowerSource.buildPowerSources("BAT0", readings,
                (name, device, percent, estimated, instant, rate, voltage, amperage, online, charging, discharging,
                        units, current, max, design, cycles, chemistry, date, manufacturer, serial,
                        temperature) -> new SolarisPowerSource(name, device, percent, estimated, instant, rate, voltage,
                                amperage, online, charging, discharging, units, current, max, design, cycles, chemistry,
                                date, manufacturer, serial, temperature) {
                            @Override
                            protected List<PowerSource> queryPowerSources() {
                                return Collections.emptyList();
                            }
                        });
    }

    @Test
    void testNoBatteryKstatsMeansNoPowerSource() {
        // A machine with no battery, such as a SPARC server, has neither the battery nor the acpi_drv kstat module
        assertThat(build(new BatteryReadings()), is(empty()));
    }

    @Test
    void testBatteryKstatsMakeOnePowerSource() {
        BatteryReadings readings = new BatteryReadings();
        readings.bstValid = true;
        readings.bstRemCap = 50_000L;
        readings.bstVoltage = 12_000L;
        List<PowerSource> sources = build(readings);
        assertThat(sources, hasSize(1));
        assertThat(sources.get(0).getName(), is("BAT0"));

        BatteryReadings infoOnly = new BatteryReadings();
        infoOnly.bifValid = true;
        infoOnly.bifDesignCap = 60_000L;
        assertThat(build(infoOnly), hasSize(1));
    }

    @Test
    void testDischargingInMilliwattHours() {
        BatteryReadings readings = new BatteryReadings();
        readings.bifValid = true;
        readings.bifUnit = 0;
        readings.bifLastCap = 50_000L;
        readings.bifDesignCap = 60_000L;
        readings.bstValid = true;
        readings.bstState = 0x1;
        readings.bstRemCap = 25_000L;
        // the kstat rate is a magnitude
        readings.bstRate = 10_000L;
        readings.bstVoltage = 12_000L;
        readings.systemPower = "battery";

        PowerSource ps = build(readings).get(0);
        assertThat(ps.getCapacityUnits(), is(CapacityUnits.MWH));
        assertThat(ps.getRemainingCapacityPercent(), closeTo(0.5, 1e-9));
        assertThat(ps.getMaxCapacity(), is(50_000));
        assertThat(ps.getDesignCapacity(), is(60_000));
        assertThat(ps.isDischarging(), is(true));
        assertThat(ps.isPowerOnLine(), is(false));
        assertThat(ps.getVoltage(), closeTo(12d, 1e-9));
        assertThat(ps.getPowerUsageRate(), closeTo(-10_000d, 1e-9));
        assertThat(ps.getAmperage(), closeTo(-10_000d / 12d, 1e-9));
        assertThat(ps.getTimeRemainingInstant(), closeTo(9000d, 1e-9));
        assertThat(ps.getTimeRemainingEstimated(), closeTo(9000d, 1e-9));
    }

    @Test
    void testChargingInMilliampHours() {
        BatteryReadings readings = new BatteryReadings();
        readings.bifValid = true;
        readings.bifUnit = 1;
        readings.bifLastCap = 4_000L;
        readings.bstValid = true;
        readings.bstState = 0x2;
        readings.bstRemCap = 1_000L;
        // a battery measured in mAh reports its rate in mA
        readings.bstRate = 1_500L;
        readings.bstVoltage = 12_000L;
        readings.systemPower = "AC";

        PowerSource ps = build(readings).get(0);
        assertThat(ps.getCapacityUnits(), is(CapacityUnits.MAH));
        assertThat(ps.isCharging(), is(true));
        assertThat(ps.isPowerOnLine(), is(true));
        assertThat(ps.getAmperage(), closeTo(1_500d, 1e-9));
        assertThat(ps.getPowerUsageRate(), closeTo(18_000d, 1e-9));
        assertThat(ps.getTimeRemainingInstant(), closeTo(7200d, 1e-9));
        assertThat(ps.getTimeRemainingEstimated(), closeTo(-2d, 1e-9));
    }

    @Test
    void testUnknownRateAndVoltage() {
        BatteryReadings readings = new BatteryReadings();
        readings.bstValid = true;
        readings.bstState = 0x1;
        readings.bstRemCap = 0xFFFFFFFFL;
        readings.bstRate = 0xFFFFFFFFL;
        readings.bstVoltage = 0xFFFFFFFFL;

        PowerSource ps = build(readings).get(0);
        assertThat(ps.getVoltage(), closeTo(-1d, 1e-9));
        assertThat(ps.getPowerUsageRate(), closeTo(0d, 1e-9));
        assertThat(ps.getAmperage(), closeTo(0d, 1e-9));
        assertThat(ps.getCurrentCapacity(), is(0));
        assertThat(ps.getTimeRemainingInstant(), closeTo(-1d, 1e-9));
        assertThat(ps.getTimeRemainingEstimated(), closeTo(-1d, 1e-9));
        // without the power kstat, only charging shows the battery is plugged in
        assertThat(ps.isPowerOnLine(), is(false));
    }

    @Test
    void testCapacityTooLargeForIntIsUnknown() {
        // The kstats are unsigned 32-bit: a last-full capacity past Integer.MAX_VALUE falls back to the design one
        BatteryReadings readings = new BatteryReadings();
        readings.bifValid = true;
        readings.bifLastCap = 0xFFFFFFFEL;
        readings.bifDesignCap = 50_000L;
        readings.bstValid = true;
        readings.bstRemCap = 25_000L;
        PowerSource ps = build(readings).get(0);
        assertThat(ps.getMaxCapacity(), is(50_000));
        assertThat(ps.getRemainingCapacityPercent(), closeTo(0.5, 1e-9));

        // and with no usable capacity at all, the percent keeps its default
        readings.bifDesignCap = 0x80000000L;
        ps = build(readings).get(0);
        assertThat(ps.getMaxCapacity(), is(1));
        assertThat(ps.getDesignCapacity(), is(1));
        assertThat(ps.getRemainingCapacityPercent(), closeTo(1d, 1e-9));
    }
}
