/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.driver.common.unix;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import oshi.annotation.concurrent.NotThreadSafe;

/**
 * Reads pointer-sized values and NUL-terminated strings out of a process's {@code /proc/<pid>/as} address space,
 * buffering it a page at a time. Subclasses own the file descriptor and the native buffer, and supply the {@code pread}
 * that fills it.
 * <p>
 * Not thread-safe: each instance owns a single file descriptor and a reusable page buffer, so confine it to one thread
 * and {@link #close()} it when done.
 */
@NotThreadSafe
public abstract class ProcAddressSpace implements AutoCloseable {

    private static final Logger LOG = LoggerFactory.getLogger(ProcAddressSpace.class);

    /**
     * The size of a process's exec argument area: the 2 MiB that Solaris allows a 64-bit process for its arguments and
     * environment together ({@code NCARGS64}). No string in it can be longer, so it bounds a read whose terminator is
     * never found.
     */
    public static final int MAX_ARG_BYTES = 0x200000;

    private final ByteBuffer buffer;
    private final long pageSize;
    private long bufStart;
    // The bytes of the buffer the last read filled; zero when it holds nothing valid
    private int validBytes;
    // The string bytes this reader may still decode, shared by every string it reads
    private int stringBudget = MAX_ARG_BYTES;

    /**
     * Constructs a reader over a buffer of at least two pages.
     *
     * @param buffer   a view of the native buffer {@link #readPages(long)} fills; its byte order is set to native
     * @param pageSize the memory page size in bytes
     */
    protected ProcAddressSpace(ByteBuffer buffer, long pageSize) {
        this.buffer = buffer.order(ByteOrder.nativeOrder());
        this.pageSize = pageSize;
    }

    /**
     * Fills the whole buffer from the address space, starting at {@code offset}.
     *
     * @param offset the page-aligned address to read from
     * @return the number of bytes read, or a negative value on failure
     */
    protected abstract long readPages(long offset);

    /**
     * Closes the address space and releases the buffer.
     */
    @Override
    public abstract void close();

    /**
     * Reads a pointer-sized value at {@code addr}.
     *
     * @param addr      the address to read
     * @param increment the pointer size in bytes ({@code 8} for a 64-bit process, otherwise a 32-bit value)
     * @return the pointer value, or {@code 0} if the page could not be read
     */
    public long readPointer(long addr, long increment) {
        if (!ensureBuffered(addr, increment == 8 ? 8 : 4)) {
            return 0L;
        }
        return decodePointer(this.buffer, (int) (addr - this.bufStart), increment);
    }

    /**
     * Reads a NUL-terminated string at {@code addr}, reading further pages until the terminator. A string that cannot
     * be read to its terminator ends where the read failed.
     * <p>
     * The strings one reader decodes total at most {@link #MAX_ARG_BYTES}, the size of the area a process's arguments
     * and environment all come from, terminators included. That bounds the work when pointers overlap or repeat: a
     * process can rewrite its own tables. Past the budget, strings are truncated and then empty.
     *
     * @param addr the address to read
     * @return the string, or an empty string if the page could not be read
     */
    public String readString(long addr) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        long next = addr;
        while (this.stringBudget > 0 && ensureBuffered(next, 1)) {
            int start = (int) (next - this.bufStart);
            int end = Math.min(this.validBytes, start + this.stringBudget);
            int i = start;
            while (i < end && this.buffer.get(i) != 0) {
                bytes.write(this.buffer.get(i++));
            }
            this.stringBudget -= i - start;
            if (i < end) {
                // Found the terminator
                this.stringBudget--;
                break;
            }
            next = this.bufStart + i;
        }
        // Decode once, so a multi-byte character split across reads stays whole
        return new String(bytes.toByteArray(), StandardCharsets.UTF_8);
    }

    /**
     * Ensures the buffer holds {@code needed} bytes from {@code addr}, reading from the start of {@code addr}'s page if
     * it does not.
     *
     * @param addr   the first address needed
     * @param needed the number of bytes needed from {@code addr}
     * @return {@code true} if the bytes are buffered, {@code false} on read failure
     */
    private boolean ensureBuffered(long addr, int needed) {
        if (addr >= this.bufStart && addr - this.bufStart + needed <= this.validBytes) {
            return true;
        }
        // The read overwrites the buffer, so invalidate it first: a failed or short read must not leave bytes of an
        // earlier read looking valid.
        this.validBytes = 0;
        long newStart = Math.floorDiv(addr, this.pageSize) * this.pageSize;
        long result = readPages(newStart);
        if (result < addr - newStart + needed) {
            LOG.debug("Failed to read address space at {}: {} bytes read", addr, result);
            return false;
        }
        this.bufStart = newStart;
        this.validBytes = (int) Math.min(result, this.buffer.capacity());
        return true;
    }

    /**
     * Decodes a pointer-sized value from a buffer. For 32-bit pointers the value is read unsigned so high addresses
     * ({@code >= 0x80000000}) are not sign-extended.
     *
     * @param buffer    the buffer to read from
     * @param offset    the offset within the buffer
     * @param increment the pointer size in bytes ({@code 8} for 64-bit, otherwise 32-bit)
     * @return the decoded value
     */
    static long decodePointer(ByteBuffer buffer, int offset, long increment) {
        return increment == 8 ? buffer.getLong(offset) : Integer.toUnsignedLong(buffer.getInt(offset));
    }
}
