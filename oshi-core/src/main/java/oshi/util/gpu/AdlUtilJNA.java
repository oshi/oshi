/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.util.gpu;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.ToIntFunction;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.ptr.IntByReference;
import com.sun.jna.ptr.PointerByReference;

import oshi.annotation.concurrent.ThreadSafe;
import oshi.jna.platform.windows.Adl;
import oshi.jna.platform.windows.Adl.ADLODNFanControl;
import oshi.jna.platform.windows.Adl.ADLODNPerformanceStatus;
import oshi.jna.platform.windows.Adl.AdapterInfo;
import oshi.jna.platform.windows.Adl.AdlLibrary;
import oshi.jna.platform.windows.Adl.AdlMallocCallback;

/**
 * Optional runtime binding to the AMD Display Library (ADL) on Windows. All methods return sentinel values ({@code -1}
 * or {@code -1L}) when ADL is unavailable or a specific query fails.
 *
 * <p>
 * Only Overdrive N (Radeon RX 400 series and newer) is supported. Older Overdrive versions return -1.
 *
 * <p>
 * The native library is loaded once at class initialization. Each metric call pairs {@code ADL2_Main_Control_Create}
 * with {@code ADL2_Main_Control_Destroy} to correctly manage ADL's internal reference count, ensuring OSHI does not
 * interfere with other code in the same process that may also be managing the ADL lifecycle.
 *
 * <p>
 * Adapter bus-number-to-index mappings are enumerated once on first successful init and cached thereafter.
 */
@ThreadSafe
public final class AdlUtilJNA {

    private static final Logger LOG = LoggerFactory.getLogger(AdlUtilJNA.class);

    // ADLODNPerformanceStatus clock values are reported in 10 kHz units; divide by this to get MHz.
    private static final long ADL_ODN_CLOCK_UNITS_PER_MHZ = 100L;

    // -------------------------------------------------------------------------
    // Library loading (holder pattern — loads the .dll once)
    // -------------------------------------------------------------------------

    private static final class Holder {
        static final @Nullable AdlLibrary LIB;
        static final boolean LIBRARY_LOADED;
        // Strong reference prevents GC of the callback while ADL holds a native function pointer to it.
        // Uses raw Pointer (not Memory) because ADL frees the native allocation directly via C free().
        // Memory's destructor would double-free the same address.
        @SuppressWarnings("unused")
        static final @Nullable AdlMallocCallback MALLOC_CB;

        static {
            AdlLibrary lib = null;
            boolean loaded = false;
            AdlMallocCallback cb = null;
            try {
                try {
                    lib = Native.load("atiadlxx", AdlLibrary.class);
                } catch (UnsatisfiedLinkError e) {
                    lib = Native.load("atiadlxy", AdlLibrary.class);
                }
                cb = size -> {
                    if (size <= 0) {
                        return Pointer.NULL;
                    }
                    long addr = Native.malloc(size);
                    return addr == 0L ? Pointer.NULL : new Pointer(addr);
                };
                loaded = true;
                LOG.debug("ADL library loaded");
            } catch (UnsatisfiedLinkError | NoClassDefFoundError e) {
                LOG.debug("ADL library not available", e);
            }
            LIB = lib;
            LIBRARY_LOADED = loaded;
            MALLOC_CB = cb;
        }
    }

    private AdlUtilJNA() {
    }

    // Lazy adapter enumeration state — written once, read-only thereafter
    private static final Object ENUM_LOCK = new Object();
    private static volatile boolean adaptersEnumerated = false;
    private static final AtomicReference<Map<Integer, Integer>> BUS_TO_INDEX = new AtomicReference<>(
            Collections.emptyMap());

    // -------------------------------------------------------------------------
    // Context lifecycle
    // -------------------------------------------------------------------------

    /**
     * Creates an ADL context with {@code ADL2_Main_Control_Create}. Every query in this class takes a context, which
     * the caller holds for as long as it keeps querying, so that each query does not pay for creating and destroying
     * one. Contexts are independent of each other, so a context held here does not interfere with other code in the
     * process that uses ADL. Every context returned must be passed to {@link #destroyContext(Pointer)} exactly once.
     *
     * @return the ADL context, or {@code null} if ADL is unavailable or the context could not be created
     */
    public static @Nullable Pointer createContext() {
        AdlLibrary lib = Holder.LIB;
        if (!Holder.LIBRARY_LOADED || lib == null) {
            return null;
        }
        PointerByReference ctxRef = new PointerByReference();
        int ret = lib.ADL2_Main_Control_Create(Holder.MALLOC_CB, 1, ctxRef);
        if (ret == Adl.ADL_OK) {
            return ctxRef.getValue();
        }
        LOG.debug("ADL2_Main_Control_Create failed with code {}", ret);
        return null;
    }

    /**
     * Destroys a context with {@code ADL2_Main_Control_Destroy}. Must be called exactly once for each context returned
     * by {@link #createContext()}, and the context must not be used afterward.
     *
     * @param context the ADL context returned by {@link #createContext()}
     */
    public static void destroyContext(Pointer context) {
        AdlLibrary lib = Holder.LIB;
        if (lib != null) {
            lib.ADL2_Main_Control_Destroy(context);
        }
    }

    /**
     * Enumerates adapter mappings on first call after a successful init. Subsequent calls are no-ops. Must be called
     * with a context that has not been destroyed.
     *
     * @param context the ADL context pointer
     */
    private static void ensureAdaptersEnumerated(Pointer context) {
        if (adaptersEnumerated) {
            return;
        }
        // Double-checked locking so concurrent callers enumerate at most once
        synchronized (ENUM_LOCK) {
            if (adaptersEnumerated) {
                return;
            }
            Map<Integer, Integer> result = enumerateAdapters(context);
            if (result != null) {
                BUS_TO_INDEX.set(result);
                adaptersEnumerated = true;
                LOG.debug("ADL enumerated {} adapter(s)", BUS_TO_INDEX.get().size());
            } else {
                LOG.debug("ADL adapter enumeration failed; will retry on next call");
            }
        }
    }

    private static @Nullable Map<Integer, Integer> enumerateAdapters(Pointer ctx) {
        AdlLibrary lib = Holder.LIB;
        if (lib == null) {
            return null;
        }
        IntByReference numRef = new IntByReference();
        if (lib.ADL2_Adapter_NumberOfAdapters_Get(ctx, numRef) != Adl.ADL_OK) {
            return null;
        }
        int num = numRef.getValue();
        if (num <= 0) {
            return Collections.emptyMap();
        }
        AdapterInfo[] infos = (AdapterInfo[]) new AdapterInfo().toArray(num);
        for (AdapterInfo info : infos) {
            info.iSize = info.size();
        }
        if (lib.ADL2_Adapter_AdapterInfo_Get(ctx, infos, infos[0].size() * num) != Adl.ADL_OK) {
            return null;
        }
        Map<Integer, Integer> map = new HashMap<>();
        for (AdapterInfo info : infos) {
            if (info.iPresent != 0) {
                map.put(info.iBusNumber, info.iAdapterIndex);
            }
        }
        return Collections.unmodifiableMap(map);
    }

    private static boolean supportsOverdriveN(Pointer context, int adapterIndex) {
        return supportsOverdriveVersion(context, adapterIndex, Adl.ADL_OVERDRIVE_VERSION_N);
    }

    private static boolean supportsOverdrive6(Pointer context, int adapterIndex) {
        return supportsOverdriveVersion(context, adapterIndex, Adl.ADL_OVERDRIVE_VERSION_6);
    }

    private static boolean supportsOverdriveVersion(Pointer context, int adapterIndex, int minVersion) {
        AdlLibrary lib = Holder.LIB;
        if (lib == null) {
            return false;
        }
        IntByReference supported = new IntByReference();
        IntByReference enabled = new IntByReference();
        IntByReference version = new IntByReference();
        if (lib.ADL2_Overdrive_Caps(context, adapterIndex, supported, enabled, version) == Adl.ADL_OK) {
            return supported.getValue() != 0 && version.getValue() >= minVersion;
        }
        return false;
    }

    // -------------------------------------------------------------------------
    // Public API
    // -------------------------------------------------------------------------

    /**
     * Returns whether the ADL native library was successfully loaded. Does not indicate whether any AMD GPU is present
     * or whether {@code ADL2_Main_Control_Create} will succeed.
     *
     * @return true if the ADL library is available
     */
    public static boolean isAvailable() {
        return Holder.LIBRARY_LOADED;
    }

    /**
     * Finds the ADL adapter index for the given PCI bus number.
     *
     * @param context      ADL context from {@link #createContext()}
     * @param pciBusNumber PCI bus number
     * @return adapter index, or -1 if not found or ADL unavailable
     */
    public static int findAdapterIndex(Pointer context, int pciBusNumber) {
        if (!Holder.LIBRARY_LOADED) {
            return -1;
        }
        ensureAdaptersEnumerated(context);
        return BUS_TO_INDEX.get().getOrDefault(pciBusNumber, -1);
    }

    /**
     * Returns GPU temperature in degrees Celsius, or -1 if unavailable.
     *
     * @param context      ADL context from {@link #createContext()}
     * @param adapterIndex ADL adapter index from {@link #findAdapterIndex(Pointer, int)}
     * @return temperature in °C or -1
     */
    public static double getTemperature(Pointer context, int adapterIndex) {
        if (adapterIndex < 0) {
            return -1d;
        }
        AdlLibrary lib = Holder.LIB;
        if (lib == null) {
            return -1d;
        }
        if (!supportsOverdriveN(context, adapterIndex)) {
            return -1d;
        }
        IntByReference temp = new IntByReference();
        if (lib.ADL2_OverdriveN_Temperature_Get(context, adapterIndex, Adl.ADL_OVERDRIVE_TEMPERATURE_EDGE,
                temp) == Adl.ADL_OK) {
            return temp.getValue() / 1000.0;
        }
        return -1d;
    }

    /**
     * Reads one field from the OverdriveN performance status.
     *
     * @param context      ADL context from {@link #createContext()}
     * @param adapterIndex ADL adapter index
     * @param field        selects the field to read
     * @return the raw field value, or -1 if unavailable
     */
    private static int performanceStatusField(Pointer context, int adapterIndex,
            ToIntFunction<ADLODNPerformanceStatus> field) {
        if (adapterIndex < 0) {
            return -1;
        }
        AdlLibrary lib = Holder.LIB;
        if (lib == null) {
            return -1;
        }
        if (!supportsOverdriveN(context, adapterIndex)) {
            return -1;
        }
        ADLODNPerformanceStatus perf = new ADLODNPerformanceStatus();
        if (lib.ADL2_OverdriveN_PerformanceStatus_Get(context, adapterIndex, perf) == Adl.ADL_OK) {
            perf.read();
            return field.applyAsInt(perf);
        }
        return -1;
    }

    /**
     * Reads one clock from the OverdriveN performance status, in MHz. ADL reports clocks in 10 kHz units.
     *
     * @param context      ADL context from {@link #createContext()}
     * @param adapterIndex ADL adapter index
     * @param clock        selects the clock field to read
     * @return the clock in MHz, or -1 if unavailable
     */
    private static long performanceClockMhz(Pointer context, int adapterIndex,
            ToIntFunction<ADLODNPerformanceStatus> clock) {
        int raw = performanceStatusField(context, adapterIndex, clock);
        return raw < 0 ? -1L : raw / ADL_ODN_CLOCK_UNITS_PER_MHZ;
    }

    /**
     * Returns GPU core utilization as a percentage (0-100), or -1 if unavailable. The value is one field of the same
     * OverdriveN performance status struct the clock getters read.
     *
     * @param context      ADL context from {@link #createContext()}
     * @param adapterIndex ADL adapter index
     * @return utilization percentage or -1
     */
    public static double getGpuUtilization(Pointer context, int adapterIndex) {
        return performanceStatusField(context, adapterIndex, perf -> perf.iGPUActivityPercent);
    }

    /**
     * Returns GPU core clock speed in MHz, or -1 if unavailable. ADL reports clocks in 10 kHz units.
     *
     * @param context      ADL context from {@link #createContext()}
     * @param adapterIndex ADL adapter index
     * @return core clock in MHz or -1
     */
    public static long getCoreClockMhz(Pointer context, int adapterIndex) {
        return performanceClockMhz(context, adapterIndex, perf -> perf.iCoreClock);
    }

    /**
     * Returns GPU memory clock speed in MHz, or -1 if unavailable.
     *
     * @param context      ADL context from {@link #createContext()}
     * @param adapterIndex ADL adapter index
     * @return memory clock in MHz or -1
     */
    public static long getMemoryClockMhz(Pointer context, int adapterIndex) {
        return performanceClockMhz(context, adapterIndex, perf -> perf.iMemoryClock);
    }

    /**
     * Returns GPU power draw in watts, or -1 if unavailable. Uses the Overdrive 6 power API, which is available on
     * Overdrive 6 and newer adapters. Power is reported in units of 1/256 watts.
     *
     * @param context      ADL context from {@link #createContext()}
     * @param adapterIndex ADL adapter index
     * @return power in watts or -1
     */
    public static double getPowerDraw(Pointer context, int adapterIndex) {
        if (adapterIndex < 0) {
            return -1d;
        }
        AdlLibrary lib = Holder.LIB;
        if (lib == null) {
            return -1d;
        }
        // Power draw uses the Overdrive 6 API, so gate on OD6 (or newer) rather than Overdrive N. This
        // no longer rejects OD6-only cards; the return code still guards cards that don't implement the call.
        if (!supportsOverdrive6(context, adapterIndex)) {
            return -1d;
        }
        IntByReference power = new IntByReference();
        if (lib.ADL2_Overdrive6_CurrentPower_Get(context, adapterIndex, 0, power) == Adl.ADL_OK) {
            return power.getValue() / 256.0;
        }
        return -1d;
    }

    /**
     * Returns GPU fan speed as a percentage (0–100), or -1 if unavailable.
     *
     * @param context      ADL context from {@link #createContext()}
     * @param adapterIndex ADL adapter index
     * @return fan speed percentage or -1
     */
    public static double getFanSpeedPercent(Pointer context, int adapterIndex) {
        if (adapterIndex < 0) {
            return -1d;
        }
        AdlLibrary lib = Holder.LIB;
        if (lib == null) {
            return -1d;
        }
        if (!supportsOverdriveN(context, adapterIndex)) {
            return -1d;
        }
        ADLODNFanControl fan = new ADLODNFanControl();
        if (lib.ADL2_OverdriveN_FanControl_Get(context, adapterIndex, fan) == Adl.ADL_OK) {
            fan.read();
            if (fan.iFanControlMode == Adl.ADL_FAN_SPEED_MODE_PERCENT) {
                return fan.iCurrentFanSpeed;
            }
            // RPM mode: no max available here, return -1
        }
        return -1d;
    }
}
