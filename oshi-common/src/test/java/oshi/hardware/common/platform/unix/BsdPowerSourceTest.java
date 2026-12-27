/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.hardware.common.platform.unix;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.closeTo;
import static org.hamcrest.Matchers.is;

import java.util.Collections;
import java.util.List;

import org.junit.jupiter.api.Test;

import oshi.driver.common.unix.bsd.Systat;
import oshi.driver.common.unix.bsd.Systat.BatteryFields;
import oshi.hardware.PowerSource;
import oshi.hardware.PowerSource.CapacityUnits;

class BsdPowerSourceTest {

    // `systat -ab sensors` rows for an acpibat(4) battery measured in Wh: its rate sensor is a power, a magnitude in
    // W, and raw0 holds the ACPI state bits (1 = discharging). Voltage 11.10 V, rate 5.55 W, temp 30 degC,
    // remaining/full/design capacity 12/24/36 Wh -> current/max/design 12000/24000/36000 mWh.
    private static List<String> watthourRows(int state) {
        return List.of("acpibat0.volt0 11.10 V DC", "acpibat0.power0 5.55 W", "acpibat0.temp0 30.0 degC",
                "acpibat0.raw0 " + state + " raw", "acpibat0.watthour0 12.00 Wh (remaining capacity)",
                "acpibat0.watthour1 24.00 Wh (last full capacity)", "acpibat0.watthour2 36.00 Wh (design capacity)");
    }

    private static BatteryFields watthourFields(int state) {
        return Systat.parseBatteryFields("acpibat0", watthourRows(state));
    }

    // The same battery without the raw0 state sensor, so apm alone decides charging and discharging
    private static BatteryFields watthourFields() {
        return Systat.parseBatteryFields("acpibat0",
                watthourRows(0).stream().filter(line -> !line.contains("raw0")).toList());
    }

    @Test
    void testDischarging() {
        // raw0 1 (discharging); apm -b 1 (low), -a 0 (disconnected), -m 90 minutes, -l 75 percent
        PowerSource ps = BsdPowerSource.buildPowerSource("acpibat0", watthourFields(1), 1, 0, 90, 75);
        // "acpi" prefix is stripped from the name
        assertThat(ps.getName(), is("bat0"));
        assertThat(ps.isPowerOnLine(), is(false));
        assertThat(ps.isDischarging(), is(true));
        assertThat(ps.isCharging(), is(false));
        // time is in minutes -> seconds
        assertThat(ps.getTimeRemainingEstimated(), is(closeTo(60d * 90, 1e-9)));
        assertThat(ps.getTimeRemainingInstant(), is(closeTo(60d * 90, 1e-9)));
        assertThat(ps.getRemainingCapacityPercent(), is(closeTo(0.75, 1e-9)));
        // 5.55 W -> 5550 mW, negative while discharging; current from I = P/V
        assertThat(ps.getPowerUsageRate(), is(closeTo(-5550d, 1e-9)));
        assertThat(ps.getVoltage(), is(closeTo(11.10, 1e-9)));
        assertThat(ps.getAmperage(), is(closeTo(-500d, 1e-9)));
        assertThat(ps.getCurrentCapacity(), is(12000));
        assertThat(ps.getMaxCapacity(), is(24000));
        assertThat(ps.getDesignCapacity(), is(36000));
        assertThat(ps.getCapacityUnits(), is(CapacityUnits.MWH));
    }

    @Test
    void testDischargingUnknownTime() {
        // apm -b state 2 (critical); apm -m unknown -> time remaining unknown, still discharging
        PowerSource ps = BsdPowerSource.buildPowerSource("acpibat0", watthourFields(5), 2, 0, -1, 50);
        assertThat(ps.isDischarging(), is(true));
        assertThat(ps.isPowerOnLine(), is(false));
        assertThat(ps.getTimeRemainingEstimated(), is(closeTo(-1d, 1e-9)));
        assertThat(ps.getRemainingCapacityPercent(), is(closeTo(0.50, 1e-9)));
    }

    @Test
    void testCharging() {
        // raw0 2 (charging); apm -b 3 (charging), -a 1 (connected), -m 40 minutes to full
        PowerSource ps = BsdPowerSource.buildPowerSource("acpibat0", watthourFields(2), 3, 1, 40, 80);
        assertThat(ps.isPowerOnLine(), is(true));
        assertThat(ps.isCharging(), is(true));
        assertThat(ps.isDischarging(), is(false));
        assertThat(ps.getTimeRemainingInstant(), is(closeTo(60d * 40, 1e-9)));
        assertThat(ps.getTimeRemainingEstimated(), is(closeTo(-2d, 1e-9)));
        assertThat(ps.getRemainingCapacityPercent(), is(closeTo(0.80, 1e-9)));
        assertThat(ps.getPowerUsageRate(), is(closeTo(5550d, 1e-9)));
        assertThat(ps.getAmperage(), is(closeTo(500d, 1e-9)));
    }

    @Test
    void testFullOnAc() {
        // raw0 0 (neither); apm -b 0 is the charge level ("high"), not a sign of running on the battery
        PowerSource ps = BsdPowerSource.buildPowerSource("acpibat0", watthourFields(0), 0, 1, 0, 100);
        assertThat(ps.isPowerOnLine(), is(true));
        assertThat(ps.isCharging(), is(false));
        assertThat(ps.isDischarging(), is(false));
        assertThat(ps.getTimeRemainingInstant(), is(closeTo(-1d, 1e-9)));
        assertThat(ps.getTimeRemainingEstimated(), is(closeTo(-2d, 1e-9)));
    }

    @Test
    void testStateFromApmWithoutStateSensor() {
        // No raw0: apm -b 0 with A/C disconnected is discharging, with A/C connected it is not
        PowerSource ps = BsdPowerSource.buildPowerSource("acpibat0", watthourFields(), 0, 0, 120, 90);
        assertThat(ps.isDischarging(), is(true));
        assertThat(ps.isPowerOnLine(), is(false));
        assertThat(ps.getPowerUsageRate(), is(closeTo(-5550d, 1e-9)));

        ps = BsdPowerSource.buildPowerSource("acpibat0", watthourFields(), 0, 1, 120, 90);
        assertThat(ps.isDischarging(), is(false));
        assertThat(ps.isPowerOnLine(), is(true));
        assertThat(ps.getPowerUsageRate(), is(closeTo(5550d, 1e-9)));

        // apm -b 3 is charging; with A/C unknown, charging still shows it is plugged in
        ps = BsdPowerSource.buildPowerSource("acpibat0", watthourFields(), 3, 255, -1, 90);
        assertThat(ps.isCharging(), is(true));
        assertThat(ps.isPowerOnLine(), is(true));
    }

    @Test
    void testApmTimeUnusedWhenApmDisagrees() {
        // raw0 says discharging but apm -b says charging: apm -m is then a time to full, not to empty
        PowerSource ps = BsdPowerSource.buildPowerSource("acpibat0", watthourFields(1), 3, 0, 40, 80);
        assertThat(ps.isDischarging(), is(true));
        assertThat(ps.getTimeRemainingInstant(), is(closeTo(-1d, 1e-9)));
        assertThat(ps.getTimeRemainingEstimated(), is(closeTo(-1d, 1e-9)));
    }

    @Test
    void testParseApm() {
        // apm -b -l -m -a: state, percent, minutes, A/C
        assertThat(BsdPowerSource.parseApm(List.of("1", "64", "142", "0")), is(new int[] { 1, 64, 142, 0 }));
        assertThat(BsdPowerSource.parseApm(List.of("3", "80", "unknown", "1")), is(new int[] { 3, 80, -1, 1 }));
        // apm failed, or printed fewer lines than asked for
        assertThat(BsdPowerSource.parseApm(Collections.<String>emptyList()), is(new int[] { 255, -1, -1, 255 }));
        assertThat(BsdPowerSource.parseApm(List.of("1", "64")), is(new int[] { 255, -1, -1, 255 }));
    }

    @Test
    void testEmptyBatteryReadsZeroPercent() {
        // apm -l 0 is an empty battery while one is present, and apm's no-battery value when absent
        PowerSource ps = BsdPowerSource.buildPowerSource("acpibat0", watthourFields(1), 2, 0, 0, 0);
        assertThat(ps.getRemainingCapacityPercent(), is(closeTo(0d, 1e-9)));
        ps = BsdPowerSource.buildPowerSource("acpibat0", watthourFields(), 4, 0, -1, 0);
        assertThat(ps.getRemainingCapacityPercent(), is(closeTo(1d, 1e-9)));
    }

    @Test
    void testAmphourBatteryReportsCurrent() {
        // A battery measured in Ah has a current rate sensor, in A
        List<String> systat = """
                acpibat0.volt1 12.00 V DC (current voltage)
                acpibat0.current0 1.50 A
                acpibat0.raw0 1 raw
                acpibat0.amphour0 1.50 Ah (remaining capacity)
                acpibat0.amphour1 3.00 Ah (last full capacity)
                """.lines().toList();
        PowerSource ps = BsdPowerSource.buildPowerSource("acpibat0", Systat.parseBatteryFields("acpibat0", systat), 1,
                0, 60, 50);
        assertThat(ps.getAmperage(), is(closeTo(-1500d, 1e-9)));
        assertThat(ps.getPowerUsageRate(), is(closeTo(-18000d, 1e-9)));
        assertThat(ps.getCapacityUnits(), is(CapacityUnits.MAH));
    }

    @Test
    void testAbsentNoPowerNoLife() {
        // apm -b state 4 (absent): not on-line, not charging/discharging; empty sensors -> no voltage so no power
        // rate; apm -l -1 -> remaining capacity stays at the 1.0 default
        PowerSource ps = BsdPowerSource.buildPowerSource("acpibat0",
                Systat.parseBatteryFields("acpibat0", Collections.<String>emptyList()), 4, 0, -1, -1);
        assertThat(ps.isPowerOnLine(), is(false));
        assertThat(ps.isCharging(), is(false));
        assertThat(ps.isDischarging(), is(false));
        assertThat(ps.getTimeRemainingEstimated(), is(closeTo(-1d, 1e-9)));
        assertThat(ps.getRemainingCapacityPercent(), is(closeTo(1.0, 1e-9)));
        assertThat(ps.getPowerUsageRate(), is(closeTo(0d, 1e-9)));
        assertThat(ps.getCapacityUnits(), is(CapacityUnits.RELATIVE));
    }

    @Test
    void testUnknownStateBehavesAsOffline() {
        // apm -b and -a return 255 (unknown / unparseable) and there is no raw0 -> no state to report
        PowerSource ps = BsdPowerSource.buildPowerSource("acpibat0", watthourFields(), 255, 255, -1, -1);
        assertThat(ps.isPowerOnLine(), is(false));
        assertThat(ps.isCharging(), is(false));
        assertThat(ps.isDischarging(), is(false));
    }

    @Test
    void testMaxCapacityRaisedToDesign() {
        // remaining/full/design 30/10/20 Wh: max (10) < design (20) and max < current (30) -> max raised to design
        List<String> systat = """
                acpibat0.watthour0 30.00 Wh (remaining capacity)
                acpibat0.watthour1 10.00 Wh (last full capacity)
                acpibat0.watthour2 20.00 Wh (design capacity)
                """.lines().toList();
        PowerSource ps = BsdPowerSource.buildPowerSource("acpibat0", Systat.parseBatteryFields("acpibat0", systat), 1,
                0, 10, 90);
        assertThat(ps.getCurrentCapacity(), is(30000));
        assertThat(ps.getMaxCapacity(), is(20000));
        assertThat(ps.getDesignCapacity(), is(20000));
    }

    @Test
    void testDesignCapacityRaisedToMax() {
        // remaining/full/design 30/25/5 Wh: design (5) < max (25) and design < current (30) -> design raised to max
        List<String> systat = """
                acpibat0.watthour0 30.00 Wh (remaining capacity)
                acpibat0.watthour1 25.00 Wh (last full capacity)
                acpibat0.watthour2 5.00 Wh (design capacity)
                """.lines().toList();
        PowerSource ps = BsdPowerSource.buildPowerSource("acpibat0", Systat.parseBatteryFields("acpibat0", systat), 1,
                0, 10, 90);
        assertThat(ps.getMaxCapacity(), is(25000));
        assertThat(ps.getDesignCapacity(), is(25000));
    }

    @Test
    void testNonAcpiNameKept() {
        // A name that does not start with "acpi" is used verbatim
        PowerSource ps = BsdPowerSource.buildPowerSource("bat0", watthourFields(), 3, 1, -1, 100);
        assertThat(ps.getName(), is("bat0"));
    }
}
