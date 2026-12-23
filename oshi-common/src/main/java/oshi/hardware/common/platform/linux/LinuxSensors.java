/*
 * Copyright 2016-2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.hardware.common.platform.linux;

import java.io.File;
import java.io.FileFilter;
import java.io.IOException;
import java.nio.file.Paths;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Supplier;
import java.util.function.ToIntFunction;
import java.util.function.UnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import oshi.annotation.concurrent.ThreadSafe;
import oshi.hardware.common.AbstractSensors;
import oshi.util.ExecutingCommand;
import oshi.util.FileUtil;
import oshi.util.GlobalConfig;
import oshi.util.Memoizer;
import oshi.util.ParseUtil;
import oshi.util.linux.SysPath;

/**
 * Sensors from WMI or Open Hardware Monitor
 */
@ThreadSafe
class LinuxSensors extends AbstractSensors {

    /**
     * Configuration property for prioritizing hwmon temperature sensors by name. Common sensor names include:
     * <ul>
     * <li>coretemp: Intel CPU temperature</li>
     * <li>k10temp: AMD CPU temperature (K10+ cores)</li>
     * <li>zenpower: AMD Zen CPU temperature</li>
     * <li>k8temp: AMD K8 CPU temperature</li>
     * <li>via-cputemp: VIA CPU temperature</li>
     * </ul>
     */
    public static final String OSHI_HWMON_NAME_PRIORITY = "oshi.os.linux.sensors.hwmon.names";
    public static final String OSHI_THERMAL_ZONE_TYPE_PRIORITY = "oshi.os.linux.sensors.cputemperature.types";

    private static final List<String> HWMON_NAME_PRIORITY = Stream.of(GlobalConfig
            .get(OSHI_HWMON_NAME_PRIORITY, "coretemp,k10temp,zenpower,k8temp,via-cputemp,acpitz").split(","))
            .filter(s -> !s.isEmpty()).collect(Collectors.toList());
    private static final List<String> THERMAL_ZONE_TYPE_PRIORITY = Stream
            .of(GlobalConfig.get(OSHI_THERMAL_ZONE_TYPE_PRIORITY, "cpu-thermal,x86_pkg_temp").split(","))
            .filter(s -> !s.isEmpty()).collect(Collectors.toList());

    private static final String TYPE = "type";
    private static final String NAME = "/name";
    // Possible sensor types. See sysfs documentation for others, e.g. current
    private static final String TEMP = "temp";
    private static final String FAN = "fan";
    private static final String VOLTAGE = "in";
    // Compile pattern for "temp<digits>_input"
    private static final String INPUT_SUFFIX = "_input";
    private static final Pattern TEMP_INPUT_PATTERN = Pattern.compile("^" + TEMP + "\\d+" + INPUT_SUFFIX + "$");
    private static final Pattern FAN_INPUT_PATTERN = Pattern.compile("^" + FAN + "(\\d+)" + INPUT_SUFFIX + "$");

    // Base path constants
    private static final String HWMON = "hwmon";
    private static final String THERMAL_ZONE = "thermal_zone";

    // Instance fields set by constructor
    private final String hwmonPath;
    private final String thermalZonePath;
    // Runs a vcgencmd subcommand, the Raspberry Pi firmware's own sensor tool
    private final UnaryOperator<String> vcgencmd;
    // Whether vcgencmd answers, checked once and only when sysfs has no reading
    private final Supplier<Boolean> hasVcgencmd;

    // Map from sensor to path. Built by constructor, so thread safe
    private final Map<String, String> sensorsMap = new HashMap<>();

    /**
     * <p>
     * Constructor for LinuxSensors.
     * </p>
     */
    LinuxSensors() {
        this(SysPath.HWMON + HWMON, SysPath.THERMAL + THERMAL_ZONE,
                arg -> ExecutingCommand.getFirstAnswer("vcgencmd " + arg));
    }

    /**
     * Constructor accepting explicit paths and command runner for testability.
     *
     * @param hwmonBasePath       base path for hwmon directories (e.g. "/sys/class/hwmon/hwmon")
     * @param thermalZoneBasePath base path for thermal zone directories (e.g. "/sys/class/thermal/thermal_zone")
     * @param vcgencmd            runs a {@code vcgencmd} subcommand and returns its first line, or an empty string
     */
    LinuxSensors(String hwmonBasePath, String thermalZoneBasePath, UnaryOperator<String> vcgencmd) {
        this.hwmonPath = hwmonBasePath;
        this.thermalZonePath = thermalZoneBasePath;
        this.vcgencmd = vcgencmd;
        // Check that the vcgencmd tool returns a temperature
        this.hasVcgencmd = Memoizer.memoize(() -> vcgencmd.apply("measure_temp").startsWith("temp="));
        // A Raspberry Pi kernel publishes its CPU temperature and fan in sysfs like any other
        populateSensorsMapFromHwmon();
        // if no temperature sensor is found in hwmon, try thermal_zone
        if (!this.sensorsMap.containsKey(TEMP)) {
            populateSensorsMapFromThermalZone();
        }
    }

    /*
     * Iterate over all hwmon* directories and look for sensor files, e.g., /sys/class/hwmon/hwmon0/temp1_input
     */
    private void populateSensorsMapFromHwmon() {
        String selectedTempPath = null;
        int selectedPriority = Integer.MAX_VALUE;

        int i = 0;
        while (Paths.get(hwmonPath + i).toFile().isDirectory()) {
            String path = hwmonPath + i;

            // Read the name file
            String sensorName = FileUtil.getStringFromFile(path + NAME).trim();

            // Check if this is a temperature sensor with valid readings
            File dir = new File(path);
            File[] tempInputs = dir.listFiles((d, name) -> TEMP_INPUT_PATTERN.matcher(name).matches());

            if (tempInputs != null && tempInputs.length > 0) {
                int priority = HWMON_NAME_PRIORITY.indexOf(sensorName);
                if (priority >= 0 && priority < selectedPriority) {
                    // Check if we can read at least one valid temperature
                    for (File tempInput : tempInputs) {
                        long temp = FileUtil.getLongFromFile(tempInput.getPath());
                        if (temp > 0) {
                            selectedPriority = priority;
                            selectedTempPath = path;
                            break;
                        }
                    }
                }
            }

            i++;
        }

        if (selectedTempPath != null) {
            this.sensorsMap.put(TEMP, selectedTempPath + "/temp");
        }

        // Scan all hwmon directories for fan and voltage sensors
        for (String sensor : new String[] { FAN, VOLTAGE }) {
            final String sensorPrefix = sensor;
            getSensorFilesFromPath(hwmonPath, sensor, f -> {
                try {
                    return f.getName().startsWith(sensorPrefix) && f.getName().endsWith(INPUT_SUFFIX)
                            && FileUtil.getIntFromFile(f.getCanonicalPath()) > 0;
                } catch (IOException e) {
                    return false;
                }
            });
        }
    }

    /*
     * Iterate over all thermal_zone* directories and look for sensor files, e.g., /sys/class/thermal/thermal_zone0/temp
     */
    private void populateSensorsMapFromThermalZone() {
        getSensorFilesFromPath(thermalZonePath, TEMP, f -> f.getName().equals(TYPE) || f.getName().equals(TEMP),
                LinuxSensors::thermalZonePriority);
    }

    /*
     * A zone with no reading above zero ranks after every zone that has one, so a preferred type that reads 0 does not
     * hide another zone with a temperature. It is still chosen when no zone has a reading, to be read again later.
     */
    private static int thermalZonePriority(File[] files) {
        String type = "";
        long millidegrees = 0;
        for (File f : files) {
            if (TYPE.equals(f.getName())) {
                type = FileUtil.getStringFromFile(f.getPath());
            } else if (TEMP.equals(f.getName())) {
                millidegrees = FileUtil.getLongFromFile(f.getPath());
            }
        }
        int index = THERMAL_ZONE_TYPE_PRIORITY.indexOf(type);
        int priority = index >= 0 ? index : THERMAL_ZONE_TYPE_PRIORITY.size();
        return millidegrees > 0 ? priority : priority + THERMAL_ZONE_TYPE_PRIORITY.size() + 1;
    }

    /**
     * Find all sensor files in a specific path and adds them to the sensorsMap
     *
     * @param sensorPath       A string containing the sensor path
     * @param sensor           A string containing the sensor
     * @param sensorFileFilter A FileFilter for detecting valid sensor files
     */
    private void getSensorFilesFromPath(String sensorPath, String sensor, FileFilter sensorFileFilter) {
        getSensorFilesFromPath(sensorPath, sensor, sensorFileFilter, files -> 0);
    }

    /**
     * Find all sensor files in a specific path and adds them to the sensorsMap
     *
     * @param sensorPath       A string containing the sensor path
     * @param sensor           A string containing the sensor
     * @param sensorFileFilter A FileFilter for detecting valid sensor files
     * @param prioritizer      A callback to prioritize between multiple sensors
     */
    private void getSensorFilesFromPath(String sensorPath, String sensor, FileFilter sensorFileFilter,
            ToIntFunction<File[]> prioritizer) {
        String selectedPath = null;
        int selectedPriority = Integer.MAX_VALUE;

        int i = 0;
        while (Paths.get(sensorPath + i).toFile().isDirectory()) {
            String path = sensorPath + i;
            File dir = new File(path);
            File[] matchingFiles = dir.listFiles(sensorFileFilter);

            if (matchingFiles != null && matchingFiles.length > 0) {
                int priority = prioritizer.applyAsInt(matchingFiles);

                if (priority < selectedPriority) {
                    selectedPriority = priority;
                    selectedPath = path;
                }
            }
            i++;
        }

        if (selectedPath != null) {
            this.sensorsMap.put(sensor, selectedPath + "/" + sensor);
        }
    }

    @Override
    public double queryCpuTemperature() {
        double temperature = queryCpuTemperatureFromSysfs();
        if (temperature <= 0 && Boolean.TRUE.equals(hasVcgencmd.get())) {
            return queryCpuTemperatureFromVcGenCmd();
        }
        return temperature;
    }

    private double queryCpuTemperatureFromSysfs() {
        String tempStr = this.sensorsMap.get(TEMP);
        if (tempStr != null) {
            long millidegrees = 0;
            if (tempStr.contains(HWMON)) {
                // First attempt should be CPU temperature at index 1, if available
                millidegrees = FileUtil.getLongFromFile(tempStr + "1" + INPUT_SUFFIX);
                // Should return a single line of millidegrees Celsius
                if (millidegrees > 0) {
                    return millidegrees / 1000d;
                }
                // If temp1_input doesn't exist, iterate over temp2..temp6_input
                // and average
                long sum = 0;
                int count = 0;
                for (int i = 2; i <= 6; i++) {
                    millidegrees = FileUtil
                            .getLongFromFile(String.format(Locale.ROOT, "%s%d%s", tempStr, i, INPUT_SUFFIX));
                    if (millidegrees > 0) {
                        sum += millidegrees;
                        count++;
                    }
                }
                if (count > 0) {
                    return sum / (count * 1000d);
                }
            } else if (tempStr.contains(THERMAL_ZONE)) {
                // If temp2..temp6_input doesn't exist, try thermal_zone0
                millidegrees = FileUtil.getLongFromFile(tempStr);
                // Should return a single line of millidegrees Celsius
                if (millidegrees > 0) {
                    return millidegrees / 1000d;
                }
            }
        }
        return 0d;
    }

    /**
     * Retrieves temperature from Raspberry Pi
     *
     * @return The temperature on a Pi, 0 otherwise
     */
    private double queryCpuTemperatureFromVcGenCmd() {
        String tempStr = vcgencmd.apply("measure_temp");
        // temp=50.8'C
        if (tempStr.startsWith("temp=")) {
            return ParseUtil.parseDoubleOrDefault(tempStr.replaceAll("[^\\d\\.-]+", ""), 0d);
        }
        return 0d;
    }

    @Override
    public int[] queryFanSpeeds() {
        String fanStr = this.sensorsMap.get(FAN);
        if (fanStr != null) {
            // Drivers such as nct6775 leave out the files of fans that are not present, so the numbers can have gaps
            File[] fanInputs = new File(fanStr).getParentFile()
                    .listFiles((d, name) -> FAN_INPUT_PATTERN.matcher(name).matches());
            if (fanInputs != null) {
                // Each should return a single line of RPM
                return Stream.of(fanInputs).sorted(Comparator.comparingInt(LinuxSensors::fanNumber))
                        .mapToInt(f -> FileUtil.getIntFromFile(f.getPath())).toArray();
            }
        }
        return new int[0];
    }

    private static int fanNumber(File fanInput) {
        Matcher m = FAN_INPUT_PATTERN.matcher(fanInput.getName());
        return m.matches() ? ParseUtil.parseIntOrDefault(m.group(1), 0) : 0;
    }

    @Override
    public double queryCpuVoltage() {
        String voltageStr = this.sensorsMap.get(VOLTAGE);
        if (voltageStr != null) {
            // Each should return a single line of millivolt. Chips such as the lm85 report Vcore on in1, others such as
            // the nct6775 and w83627ehf families on in0, so read in0 when in1 has no reading
            for (String index : new String[] { "1", "0" }) {
                double volts = FileUtil.getIntFromFile(voltageStr + index + INPUT_SUFFIX) / 1000d;
                if (volts > 0) {
                    return volts;
                }
            }
        }
        // A Raspberry Pi has no core voltage in hwmon; its firmware reports one
        return Boolean.TRUE.equals(hasVcgencmd.get()) ? queryCpuVoltageFromVcGenCmd() : 0d;
    }

    /**
     * Retrieves voltage from Raspberry Pi
     *
     * @return The voltage on a Pi, 0 otherwise
     */
    private double queryCpuVoltageFromVcGenCmd() {
        String voltageStr = vcgencmd.apply("measure_volts core");
        // volt=1.20V
        if (voltageStr.startsWith("volt=")) {
            return ParseUtil.parseDoubleOrDefault(voltageStr.replaceAll("[^\\d\\.-]+", ""), 0d);
        }
        return 0d;
    }
}
