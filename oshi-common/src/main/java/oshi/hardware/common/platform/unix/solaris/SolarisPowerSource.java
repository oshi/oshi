/*
 * Copyright 2016-2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.hardware.common.platform.unix.solaris;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import org.jspecify.annotations.Nullable;

import oshi.annotation.concurrent.ThreadSafe;
import oshi.hardware.PowerSource;
import oshi.hardware.common.AbstractPowerSource;
import oshi.util.Constants;

/**
 * Abstract base for the Solaris PowerSource. The default values and the {@code bif}/{@code bst} battery math are
 * shared; the native {@code battery}/{@code acpi_drv} kstat read is done by the JNA and FFM subclasses, which populate
 * a {@link BatteryReadings} and hand it to {@link #buildPowerSources}.
 */
@ThreadSafe
public abstract class SolarisPowerSource extends AbstractPowerSource {

    /** The 32-bit "unknown" sentinel returned by the battery kstats, read as an unsigned long. */
    private static final long UNKNOWN_CAP = 0xFFFFFFFFL;

    /**
     * Raw values read from the {@code battery BIF0} (info) and {@code battery BST0} (state) kstats. Each block has a
     * validity flag set only when its kstat was read successfully.
     */
    public static final class BatteryReadings {
        public boolean bifValid;
        public long bifLastCap;
        public long bifDesignCap;
        public long bifUnit;
        public String bifModel = Constants.UNKNOWN;
        public String bifSerial = Constants.UNKNOWN;
        public String bifType = Constants.UNKNOWN;
        public String bifOemInfo = Constants.UNKNOWN;

        public boolean bstValid;
        public long bstRemCap;
        public long bstRate;
        public long bstState;
        public long bstVoltage;

        /** The {@code system power} value of the {@code power} kstat, {@code AC} or {@code battery}, if it was read. */
        public String systemPower = Constants.UNKNOWN;
    }

    /** Creates a concrete (JNA or FFM) Solaris power source from the computed battery fields. */
    @FunctionalInterface
    protected interface PowerSourceFactory {
        /**
         * Creates a platform-specific instance.
         *
         * @param psName                     the power source name
         * @param psDeviceName               the power source device name
         * @param psRemainingCapacityPercent the remaining capacity as a fraction of the maximum
         * @param psTimeRemainingEstimated   the estimated time remaining in seconds
         * @param psTimeRemainingInstant     the reported instantaneous time remaining in seconds
         * @param psPowerUsageRate           the power usage rate in milliwatts
         * @param psVoltage                  the voltage in volts
         * @param psAmperage                 the amperage in milliamperes
         * @param psPowerOnLine              whether external power is connected
         * @param psCharging                 whether the power source is charging
         * @param psDischarging              whether the power source is discharging
         * @param psCapacityUnits            the units of the capacity values
         * @param psCurrentCapacity          the current capacity
         * @param psMaxCapacity              the maximum capacity
         * @param psDesignCapacity           the design capacity
         * @param psCycleCount               the charge cycle count
         * @param psChemistry                the battery chemistry
         * @param psManufactureDate          the manufacture date
         * @param psManufacturer             the manufacturer
         * @param psSerialNumber             the serial number
         * @param psTemperature              the temperature in degrees Celsius
         * @return the new instance
         */
        SolarisPowerSource create(String psName, String psDeviceName, double psRemainingCapacityPercent,
                double psTimeRemainingEstimated, double psTimeRemainingInstant, double psPowerUsageRate,
                double psVoltage, double psAmperage, boolean psPowerOnLine, boolean psCharging, boolean psDischarging,
                CapacityUnits psCapacityUnits, int psCurrentCapacity, int psMaxCapacity, int psDesignCapacity,
                int psCycleCount, String psChemistry, @Nullable LocalDate psManufactureDate, String psManufacturer,
                String psSerialNumber, double psTemperature);
    }

    /**
     * Constructs a new {@code SolarisPowerSource}.
     *
     * @param psName                     the power source name
     * @param psDeviceName               the power source device name
     * @param psRemainingCapacityPercent the remaining capacity as a fraction of the maximum
     * @param psTimeRemainingEstimated   the estimated time remaining in seconds
     * @param psTimeRemainingInstant     the reported instantaneous time remaining in seconds
     * @param psPowerUsageRate           the power usage rate in milliwatts
     * @param psVoltage                  the voltage in volts
     * @param psAmperage                 the amperage in milliamperes
     * @param psPowerOnLine              whether external power is connected
     * @param psCharging                 whether the power source is charging
     * @param psDischarging              whether the power source is discharging
     * @param psCapacityUnits            the units of the capacity values
     * @param psCurrentCapacity          the current capacity
     * @param psMaxCapacity              the maximum capacity
     * @param psDesignCapacity           the design capacity
     * @param psCycleCount               the charge cycle count
     * @param psChemistry                the battery chemistry
     * @param psManufactureDate          the manufacture date
     * @param psManufacturer             the manufacturer
     * @param psSerialNumber             the serial number
     * @param psTemperature              the temperature in degrees Celsius
     */
    protected SolarisPowerSource(String psName, String psDeviceName, double psRemainingCapacityPercent,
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

    /**
     * Computes a single battery {@link PowerSource} from the given readings, building the concrete instance with the
     * supplied factory.
     *
     * @param name     the power source name
     * @param readings the raw battery kstat values
     * @param factory  creates the platform-specific instance
     * @return a single-element list with the battery power source, or an empty list if neither battery kstat was read,
     *         as on a machine with no battery
     */
    protected static List<PowerSource> buildPowerSources(String name, BatteryReadings readings,
            PowerSourceFactory factory) {
        if (!readings.bifValid && !readings.bstValid) {
            return Collections.emptyList();
        }
        String psName = name;
        String psDeviceName = Constants.UNKNOWN;
        double psRemainingCapacityPercent = 1d;
        double psTimeRemainingEstimated = -1d; // -1 = unknown, -2 = unlimited
        double psTimeRemainingInstant = -1d;
        double psPowerUsageRate = 0d;
        double psVoltage = -1d;
        double psAmperage = 0d;
        boolean psPowerOnLine = false;
        boolean psCharging = false;
        boolean psDischarging = false;
        CapacityUnits psCapacityUnits = CapacityUnits.RELATIVE;
        int psCurrentCapacity = 0;
        int psMaxCapacity = 1;
        int psDesignCapacity = 1;
        int psCycleCount = -1;
        String psChemistry = Constants.UNKNOWN;
        @Nullable
        LocalDate psManufactureDate = null;
        String psManufacturer = Constants.UNKNOWN;
        String psSerialNumber = Constants.UNKNOWN;
        double psTemperature = 0d;

        boolean maxKnown = false;
        if (readings.bifValid) {
            // Predicted battery capacity when fully charged.
            int energyFull = capacity(readings.bifLastCap);
            int designCap = capacity(readings.bifDesignCap);
            if (energyFull <= 0) {
                energyFull = designCap;
            }
            if (energyFull > 0) {
                psMaxCapacity = energyFull;
                maxKnown = true;
            }
            if (designCap > 0) {
                psDesignCapacity = designCap;
            }
            if (readings.bifUnit == 0) {
                psCapacityUnits = CapacityUnits.MWH;
            } else if (readings.bifUnit == 1) {
                psCapacityUnits = CapacityUnits.MAH;
            }
            psDeviceName = readings.bifModel;
            psSerialNumber = readings.bifSerial;
            psChemistry = readings.bifType;
            psManufacturer = readings.bifOemInfo;
        }

        if (readings.bstValid) {
            // Battery State:
            // bit 0 = discharging
            // bit 1 = charging
            // bit 2 = critical energy state
            long bstState = readings.bstState;
            psDischarging = (bstState & 0x1) > 0;
            psCharging = (bstState & 0x2) > 0;

            // estimated remaining battery capacity
            int energyNow = capacity(readings.bstRemCap);
            boolean nowKnown = energyNow >= 0;
            if (nowKnown) {
                psCurrentCapacity = energyNow;
                if (maxKnown) {
                    psRemainingCapacityPercent = Math.min(1d, (double) energyNow / psMaxCapacity);
                }
            }

            long voltageNow = readings.bstVoltage;
            if (voltageNow > 0 && voltageNow != UNKNOWN_CAP) {
                psVoltage = voltageNow / 1000d;
            }
            // The rate at the battery terminal is a magnitude, in the units the capacities are in: mW for a battery
            // measured in mWh, mA for one measured in mAh
            double rate = readings.bstRate == UNKNOWN_CAP ? 0d : (double) readings.bstRate;
            if (psCapacityUnits == CapacityUnits.MAH) {
                psAmperage = rate;
                if (psVoltage > 0) {
                    psPowerUsageRate = rate * psVoltage;
                }
            } else {
                psPowerUsageRate = rate;
                if (psVoltage > 0) {
                    psAmperage = rate / psVoltage;
                }
            }
            // The PowerSource contract reports discharge as negative
            if (psDischarging) {
                psPowerUsageRate = -psPowerUsageRate;
                psAmperage = -psAmperage;
            }

            // Capacity and rate share units, so their ratio is hours
            if (rate > 0 && nowKnown) {
                if (psDischarging) {
                    psTimeRemainingInstant = 3600d * energyNow / rate;
                } else if (psCharging && maxKnown && psMaxCapacity >= energyNow) {
                    psTimeRemainingInstant = 3600d * (psMaxCapacity - energyNow) / rate;
                }
            }
        }

        if ("AC".equals(readings.systemPower)) {
            psPowerOnLine = true;
        } else if (!"battery".equals(readings.systemPower)) {
            // No power kstat: a charging battery is plugged in
            psPowerOnLine = psCharging;
        }
        // The estimate follows the other platforms: unlimited on external power
        if (psDischarging) {
            psTimeRemainingEstimated = psTimeRemainingInstant;
        } else if (psPowerOnLine) {
            psTimeRemainingEstimated = -2d;
        }

        return Arrays.asList(factory.create(psName, psDeviceName, psRemainingCapacityPercent, psTimeRemainingEstimated,
                psTimeRemainingInstant, psPowerUsageRate, psVoltage, psAmperage, psPowerOnLine, psCharging,
                psDischarging, psCapacityUnits, psCurrentCapacity, psMaxCapacity, psDesignCapacity, psCycleCount,
                psChemistry, psManufactureDate, psManufacturer, psSerialNumber, psTemperature));
    }

    /**
     * Narrows a capacity kstat, an unsigned 32-bit value, to an {@code int}.
     *
     * @param value the kstat value
     * @return the capacity, or -1 if it is the unknown sentinel or does not fit in an {@code int}
     */
    private static int capacity(long value) {
        return value >= 0 && value <= Integer.MAX_VALUE ? (int) value : -1;
    }
}
