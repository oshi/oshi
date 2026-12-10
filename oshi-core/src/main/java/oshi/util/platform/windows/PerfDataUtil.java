/*
 * Copyright 2018-2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.util.platform.windows;

import static oshi.util.LogLevel.ERROR;
import static oshi.util.LogLevel.WARN;

import java.util.ArrayList;
import java.util.List;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.sun.jna.Memory;
import com.sun.jna.platform.win32.BaseTSD.DWORD_PTR;
import com.sun.jna.platform.win32.PdhMsg;
import com.sun.jna.platform.win32.VersionHelpers;
import com.sun.jna.platform.win32.WinDef.DWORD;
import com.sun.jna.platform.win32.WinDef.DWORDByReference;
import com.sun.jna.platform.win32.WinError;
import com.sun.jna.platform.win32.WinNT.HANDLEByReference;

import oshi.annotation.concurrent.NotThreadSafe;
import oshi.annotation.concurrent.ThreadSafe;
import oshi.driver.common.windows.perfmon.PdhQuerySession;
import oshi.driver.common.windows.perfmon.PdhRawCounterItem;
import oshi.jna.ByRef.CloseableLONGLONGByReference;
import oshi.jna.Struct.CloseablePdhRawCounter;
import oshi.jna.platform.windows.Pdh;
import oshi.jna.platform.windows.Pdh.PDH_RAW_COUNTER_ITEM;
import oshi.util.FormatUtil;
import oshi.util.LogLevel;
import oshi.util.LogUtil;
import oshi.util.ParseUtil;
import oshi.util.Util;

/**
 * Helper class to centralize the boilerplate portions of PDH counter setup and allow applications to easily add, query,
 * and remove counters.
 */
@ThreadSafe
public final class PerfDataUtil {

    private static final Logger LOG = LoggerFactory.getLogger(PerfDataUtil.class);

    private static final DWORD_PTR PZERO = new DWORD_PTR(0);
    private static final DWORDByReference PDH_FMT_RAW = new DWORDByReference(new DWORD(Pdh.PDH_FMT_RAW));
    private static final Pdh PDH = Pdh.INSTANCE;

    private static final boolean IS_VISTA_OR_GREATER = VersionHelpers.IsWindowsVistaOrGreater();

    private PerfDataUtil() {
    }

    /**
     * Update a query and get the timestamp
     *
     * @param query The query to update all counters in
     * @return The update timestamp of the first counter in the query
     */
    public static long updateQueryTimestamp(HANDLEByReference query) {
        try (CloseableLONGLONGByReference pllTimeStamp = new CloseableLONGLONGByReference()) {
            int ret = IS_VISTA_OR_GREATER ? PDH.PdhCollectQueryDataWithTime(query.getValue(), pllTimeStamp)
                    : PDH.PdhCollectQueryData(query.getValue());
            // Due to race condition, initial update may fail with PDH_NO_DATA.
            int retries = 0;
            while (ret == PdhMsg.PDH_NO_DATA && retries++ < 3) {
                // Exponential fallback.
                Util.sleep(1 << retries);
                ret = IS_VISTA_OR_GREATER ? PDH.PdhCollectQueryDataWithTime(query.getValue(), pllTimeStamp)
                        : PDH.PdhCollectQueryData(query.getValue());
            }
            if (ret == WinError.ERROR_SUCCESS) {
                // Perf Counter timestamp is in local time
                return IS_VISTA_OR_GREATER ? ParseUtil.filetimeToUtcMs(pllTimeStamp.getValue().longValue(), true)
                        : System.currentTimeMillis();
            }
            return handleError(ret, WARN, "Failed to update counter.", 0L);
        }
    }

    /**
     * Open a pdh query
     *
     * @param q pointer to the query
     * @return true if successful
     */
    public static boolean openQuery(HANDLEByReference q) {
        int ret = PDH.PdhOpenQuery(null, PZERO, q);
        if (ret == WinError.ERROR_SUCCESS) {
            return true;
        }
        return handleError(ret, ERROR, "Failed to open PDH Query.", false);
    }

    /**
     * Close a pdh query
     *
     * @param q pointer to the query
     * @return true if successful
     */
    public static boolean closeQuery(HANDLEByReference q) {
        return WinError.ERROR_SUCCESS == PDH.PdhCloseQuery(q.getValue());
    }

    /**
     * Get value of pdh counter
     *
     * @param counter The counter to get the value of
     * @return long value of the counter, or negative value representing an error code
     */
    public static long queryCounter(HANDLEByReference counter) {
        try (CloseablePdhRawCounter counterValue = new CloseablePdhRawCounter()) {
            int ret = PDH.PdhGetRawCounterValue(counter.getValue(), PDH_FMT_RAW, counterValue);
            if (ret == WinError.ERROR_SUCCESS) {
                return counterValue.FirstValue;
            }
            return handleError(ret, WARN, "Failed to get counter.", (long) ret);
        }
    }

    /**
     * Get value of pdh counter's second value (base counters)
     *
     * @param counter The counter to get the value of
     * @return long value of the counter's second value, or negative value representing an error code
     */
    public static long querySecondCounter(HANDLEByReference counter) {
        try (CloseablePdhRawCounter counterValue = new CloseablePdhRawCounter()) {
            int ret = PDH.PdhGetRawCounterValue(counter.getValue(), PDH_FMT_RAW, counterValue);
            if (ret == WinError.ERROR_SUCCESS) {
                return counterValue.SecondValue;
            }
            return handleError(ret, WARN, "Failed to get counter.", (long) ret);
        }
    }

    /**
     * Get the raw value of every instance of a wildcard counter
     *
     * @param counter The counter, whose path names the instance {@code *}
     * @return the raw value of each instance, in the order PDH lists them, or {@code null} if the read failed
     */
    public static @Nullable List<PdhRawCounterItem> queryCounterArray(HANDLEByReference counter) {
        DWORDByReference size = new DWORDByReference(new DWORD(0));
        DWORDByReference count = new DWORDByReference(new DWORD(0));
        int ret = PDH.PdhGetRawCounterArray(counter.getValue(), size, count, null);
        // The array was read at the last collection, so it cannot grow between the two calls; the loop is a guard
        for (int attempt = 0; ret == PdhMsg.PDH_MORE_DATA && attempt < 3; attempt++) {
            try (Memory buffer = new Memory(size.getValue().longValue())) {
                ret = PDH.PdhGetRawCounterArray(counter.getValue(), size, count, buffer);
                if (ret == WinError.ERROR_SUCCESS) {
                    return readItems(buffer, count.getValue().intValue());
                }
            }
        }
        if (ret == WinError.ERROR_SUCCESS) {
            // No instances: the first call needs no buffer
            return new ArrayList<>();
        }
        handleError(ret, WARN, "Failed to get counter array.", 0L);
        return null;
    }

    private static List<PdhRawCounterItem> readItems(Memory buffer, int count) {
        List<PdhRawCounterItem> items = new ArrayList<>(count);
        if (count == 0) {
            // Structure.toArray() writes the first element unconditionally, so it cannot build an empty array
            return items;
        }
        for (PDH_RAW_COUNTER_ITEM item : (PDH_RAW_COUNTER_ITEM[]) new PDH_RAW_COUNTER_ITEM(buffer).toArray(count)) {
            String name = item.szName == null ? "" : item.szName.getWideString(0);
            int status = item.RawValue.CStatus;
            items.add(new PdhRawCounterItem(name,
                    status == PdhMsg.PDH_CSTATUS_VALID_DATA || status == PdhMsg.PDH_CSTATUS_NEW_DATA,
                    item.RawValue.FirstValue, item.RawValue.SecondValue));
        }
        return items;
    }

    /**
     * Adds a pdh counter to a query
     *
     * @param query Pointer to the query to add the counter
     * @param path  String name of the PerfMon counter. For Vista+, must be in English. Must localize this path for
     *              pre-Vista.
     * @param p     Pointer to the counter
     * @return true if successful
     */
    public static boolean addCounter(HANDLEByReference query, String path, HANDLEByReference p) {
        int ret = IS_VISTA_OR_GREATER ? PDH.PdhAddEnglishCounter(query.getValue(), path, PZERO, p)
                : PDH.PdhAddCounter(query.getValue(), path, PZERO, p);
        if (ret == WinError.ERROR_SUCCESS) {
            return true;
        }
        return handleError(ret, WARN, "Failed to add PDH Counter: " + path + ",", false);
    }

    /**
     * Remove a pdh counter
     *
     * @param p pointer to the counter
     * @return true if successful
     */
    public static boolean removeCounter(HANDLEByReference p) {
        return WinError.ERROR_SUCCESS == PDH.PdhRemoveCounter(p.getValue());
    }

    /**
     * Get the raw value of a single-instance pdh counter
     *
     * @param counter The counter to get the value of
     * @return the raw value, with an empty name, or {@code null} if the read failed
     */
    public static @Nullable PdhRawCounterItem queryRawCounter(HANDLEByReference counter) {
        try (CloseablePdhRawCounter counterValue = new CloseablePdhRawCounter()) {
            int ret = PDH.PdhGetRawCounterValue(counter.getValue(), PDH_FMT_RAW, counterValue);
            if (ret != WinError.ERROR_SUCCESS) {
                handleError(ret, WARN, "Failed to get counter.", 0L);
                return null;
            }
            int status = counterValue.CStatus;
            return new PdhRawCounterItem("",
                    status == PdhMsg.PDH_CSTATUS_VALID_DATA || status == PdhMsg.PDH_CSTATUS_NEW_DATA,
                    counterValue.FirstValue, counterValue.SecondValue);
        }
    }

    /**
     * Opens a pdh query to hold open across reads
     *
     * @return the open query, or {@code null} if it could not be opened
     */
    public static @Nullable PdhQuerySession openSession() {
        HANDLEByReference query = new HANDLEByReference();
        return openQuery(query) ? new JnaPdhQuerySession(query) : null;
    }

    /**
     * A pdh query held open across reads.
     */
    @NotThreadSafe
    private static final class JnaPdhQuerySession implements PdhQuerySession {
        private final HANDLEByReference query;
        private final List<HANDLEByReference> counters = new ArrayList<>();
        private boolean closed;

        private JnaPdhQuerySession(HANDLEByReference query) {
            this.query = query;
        }

        @Override
        public int addCounter(String path) {
            HANDLEByReference counter = new HANDLEByReference();
            if (closed || !PerfDataUtil.addCounter(query, path, counter)) {
                return -1;
            }
            counters.add(counter);
            return counters.size() - 1;
        }

        @Override
        public boolean collect() {
            return !closed && updateQueryTimestamp(query) > 0L;
        }

        @Override
        public @Nullable List<PdhRawCounterItem> readArray(int counter) {
            return closed ? null : queryCounterArray(counters.get(counter));
        }

        @Override
        public @Nullable PdhRawCounterItem readValue(int counter) {
            return closed ? null : queryRawCounter(counters.get(counter));
        }

        @Override
        public void close() {
            if (!closed) {
                closed = true;
                // Closing the query also closes its counters
                closeQuery(query);
            }
        }
    }

    static <T> T handleError(int ret, LogLevel level, String message, T defaultValue) {
        // Guarded because formatting the error code happens before the logging call
        if (LogUtil.isEnabled(LOG, level)) {
            LogUtil.logAtLevel(LOG, level, "{} Error code: {}", message, FormatUtil.formatError(ret));
        }
        return defaultValue;
    }
}
