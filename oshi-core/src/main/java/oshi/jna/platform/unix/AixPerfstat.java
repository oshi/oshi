/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.jna.platform.unix;

import java.util.Collections;
import java.util.Map;

import com.sun.jna.Library;
import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.platform.unix.aix.Perfstat;

/**
 * The {@code libperfstat} array queries, mapped to take a buffer rather than a structure array. JNA writes every field
 * of every element of a structure array before a call and reads them all back after it; these mappings leave the buffer
 * alone, so a caller can read only the fields it needs. Structure layouts still come from {@link Perfstat}. This class
 * should be considered non-API as it may be removed if/when its code is incorporated into the JNA project.
 */
public interface AixPerfstat extends Library {

    /** Allows the {@code lib.a(member.o)} syntax. */
    int RTLD_MEMBER = 0x40000;
    /** Makes the library's symbols available to libraries loaded later. */
    int RTLD_GLOBAL = 0x10000;
    /** Resolves symbols on first use. */
    int RTLD_LAZY = 0x4;

    AixPerfstat INSTANCE = load();

    /**
     * Loads the 64-bit member of {@code libperfstat.a}, falling back to the 32-bit one, as {@link Perfstat} does.
     *
     * @return the library
     */
    static AixPerfstat load() {
        Map<String, Object> options = Collections.singletonMap(Library.OPTION_OPEN_FLAGS,
                RTLD_MEMBER | RTLD_GLOBAL | RTLD_LAZY);
        try {
            return Native.load("/usr/lib/libperfstat.a(shr_64.o)", AixPerfstat.class, options);
        } catch (UnsatisfiedLinkError e) {
            return Native.load("/usr/lib/libperfstat.a(shr.o)", AixPerfstat.class, options);
        }
    }

    /**
     * Retrieves per-processor statistics.
     *
     * @param name          a {@code perfstat_id_t} naming the first processor, or {@code null} to count them
     * @param userbuff      the buffer to fill with {@code perfstat_cpu_t} entries, or {@code null} to count them
     * @param sizeofStruct  the size of {@code perfstat_cpu_t}
     * @param desiredNumber the number of entries the buffer holds, or 0 to count them
     * @return the number of entries filled, or the count; -1 on error
     */
    int perfstat_cpu(Pointer name, Pointer userbuff, int sizeofStruct, int desiredNumber);

    /**
     * Retrieves per-process statistics.
     *
     * @param name          a {@code perfstat_id_t} naming the first process, or {@code null} to count them
     * @param userbuff      the buffer to fill with {@code perfstat_process_t} entries, or {@code null} to count them
     * @param sizeofStruct  the size of {@code perfstat_process_t}
     * @param desiredNumber the number of entries the buffer holds, or 0 to count them
     * @return the number of entries filled, or the count; -1 on error
     */
    int perfstat_process(Pointer name, Pointer userbuff, int sizeofStruct, int desiredNumber);

    /**
     * Retrieves per-disk statistics.
     *
     * @param name          a {@code perfstat_id_t} naming the first disk, or {@code null} to count them
     * @param userbuff      the buffer to fill with {@code perfstat_disk_t} entries, or {@code null} to count them
     * @param sizeofStruct  the size of {@code perfstat_disk_t}
     * @param desiredNumber the number of entries the buffer holds, or 0 to count them
     * @return the number of entries filled, or the count; -1 on error
     */
    int perfstat_disk(Pointer name, Pointer userbuff, int sizeofStruct, int desiredNumber);

    /**
     * Retrieves per-interface statistics.
     *
     * @param name          a {@code perfstat_id_t} naming the first interface, or {@code null} to count them
     * @param userbuff      the buffer to fill with {@code perfstat_netinterface_t} entries, or {@code null} to count
     *                      them
     * @param sizeofStruct  the size of {@code perfstat_netinterface_t}
     * @param desiredNumber the number of entries the buffer holds, or 0 to count them
     * @return the number of entries filled, or the count; -1 on error
     */
    int perfstat_netinterface(Pointer name, Pointer userbuff, int sizeofStruct, int desiredNumber);

    /**
     * Retrieves per-protocol statistics.
     *
     * @param name          a {@code perfstat_id_t} naming the first protocol, or {@code null} to count them
     * @param userbuff      the buffer to fill with {@code perfstat_protocol_t} entries, or {@code null} to count them
     * @param sizeofStruct  the size of {@code perfstat_protocol_t}
     * @param desiredNumber the number of entries the buffer holds, or 0 to count them
     * @return the number of entries filled, or the count; -1 on error
     */
    int perfstat_protocol(Pointer name, Pointer userbuff, int sizeofStruct, int desiredNumber);
}
