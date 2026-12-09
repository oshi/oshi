/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.driver.common.unix;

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

    private final ByteBuffer buffer;
    private final long pageSize;
    private long bufStart;
    private boolean bufValid;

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
        if (!ensurePage(addr)) {
            return 0L;
        }
        return decodePointer(this.buffer, (int) (addr - this.bufStart), increment);
    }

    /**
     * Reads a NUL-terminated string at {@code addr}. A string that runs past the end of the buffer is truncated there.
     *
     * @param addr the address to read
     * @return the string, or an empty string if the page could not be read
     */
    public String readString(long addr) {
        if (!ensurePage(addr)) {
            return "";
        }
        int start = (int) (addr - this.bufStart);
        int end = start;
        while (end < this.buffer.capacity() && this.buffer.get(end) != 0) {
            end++;
        }
        byte[] bytes = new byte[end - start];
        for (int i = 0; i < bytes.length; i++) {
            bytes[i] = this.buffer.get(start + i);
        }
        return new String(bytes, StandardCharsets.UTF_8);
    }

    /**
     * Ensures the page containing {@code addr} is at the start of the buffer, reading it if it is not already present.
     *
     * @param addr the address whose page must be buffered
     * @return {@code true} if the page is available, {@code false} on read failure
     */
    private boolean ensurePage(long addr) {
        // Reuse the buffer only if it holds a valid page covering addr
        if (this.bufValid && addr >= this.bufStart && addr - this.bufStart <= this.pageSize) {
            return true;
        }
        // The read overwrites the buffer, so invalidate the cached page first: a short read would otherwise leave
        // bufStart pointing at a page the buffer no longer fully holds.
        this.bufValid = false;
        long newStart = Math.floorDiv(addr, this.pageSize) * this.pageSize;
        long result = readPages(newStart);
        // May return less than asked but should be at least a full page
        if (result < this.pageSize) {
            LOG.debug("Failed to read page from address space: {} bytes read", result);
            return false;
        }
        this.bufStart = newStart;
        this.bufValid = true;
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
