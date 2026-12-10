/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.driver.unix.aix.perfstat;

import java.nio.charset.StandardCharsets;

import org.jspecify.annotations.Nullable;

import com.sun.jna.Memory;
import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.platform.unix.aix.Perfstat;
import com.sun.jna.platform.unix.aix.Perfstat.perfstat_id_t;

import oshi.annotation.concurrent.ThreadSafe;

/**
 * Fills a native buffer from one of the {@code libperfstat} array queries, for the drivers to read only the fields they
 * need. Field offsets come from the {@link Perfstat} structure layouts, so JNA still computes them.
 */
@ThreadSafe
final class PerfstatBuffer {

    /** Size of {@code perfstat_id_t}. */
    static final int ID_SIZE = new perfstat_id_t().size();

    private PerfstatBuffer() {
    }

    /** One of the {@code libperfstat} array queries. */
    @FunctionalInterface
    interface Query {
        /**
         * Calls the query.
         *
         * @param name          the first entry's {@code perfstat_id_t}, or {@code null} to count the entries
         * @param userbuff      the buffer to fill, or {@code null} to count the entries
         * @param sizeofStruct  the size of one entry
         * @param desiredNumber the number of entries the buffer holds, or 0 to count them
         * @return the number of entries filled, or the count; -1 on error
         */
        int call(@Nullable Pointer name, @Nullable Pointer userbuff, int sizeofStruct, int desiredNumber);
    }

    /** A filled buffer and the number of entries in it. */
    static final class Filled {
        private final Memory buffer;
        private final int count;

        Filled(Memory buffer, int count) {
            this.buffer = buffer;
            this.count = count;
        }

        /**
         * Returns the buffer.
         *
         * @return the buffer
         */
        Memory buffer() {
            return buffer;
        }

        /**
         * Returns the number of entries filled.
         *
         * @return the number of entries
         */
        int count() {
            return count;
        }
    }

    /**
     * Counts the entries, then fills a buffer with them, starting from the first.
     *
     * @param query the query
     * @param size  the size of one entry
     * @return the filled buffer, or {@code null} if there are no entries or the query failed
     */
    static @Nullable Filled queryAll(Query query, int size) {
        int count = query.call(null, null, size, 0);
        return count > 0 ? fill(query, size, firstName(), count) : null;
    }

    /**
     * Fills a buffer with up to {@code count} entries, starting from the named one.
     *
     * @param query the query
     * @param size  the size of one entry
     * @param name  the first entry's {@code perfstat_id_t}
     * @param count the number of entries to allocate room for
     * @return the filled buffer, or {@code null} if the query failed or returned nothing
     */
    static @Nullable Filled fill(Query query, int size, Pointer name, int count) {
        Memory buffer = new Memory((long) size * count);
        int ret = query.call(name, buffer, size, count);
        return ret > 0 ? new Filled(buffer, Math.min(ret, count)) : null;
    }

    /**
     * Returns a {@code perfstat_id_t} whose name is empty, which starts a query at the first entry.
     *
     * @return the identifier
     */
    static Memory firstName() {
        Memory name = new Memory(ID_SIZE);
        name.clear();
        return name;
    }

    /**
     * Returns a {@code perfstat_id_t} holding the given name.
     *
     * @param value the name
     * @return the identifier
     */
    static Memory name(String value) {
        Memory name = firstName();
        byte[] bytes = value.getBytes(StandardCharsets.US_ASCII);
        name.write(0, bytes, 0, Math.min(bytes.length, ID_SIZE - 1));
        return name;
    }

    /**
     * Reads a fixed-length character array.
     *
     * @param p      the buffer
     * @param offset the array's offset
     * @param length the array's length
     * @return the characters up to the first NUL, or all of them if there is none
     */
    static String string(Pointer p, long offset, int length) {
        return Native.toString(p.getByteArray(offset, length));
    }
}
