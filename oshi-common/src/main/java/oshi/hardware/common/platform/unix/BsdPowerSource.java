/*
 * Copyright 2021-2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.hardware.common.platform.unix;

import java.time.LocalDate;
import java.util.List;
import java.util.stream.Collectors;

import org.jspecify.annotations.Nullable;

import oshi.annotation.concurrent.ThreadSafe;
import oshi.driver.common.unix.bsd.Systat;
import oshi.driver.common.unix.bsd.Systat.BatteryFields;
import oshi.hardware.PowerSource;
import oshi.hardware.common.AbstractPowerSource;
import oshi.util.Constants;
import oshi.util.ExecutingCommand;
import oshi.util.ParseUtil;

/**
 * Power-source implementation for BSDs that use {@code apm} and {@code systat -ab sensors} for battery state (OpenBSD).
 */
@ThreadSafe
public final class BsdPowerSource extends AbstractPowerSource {

    private BsdPowerSource(String psName, String psDeviceName, double psRemainingCapacityPercent,
            double psTimeRemainingEstimated, double psTimeRemainingInstant, double psPowerUsageRate, double psVoltage,
            double psAmperage, boolean psPowerOnLine, boolean psCharging, boolean psDischarging,
            CapacityUnits psCapacityUnits, int psCurrentCapacity, int psMaxCapacity, int psDesignCapacity,
            int psCycleCount, String psChemistry, @Nullable LocalDate psManufactureDate, String psManufacturer,
            String psSerialNumber, double psTemperature) {
        super(psName, psDeviceName, psRemainingCapacityPercent, psTimeRemainingEstimated, psTimeRemainingInstant,
                psPowerUsageRate, psVoltage, psAmperage, psPowerOnLine, psCharging, psDischarging, psCapacityUnits,
                psCurrentCapacity, psMaxCapacity, psDesignCapacity, psCycleCount, psChemistry, psManufactureDate,
                psManufacturer, psSerialNumber, psTemperature);
    }

    @Override
    protected List<PowerSource> queryPowerSources() {
        return getPowerSources();
    }

    /**
     * Gets Battery Information.
     *
     * @return A list of PowerSource objects representing batteries, etc.
     */
    public static List<PowerSource> getPowerSources() {
        List<String> sensorLines = Systat.querySensorLines();
        return Systat.parsePowerSourceNames(sensorLines).stream().map(name -> getPowerSource(name, sensorLines))
                .collect(Collectors.toList());
    }

    private static BsdPowerSource getPowerSource(String name, List<String> sensorLines) {
        BatteryFields b = Systat.parseBatteryFields(name, sensorLines);
        // state 0=high, 1=low, 2=critical, 3=charging, 4=absent, 255=unknown
        int state = ParseUtil.parseIntOrDefault(ExecutingCommand.getFirstAnswer("apm -b"), 255);
        // A/C 0=disconnected, 1=connected, 2=backup, 255=unknown
        int ac = ParseUtil.parseIntOrDefault(ExecutingCommand.getFirstAnswer("apm -a"), 255);
        // apm -m reports the minutes to empty, or to full while charging, or "unknown"
        int time = state < 4 ? ParseUtil.parseIntOrDefault(ExecutingCommand.getFirstAnswer("apm -m"), -1) : -1;
        // life is in percent
        int life = ParseUtil.parseIntOrDefault(ExecutingCommand.getFirstAnswer("apm -l"), -1);
        return buildPowerSource(name, b, state, ac, time, life);
    }

    /**
     * Builds a power source from parsed battery fields and the {@code apm} state/A/C/time/life values.
     *
     * @param name  the power source name (e.g. {@code "acpibat0"})
     * @param b     battery sensor fields from {@code systat -ab sensors}
     * @param state {@code apm -b}: 0=high, 1=low, 2=critical, 3=charging, 4=absent, 255=unknown
     * @param ac    {@code apm -a}: 0=disconnected, 1=connected, 2=backup, 255=unknown
     * @param time  {@code apm -m}: estimated minutes to empty, or to full while charging, or negative if unknown
     * @param life  {@code apm -l}: remaining capacity percent, or negative if unknown
     * @return the constructed power source
     */
    static BsdPowerSource buildPowerSource(String name, BatteryFields b, int state, int ac, int time, int life) {
        String psName = name.startsWith("acpi") ? name.substring(4) : name;
        double psVoltage = b.getVoltage();
        double psAmperage = b.getAmperage();
        double psPowerUsageRate = b.getPowerUsageRate();
        double psTemperature = b.getTemperature();
        int psCurrentCapacity = b.getCurrentCapacity();
        int psMaxCapacity = b.getMaxCapacity();
        int psDesignCapacity = b.getDesignCapacity();
        CapacityUnits psCapacityUnits = b.getCapacityUnits();

        double psRemainingCapacityPercent = 1d;
        int psCycleCount = -1;
        @Nullable
        LocalDate psManufactureDate = null;

        // The battery's own state bits, where its driver publishes them; apm's battery state reports only charging,
        // and otherwise the charge level, whether or not A/C is connected
        boolean psCharging;
        boolean psDischarging;
        int bst = b.getState();
        if (bst >= 0) {
            psCharging = (bst & 0x2) != 0;
            psDischarging = (bst & 0x1) != 0;
        } else {
            psCharging = state == 3;
            psDischarging = state < 3 && ac == 0;
        }
        boolean psPowerOnLine = ac == 1 || (ac != 0 && psCharging);

        // apm -m is to full while apm -b reports charging and to empty otherwise, so use it only when apm agrees with
        // the battery about which; time is in minutes
        boolean apmAgrees = (state == 3) == psCharging;
        double psTimeRemainingInstant = (psCharging || psDischarging) && apmAgrees && time >= 0 ? 60d * time : -1d;
        double psTimeRemainingEstimated = -1d; // -1 = unknown, -2 = unlimited
        if (psDischarging) {
            psTimeRemainingEstimated = psTimeRemainingInstant;
        } else if (psPowerOnLine) {
            psTimeRemainingEstimated = -2d;
        }
        // life is in percent
        if (life > 0) {
            psRemainingCapacityPercent = life / 100d;
        }
        if (psMaxCapacity < psDesignCapacity && psMaxCapacity < psCurrentCapacity) {
            psMaxCapacity = psDesignCapacity;
        } else if (psDesignCapacity < psMaxCapacity && psDesignCapacity < psCurrentCapacity) {
            psDesignCapacity = psMaxCapacity;
        }

        // The rate sensor is a power for a battery measured in Wh and a current for one in Ah; derive the other from
        // P = IV
        if (psVoltage > 0) {
            if (psPowerUsageRate == 0d) {
                psPowerUsageRate = psAmperage * psVoltage;
            } else if (psAmperage == 0d) {
                psAmperage = psPowerUsageRate / psVoltage;
            }
        }
        // The sensor is a magnitude; the PowerSource contract reports discharge as negative
        if (psDischarging) {
            psPowerUsageRate = -psPowerUsageRate;
            psAmperage = -psAmperage;
        }

        String psDeviceName = Constants.UNKNOWN;
        String psSerialNumber = Constants.UNKNOWN;
        String psChemistry = Constants.UNKNOWN;
        String psManufacturer = Constants.UNKNOWN;

        return new BsdPowerSource(psName, psDeviceName, psRemainingCapacityPercent, psTimeRemainingEstimated,
                psTimeRemainingInstant, psPowerUsageRate, psVoltage, psAmperage, psPowerOnLine, psCharging,
                psDischarging, psCapacityUnits, psCurrentCapacity, psMaxCapacity, psDesignCapacity, psCycleCount,
                psChemistry, psManufactureDate, psManufacturer, psSerialNumber, psTemperature);
    }
}
