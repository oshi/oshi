/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.ffm.platform.windows;

import static java.lang.foreign.MemoryLayout.structLayout;
import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_LONG;

import java.lang.foreign.MemoryLayout;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.StructLayout;
import java.lang.foreign.SymbolLookup;
import java.lang.invoke.MethodHandle;

public class PdhFFM extends WindowsForeignFunctions {

    private static final SymbolLookup Pdh = lib("Pdh");

    public static final int PDH_MORE_DATA = 0x800007D2;
    public static final int PDH_NO_DATA = 0x800007D5;

    private static final MethodHandle PdhOpenQuery = downcall(Pdh, "PdhOpenQueryW", JAVA_INT, ADDRESS, JAVA_LONG,
            ADDRESS);

    public static int PdhOpenQuery(MemorySegment dataSource, long userData, MemorySegment query) throws Throwable {
        return (int) PdhOpenQuery.invokeExact(dataSource, userData, query);
    }

    private static final MethodHandle PdhAddEnglishCounter = downcall(Pdh, "PdhAddEnglishCounterW", JAVA_INT, ADDRESS,
            ADDRESS, JAVA_LONG, ADDRESS);

    public static int PdhAddEnglishCounter(MemorySegment query, MemorySegment counterPath, long userData,
            MemorySegment counter) throws Throwable {
        return (int) PdhAddEnglishCounter.invokeExact(query, counterPath, userData, counter);
    }

    private static final MethodHandle PdhCollectQueryData = downcall(Pdh, "PdhCollectQueryData", JAVA_INT, ADDRESS);

    public static int PdhCollectQueryData(MemorySegment query) throws Throwable {
        return (int) PdhCollectQueryData.invokeExact(query);
    }

    private static final MethodHandle PdhGetRawCounterValue = downcall(Pdh, "PdhGetRawCounterValue", JAVA_INT, ADDRESS,
            ADDRESS, ADDRESS);

    public static int PdhGetRawCounterValue(MemorySegment counter, MemorySegment type, MemorySegment value)
            throws Throwable {
        return (int) PdhGetRawCounterValue.invokeExact(counter, type, value);
    }

    // PDH_RAW_COUNTER: CStatus(4) + TimeStamp(8) + pad(4) + FirstValue(8) + SecondValue(8) + MultiCount(4) + pad(4)
    // TimeStamp is a FILETIME, two DWORDs, so it is only 4-aligned and starts at offset 4. The padding
    // that 8-aligns the LONGLONGs goes after it (12 -> 16), not before it.
    public static final int PDH_CSTATUS_VALID_DATA = 0;
    public static final int PDH_CSTATUS_NEW_DATA = 1;

    public static final StructLayout PDH_RAW_COUNTER_LAYOUT = structLayout(JAVA_INT.withName("CStatus"),
            structLayout(JAVA_INT.withName("dwLowDateTime"), JAVA_INT.withName("dwHighDateTime")).withName("TimeStamp"),
            MemoryLayout.paddingLayout(4), JAVA_LONG.withName("FirstValue"), JAVA_LONG.withName("SecondValue"),
            JAVA_INT.withName("MultiCount"), MemoryLayout.paddingLayout(4));

    // PDH_RAW_COUNTER_ITEM_W: a pointer to the instance name, then a PDH_RAW_COUNTER, which the 8-byte pointer
    // leaves 8-aligned
    public static final StructLayout PDH_RAW_COUNTER_ITEM_LAYOUT = structLayout(ADDRESS.withName("szName"),
            PDH_RAW_COUNTER_LAYOUT.withName("RawValue"));

    private static final MethodHandle PdhGetRawCounterArrayW = downcall(Pdh, "PdhGetRawCounterArrayW", JAVA_INT,
            ADDRESS, ADDRESS, ADDRESS, ADDRESS);

    public static int PdhGetRawCounterArray(MemorySegment counter, MemorySegment bufferSize, MemorySegment itemCount,
            MemorySegment itemBuffer) throws Throwable {
        return (int) PdhGetRawCounterArrayW.invokeExact(counter, bufferSize, itemCount, itemBuffer);
    }

    private static final MethodHandle PdhCloseQuery = downcall(Pdh, "PdhCloseQuery", JAVA_INT, ADDRESS);

    public static int PdhCloseQuery(MemorySegment query) throws Throwable {
        return (int) PdhCloseQuery.invokeExact(query);
    }

}
