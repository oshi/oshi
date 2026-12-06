/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.jna.platform.windows;

import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.Structure;
import com.sun.jna.Structure.FieldOrder;
import com.sun.jna.platform.win32.WinDef.DWORDByReference;
import com.sun.jna.platform.win32.WinNT.HANDLE;
import com.sun.jna.win32.W32APIOptions;

/**
 * Extends JNA's Performance Data Helper mapping with the call that reads every instance of a wildcard counter, which it
 * does not provide.
 * <p>
 * This class should be considered non-API as it may be removed if/when its code is incorporated into the JNA project.
 */
public interface Pdh extends com.sun.jna.platform.win32.Pdh {

    /** The instance, loaded with the wide-character options so the call maps to {@code PdhGetRawCounterArrayW}. */
    Pdh INSTANCE = Native.load("Pdh", Pdh.class, W32APIOptions.DEFAULT_OPTIONS);

    /**
     * One instance's raw value in the array {@link #PdhGetRawCounterArray} fills: {@code PDH_RAW_COUNTER_ITEM_W}.
     */
    @FieldOrder({ "szName", "RawValue" })
    class PDH_RAW_COUNTER_ITEM extends Structure {
        /** The instance name, a wide string in the same buffer as the array. */
        public Pointer szName;
        /** The raw value. */
        public PDH_RAW_COUNTER RawValue;

        /** Creates an empty item. */
        public PDH_RAW_COUNTER_ITEM() {
            super();
        }

        /**
         * Reads an item from native memory.
         *
         * @param p the item's address
         */
        public PDH_RAW_COUNTER_ITEM(Pointer p) {
            super(p);
            read();
        }
    }

    /**
     * Reads the raw value of every instance of a wildcard counter.
     *
     * @param hCounter       the counter
     * @param lpdwBufferSize on input the size of {@code itemBuffer} in bytes, on output the size needed
     * @param lpdwItemCount  receives the number of items
     * @param itemBuffer     receives the items, followed by the instance names they point to; {@code null} with a size
     *                       of 0 to read the size needed
     * @return {@code ERROR_SUCCESS}, {@code PDH_MORE_DATA} if the buffer is too small, or another PDH error
     */
    int PdhGetRawCounterArray(HANDLE hCounter, DWORDByReference lpdwBufferSize, DWORDByReference lpdwItemCount,
            Pointer itemBuffer);
}
