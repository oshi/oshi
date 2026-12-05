/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.ffm.util.gpu;

import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_LONG;
import static oshi.ffm.ForeignFunctions.callInArenaDoubleOrDefault;
import static oshi.ffm.ForeignFunctions.callInArenaLongOrDefault;
import static oshi.util.ExceptionUtil.getBooleanOrDefault;
import static oshi.util.ExceptionUtil.getOrDefault;
import static oshi.util.ExceptionUtil.runOrLog;
import static oshi.util.LogLevel.DEBUG;

import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.invoke.MethodHandle;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import oshi.annotation.concurrent.ThreadSafe;

/**
 * FFM-based optional runtime binding to the AMD Display Library (ADL) on Windows. All methods return sentinel values
 * ({@code -1} or {@code -1d}) when ADL is unavailable or a specific query fails.
 *
 * <p>
 * Only Overdrive N (Radeon RX 400 series and newer) is supported.
 */
@ThreadSafe
public final class AdlUtilFFM {

    private static final Logger LOG = LoggerFactory.getLogger(AdlUtilFFM.class);

    private static final int ADL_OK = 0;
    private static final int ADL_OVERDRIVE_VERSION_N = 8;
    private static final int ADL_OVERDRIVE_VERSION_6 = 6;
    private static final int ADL_FAN_SPEED_MODE_PERCENT = 1;
    private static final int ADL_OVERDRIVE_TEMPERATURE_EDGE = 1;

    // ADL AdapterInfo struct layout for the OverdriveN queries below. All fields are int or fixed char[256], so the
    // size is stable across x86/x64; re-verify ADAPTER_INFO_SIZE and the AI_*_OFFSET values if the ADL SDK changes.
    // iSize(4) + iAdapterIndex(4) + strUDID(256) + iBusNumber(4) + iDeviceNumber(4)
    // + iFunctionNumber(4) + iVendorID(4) + strAdapterName(256) + strDisplayName(256) + iPresent(4)
    // + iExist(4) + strDriverPath(256) + strDriverPathExt(256) + strPNPString(256) + iOSDisplayIndex(4) = 1572
    private static final int ADAPTER_INFO_SIZE = 1572;
    private static final long AI_ADAPTER_INDEX_OFFSET = 4;
    private static final long AI_BUS_NUMBER_OFFSET = 264;
    private static final long AI_PRESENT_OFFSET = 792;

    // ADLODNPerformanceStatus: 18 ints = 72 bytes
    private static final int PERF_STATUS_SIZE = 72;
    private static final long PERF_CORE_CLOCK_OFFSET = 0;
    private static final long PERF_MEMORY_CLOCK_OFFSET = 4;
    // iGPUActivityPercent is the 7th int, after iCoreClock, iMemoryClock, iDCEFClock, iGFXClock, iUVDClock, iVCEClock
    private static final long PERF_GPU_ACTIVITY_OFFSET = 24;
    // ADLODNPerformanceStatus clock values are reported in 10 kHz units; divide by this to get MHz.
    private static final long ADL_ODN_CLOCK_UNITS_PER_MHZ = 100L;

    // ADLODNFanControl: 8 ints = 32 bytes
    private static final int FAN_CONTROL_SIZE = 32;
    private static final long FAN_CONTROL_MODE_OFFSET = 4;
    private static final long FAN_CURRENT_SPEED_OFFSET = 12;

    private static final boolean AVAILABLE;
    private static final @Nullable MethodHandle ADL2_MAIN_CONTROL_CREATE;
    private static final @Nullable MethodHandle ADL2_MAIN_CONTROL_DESTROY;
    private static final @Nullable MethodHandle ADL2_ADAPTER_NUMBER_OF_ADAPTERS_GET;
    private static final @Nullable MethodHandle ADL2_ADAPTER_ADAPTER_INFO_GET;
    private static final @Nullable MethodHandle ADL2_OVERDRIVE_CAPS;
    private static final @Nullable MethodHandle ADL2_OVERDRIVEN_TEMPERATURE_GET;
    private static final @Nullable MethodHandle ADL2_OVERDRIVEN_PERFORMANCE_STATUS_GET;
    private static final @Nullable MethodHandle ADL2_OVERDRIVEN_FAN_CONTROL_GET;
    private static final @Nullable MethodHandle ADL2_OVERDRIVE6_CURRENT_POWER_GET;
    // Upcall stub for malloc callback
    private static final @Nullable MemorySegment MALLOC_STUB;
    // Native C malloc, so memory handed to ADL can be released by ADL's free()
    private static final @Nullable MethodHandle MALLOC;

    static {
        boolean available = false;
        MethodHandle hCreate = null;
        MethodHandle hDestroy = null;
        MethodHandle hNumAdapters = null;
        MethodHandle hAdapterInfo = null;
        MethodHandle hCaps = null;
        MethodHandle hTemp = null;
        MethodHandle hPerf = null;
        MethodHandle hFan = null;
        MethodHandle hPower = null;
        MethodHandle malloc = null;
        MemorySegment mallocStub = MemorySegment.NULL;
        try {
            SymbolLookup adl;
            try {
                adl = SymbolLookup.libraryLookup("atiadlxx", Arena.global());
            } catch (Throwable _) {
                adl = SymbolLookup.libraryLookup("atiadlxy", Arena.global());
            }
            Linker linker = Linker.nativeLinker();
            // Native C malloc so the buffer ADL later free()s is a genuine C-heap pointer
            malloc = linker.downcallHandle(linker.defaultLookup().find("malloc").orElseThrow(),
                    FunctionDescriptor.of(ADDRESS, JAVA_LONG));

            // Create malloc upcall: int (*)(int size) -> Pointer
            // ADL expects __stdcall on Windows but FFM uses default calling convention which works for x64
            FunctionDescriptor mallocDesc = FunctionDescriptor.of(ADDRESS, JAVA_INT);
            MethodHandle mallocTarget = java.lang.invoke.MethodHandles.lookup().findStatic(AdlUtilFFM.class,
                    "adlMalloc", java.lang.invoke.MethodType.methodType(MemorySegment.class, int.class));
            mallocStub = linker.upcallStub(mallocTarget, mallocDesc, Arena.global());

            hCreate = linker.downcallHandle(adl.findOrThrow("ADL2_Main_Control_Create"),
                    FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_INT, ADDRESS));
            hDestroy = linker.downcallHandle(adl.findOrThrow("ADL2_Main_Control_Destroy"),
                    FunctionDescriptor.of(JAVA_INT, ADDRESS));
            hNumAdapters = linker.downcallHandle(adl.findOrThrow("ADL2_Adapter_NumberOfAdapters_Get"),
                    FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS));
            hAdapterInfo = linker.downcallHandle(adl.findOrThrow("ADL2_Adapter_AdapterInfo_Get"),
                    FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, JAVA_INT));
            hCaps = linker.downcallHandle(adl.findOrThrow("ADL2_Overdrive_Caps"),
                    FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_INT, ADDRESS, ADDRESS, ADDRESS));
            hTemp = linker.downcallHandle(adl.findOrThrow("ADL2_OverdriveN_Temperature_Get"),
                    FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_INT, JAVA_INT, ADDRESS));
            hPerf = linker.downcallHandle(adl.findOrThrow("ADL2_OverdriveN_PerformanceStatus_Get"),
                    FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_INT, ADDRESS));
            hFan = linker.downcallHandle(adl.findOrThrow("ADL2_OverdriveN_FanControl_Get"),
                    FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_INT, ADDRESS));
            hPower = linker.downcallHandle(adl.findOrThrow("ADL2_Overdrive6_CurrentPower_Get"),
                    FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_INT, JAVA_INT, ADDRESS));
            available = true;
            LOG.debug("ADL library loaded via FFM");
        } catch (Throwable t) {
            LOG.debug("ADL library not available via FFM", t);
        }
        AVAILABLE = available;
        ADL2_MAIN_CONTROL_CREATE = hCreate;
        ADL2_MAIN_CONTROL_DESTROY = hDestroy;
        ADL2_ADAPTER_NUMBER_OF_ADAPTERS_GET = hNumAdapters;
        ADL2_ADAPTER_ADAPTER_INFO_GET = hAdapterInfo;
        ADL2_OVERDRIVE_CAPS = hCaps;
        ADL2_OVERDRIVEN_TEMPERATURE_GET = hTemp;
        ADL2_OVERDRIVEN_PERFORMANCE_STATUS_GET = hPerf;
        ADL2_OVERDRIVEN_FAN_CONTROL_GET = hFan;
        ADL2_OVERDRIVE6_CURRENT_POWER_GET = hPower;
        MALLOC_STUB = mallocStub;
        MALLOC = malloc;
    }

    private AdlUtilFFM() {
    }

    // Lazy adapter enumeration
    private static final Object ENUM_LOCK = new Object();
    private static volatile boolean adaptersEnumerated = false;
    private static final AtomicReference<Map<Integer, Integer>> BUS_TO_INDEX = new AtomicReference<>(
            Collections.emptyMap());

    /**
     * ADL malloc callback invoked by the native library.
     *
     * @param size the number of bytes to allocate
     * @return a memory segment of the requested size, or NULL if size is non-positive
     */
    @SuppressWarnings("unused")
    private static MemorySegment adlMalloc(int size) {
        MethodHandle malloc = MALLOC;
        if (size <= 0 || malloc == null) {
            return MemorySegment.NULL;
        }
        try {
            // Allocate from the C heap (not a JVM Arena) so the pointer ADL later passes to free() is valid.
            return (MemorySegment) malloc.invokeExact((long) size);
        } catch (Throwable _) {
            return MemorySegment.NULL;
        }
    }

    /**
     * Creates an ADL context with {@code ADL2_Main_Control_Create}. Every query in this class takes a context, which
     * the caller holds for as long as it keeps querying, so that each query does not pay for creating and destroying
     * one. Contexts are independent of each other, so a context held here does not interfere with other code in the
     * process that uses ADL. Every context returned must be passed to {@link #destroyContext(MemorySegment)} exactly
     * once.
     *
     * @return the ADL context, or {@code null} if ADL is unavailable or the context could not be created
     */
    public static @Nullable MemorySegment createContext() {
        MethodHandle create = ADL2_MAIN_CONTROL_CREATE;
        MemorySegment mallocStub = MALLOC_STUB;
        if (!AVAILABLE || create == null || mallocStub == null) {
            return null;
        }
        try (Arena arena = Arena.ofConfined()) {
            return getOrDefault(() -> {
                MemorySegment ctxRef = arena.allocate(ADDRESS);
                int ret = (int) create.invokeExact(mallocStub, 1, ctxRef);
                if (ret == ADL_OK) {
                    // A zero-length segment in the global scope, so it outlives this arena
                    return ctxRef.get(ADDRESS, 0);
                }
                LOG.debug("ADL2_Main_Control_Create failed with code {}", ret);
                return null;
            }, null, LOG, "ADL init failed");
        }
    }

    /**
     * Destroys a context with {@code ADL2_Main_Control_Destroy}. Must be called exactly once for each context returned
     * by {@link #createContext()}, and the context must not be used afterward.
     *
     * @param context the ADL context returned by {@link #createContext()}
     */
    public static void destroyContext(MemorySegment context) {
        MethodHandle destroy = ADL2_MAIN_CONTROL_DESTROY;
        if (destroy == null) {
            return;
        }
        // invokeExact() is signature-polymorphic, so the call site must state the handle's int return type: an
        // expression lambda would infer Object and a bare expression statement would infer void, either of which
        // throws WrongMethodTypeException (#3422). Assigning the result gets both right.
        runOrLog(() -> {
            int ret = (int) destroy.invokeExact(context);
            if (ret != ADL_OK) {
                LOG.debug("ADL2_Main_Control_Destroy failed with code {}", ret);
            }
        }, LOG, "ADL uninit failed");
    }

    private static void ensureAdaptersEnumerated(MemorySegment context, Arena arena) {
        if (adaptersEnumerated) {
            return;
        }
        // Double-checked locking so concurrent callers enumerate at most once
        synchronized (ENUM_LOCK) {
            if (adaptersEnumerated) {
                return;
            }
            Map<Integer, Integer> result = enumerateAdapters(context, arena);
            if (result != null) {
                BUS_TO_INDEX.set(result);
                adaptersEnumerated = true;
                LOG.debug("ADL (FFM) enumerated {} adapter(s)", BUS_TO_INDEX.get().size());
            }
        }
    }

    private static @Nullable Map<Integer, Integer> enumerateAdapters(MemorySegment ctx, Arena arena) {
        MethodHandle numAdaptersGet = ADL2_ADAPTER_NUMBER_OF_ADAPTERS_GET;
        MethodHandle adapterInfoGet = ADL2_ADAPTER_ADAPTER_INFO_GET;
        if (numAdaptersGet == null || adapterInfoGet == null) {
            return null;
        }
        return getOrDefault(() -> {
            MemorySegment numRef = arena.allocate(JAVA_INT);
            if ((int) numAdaptersGet.invokeExact(ctx, numRef) != ADL_OK) {
                return null;
            }
            int num = numRef.get(JAVA_INT, 0);
            if (num <= 0) {
                return Collections.emptyMap();
            }
            // Guard against overflow: the buffer size is passed to the native call as a 32-bit int, so a huge
            // adapter count could wrap. This is implausible in practice but keeps the int cast below safe.
            long totalInfoSize = (long) ADAPTER_INFO_SIZE * num;
            if (totalInfoSize > Integer.MAX_VALUE) {
                LOG.warn("ADL reported an implausible adapter count {}; skipping enumeration", num);
                return Collections.emptyMap();
            }
            MemorySegment infos = arena.allocate(totalInfoSize);
            // Set iSize for each entry
            for (int i = 0; i < num; i++) {
                infos.set(JAVA_INT, (long) i * ADAPTER_INFO_SIZE, ADAPTER_INFO_SIZE);
            }
            if ((int) adapterInfoGet.invokeExact(ctx, infos, (int) totalInfoSize) != ADL_OK) {
                return null;
            }
            Map<Integer, Integer> map = new HashMap<>();
            for (int i = 0; i < num; i++) {
                long base = (long) i * ADAPTER_INFO_SIZE;
                int present = infos.get(JAVA_INT, base + AI_PRESENT_OFFSET);
                if (present != 0) {
                    int busNumber = infos.get(JAVA_INT, base + AI_BUS_NUMBER_OFFSET);
                    int adapterIndex = infos.get(JAVA_INT, base + AI_ADAPTER_INDEX_OFFSET);
                    map.put(busNumber, adapterIndex);
                }
            }
            return Collections.unmodifiableMap(map);
        }, null, LOG, "ADL adapter enumeration failed");
    }

    private static boolean supportsOverdriveN(MemorySegment context, int adapterIndex, Arena arena) {
        return supportsOverdriveVersion(context, adapterIndex, arena, ADL_OVERDRIVE_VERSION_N);
    }

    private static boolean supportsOverdrive6(MemorySegment context, int adapterIndex, Arena arena) {
        return supportsOverdriveVersion(context, adapterIndex, arena, ADL_OVERDRIVE_VERSION_6);
    }

    private static boolean supportsOverdriveVersion(MemorySegment context, int adapterIndex, Arena arena,
            int minVersion) {
        MethodHandle capsGet = ADL2_OVERDRIVE_CAPS;
        if (capsGet == null) {
            return false;
        }
        return getBooleanOrDefault(() -> {
            MemorySegment supported = arena.allocate(JAVA_INT);
            MemorySegment enabled = arena.allocate(JAVA_INT);
            MemorySegment version = arena.allocate(JAVA_INT);
            if ((int) capsGet.invokeExact(context, adapterIndex, supported, enabled, version) == ADL_OK) {
                return supported.get(JAVA_INT, 0) != 0 && version.get(JAVA_INT, 0) >= minVersion;
            }
            return false;
        }, false, LOG, "ADL Overdrive_Caps failed");
    }

    // -------------------------------------------------------------------------
    // Public API
    // -------------------------------------------------------------------------

    /**
     * Checks whether the ADL library is available.
     *
     * @return true if ADL was successfully loaded
     */
    public static boolean isAvailable() {
        return AVAILABLE;
    }

    /**
     * Finds the ADL adapter index for a given PCI bus number.
     *
     * @param context      the ADL context from {@link #createContext()}
     * @param pciBusNumber the PCI bus number
     * @return the adapter index, or -1 if not found
     */
    public static int findAdapterIndex(MemorySegment context, int pciBusNumber) {
        if (!AVAILABLE) {
            return -1;
        }
        try (Arena arena = Arena.ofConfined()) {
            ensureAdaptersEnumerated(context, arena);
            return BUS_TO_INDEX.get().getOrDefault(pciBusNumber, -1);
        }
    }

    /**
     * Gets the GPU edge temperature in degrees Celsius.
     *
     * @param context      the ADL context from {@link #createContext()}
     * @param adapterIndex the adapter index
     * @return the temperature, or -1 on failure
     */
    public static double getTemperature(MemorySegment context, int adapterIndex) {
        MethodHandle tempGet = ADL2_OVERDRIVEN_TEMPERATURE_GET;
        if (adapterIndex < 0 || tempGet == null) {
            return -1d;
        }
        return callInArenaDoubleOrDefault(arena -> {
            if (!supportsOverdriveN(context, adapterIndex, arena)) {
                return -1d;
            }
            MemorySegment temp = arena.allocate(JAVA_INT);
            if ((int) tempGet.invokeExact(context, adapterIndex, ADL_OVERDRIVE_TEMPERATURE_EDGE, temp) == ADL_OK) {
                return temp.get(JAVA_INT, 0) / 1000.0;
            }
            return -1d;
        }, LOG, DEBUG, "ADL getTemperature failed", -1d);
    }

    /**
     * Reads one field from the OverdriveN performance status.
     *
     * @param context      the ADL context from {@link #createContext()}
     * @param adapterIndex ADL adapter index
     * @param fieldOffset  byte offset of the field within the status struct
     * @param what         the field being read, for the failure log
     * @return the raw field value, or -1 if unavailable
     */
    private static long performanceStatusField(MemorySegment context, int adapterIndex, long fieldOffset, String what) {
        MethodHandle perfGet = ADL2_OVERDRIVEN_PERFORMANCE_STATUS_GET;
        if (adapterIndex < 0 || perfGet == null) {
            return -1L;
        }
        return callInArenaLongOrDefault(arena -> {
            if (!supportsOverdriveN(context, adapterIndex, arena)) {
                return -1L;
            }
            MemorySegment perf = arena.allocate(PERF_STATUS_SIZE);
            if ((int) perfGet.invokeExact(context, adapterIndex, perf) == ADL_OK) {
                return (long) perf.get(JAVA_INT, fieldOffset);
            }
            return -1L;
        }, LOG, DEBUG, "ADL " + what + " failed", -1L);
    }

    /**
     * Reads one clock from the OverdriveN performance status, in MHz. ADL reports clocks in 10 kHz units.
     *
     * @param context      the ADL context from {@link #createContext()}
     * @param adapterIndex ADL adapter index
     * @param clockOffset  byte offset of the clock field within the status struct
     * @param what         the clock being read, for the failure log
     * @return the clock in MHz, or -1 if unavailable
     */
    private static long performanceClockMhz(MemorySegment context, int adapterIndex, long clockOffset, String what) {
        long raw = performanceStatusField(context, adapterIndex, clockOffset, what);
        return raw < 0 ? -1L : raw / ADL_ODN_CLOCK_UNITS_PER_MHZ;
    }

    /**
     * Gets the GPU core utilization as a percentage (0-100). The value is one field of the same OverdriveN performance
     * status struct the clock getters read.
     *
     * @param context      the ADL context from {@link #createContext()}
     * @param adapterIndex the adapter index
     * @return the utilization percentage, or -1 on failure
     */
    public static double getGpuUtilization(MemorySegment context, int adapterIndex) {
        return (double) performanceStatusField(context, adapterIndex, PERF_GPU_ACTIVITY_OFFSET, "getGpuUtilization");
    }

    /**
     * Gets the GPU core clock frequency in MHz.
     *
     * @param context      the ADL context from {@link #createContext()}
     * @param adapterIndex the adapter index
     * @return the core clock in MHz, or -1 on failure
     */
    public static long getCoreClockMhz(MemorySegment context, int adapterIndex) {
        return performanceClockMhz(context, adapterIndex, PERF_CORE_CLOCK_OFFSET, "getCoreClockMhz");
    }

    /**
     * Gets the GPU memory clock frequency in MHz.
     *
     * @param context      the ADL context from {@link #createContext()}
     * @param adapterIndex the adapter index
     * @return the memory clock in MHz, or -1 on failure
     */
    public static long getMemoryClockMhz(MemorySegment context, int adapterIndex) {
        return performanceClockMhz(context, adapterIndex, PERF_MEMORY_CLOCK_OFFSET, "getMemoryClockMhz");
    }

    /**
     * Gets the GPU power draw in watts.
     *
     * @param context      the ADL context from {@link #createContext()}
     * @param adapterIndex the adapter index
     * @return the power draw in watts, or -1 on failure
     */
    public static double getPowerDraw(MemorySegment context, int adapterIndex) {
        MethodHandle powerGet = ADL2_OVERDRIVE6_CURRENT_POWER_GET;
        if (adapterIndex < 0 || powerGet == null) {
            return -1d;
        }
        return callInArenaDoubleOrDefault(arena -> {
            // Power draw uses the Overdrive 6 API, so gate on OD6 (or newer) rather than Overdrive N. This
            // no longer rejects OD6-only cards; the return code still guards cards that don't implement the call.
            if (!supportsOverdrive6(context, adapterIndex, arena)) {
                return -1d;
            }
            MemorySegment power = arena.allocate(JAVA_INT);
            if ((int) powerGet.invokeExact(context, adapterIndex, 0, power) == ADL_OK) {
                return power.get(JAVA_INT, 0) / 256.0;
            }
            return -1d;
        }, LOG, DEBUG, "ADL getPowerDraw failed", -1d);
    }

    /**
     * Gets the GPU fan speed as a percentage.
     *
     * @param context      the ADL context from {@link #createContext()}
     * @param adapterIndex the adapter index
     * @return the fan speed percentage, or -1 on failure
     */
    public static double getFanSpeedPercent(MemorySegment context, int adapterIndex) {
        MethodHandle fanGet = ADL2_OVERDRIVEN_FAN_CONTROL_GET;
        if (adapterIndex < 0 || fanGet == null) {
            return -1d;
        }
        return callInArenaDoubleOrDefault(arena -> {
            if (!supportsOverdriveN(context, adapterIndex, arena)) {
                return -1d;
            }
            MemorySegment fan = arena.allocate(FAN_CONTROL_SIZE);
            if ((int) fanGet.invokeExact(context, adapterIndex, fan) == ADL_OK) {
                int mode = fan.get(JAVA_INT, FAN_CONTROL_MODE_OFFSET);
                if (mode == ADL_FAN_SPEED_MODE_PERCENT) {
                    return fan.get(JAVA_INT, FAN_CURRENT_SPEED_OFFSET);
                }
            }
            return -1d;
        }, LOG, DEBUG, "ADL getFanSpeedPercent failed", -1d);
    }
}
