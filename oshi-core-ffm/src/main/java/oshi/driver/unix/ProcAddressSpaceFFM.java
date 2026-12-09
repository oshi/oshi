/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.driver.unix;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import oshi.annotation.concurrent.NotThreadSafe;
import oshi.driver.common.unix.ProcAddressSpace;
import oshi.ffm.platform.unix.PosixLibcFunctions;

/**
 * Reads a process's {@code /proc/<pid>/as} address space via libc {@code pread}. Owns a confined arena holding the page
 * buffer, so it must be used and closed on the thread that opened it.
 */
@NotThreadSafe
public final class ProcAddressSpaceFFM extends ProcAddressSpace {

    private static final Logger LOG = LoggerFactory.getLogger(ProcAddressSpaceFFM.class);

    private final Arena arena;
    private final int fd;
    private final MemorySegment buffer;

    private ProcAddressSpaceFFM(Arena arena, int fd, MemorySegment buffer, long pageSize, int argBytes) {
        super(buffer.asByteBuffer(), pageSize, argBytes);
        this.arena = arena;
        this.fd = fd;
        this.buffer = buffer;
    }

    /**
     * Opens {@code /proc/<pid>/as} for reading.
     *
     * @param pid      the process ID
     * @param pageSize the memory page size in bytes
     * @param argBytes the size of the platform's exec argument area, which bounds the string bytes decoded
     * @return a reader, or {@code null} if the address space could not be opened (e.g. insufficient permission)
     */
    // The arena passes to the returned reader, which closes it; it is closed here only when no reader is returned
    @SuppressWarnings("MustBeClosedChecker")
    public static @Nullable ProcAddressSpaceFFM open(int pid, long pageSize, int argBytes) {
        String procas = "/proc/" + pid + "/as";
        Arena arena = Arena.ofConfined();
        try {
            MemorySegment buffer = arena.allocate(pageSize * 2);
            int fd = PosixLibcFunctions.open(arena.allocateFrom(procas), 0);
            if (fd >= 0) {
                return new ProcAddressSpaceFFM(arena, fd, buffer, pageSize, argBytes);
            }
            LOG.trace("No permission to read file: {} ", procas);
        } catch (Throwable e) {
            LOG.debug("Failed to open {}", procas, e);
        }
        arena.close();
        return null;
    }

    @Override
    protected long readPages(long offset) {
        try {
            return PosixLibcFunctions.pread(this.fd, this.buffer, this.buffer.byteSize(), offset);
        } catch (Throwable e) {
            LOG.debug("Failed to read address space at {}", offset, e);
            return -1L;
        }
    }

    @Override
    public void close() {
        try {
            PosixLibcFunctions.close(this.fd);
        } catch (Throwable e) {
            LOG.debug("Failed to close address space", e);
        } finally {
            this.arena.close();
        }
    }
}
