/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.driver.unix;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.sun.jna.Memory;
import com.sun.jna.NativeLong;
import com.sun.jna.platform.unix.LibCAPI.size_t;

import oshi.annotation.concurrent.NotThreadSafe;
import oshi.driver.common.unix.ProcAddressSpace;
import oshi.jna.platform.unix.CLibrary;

/**
 * Reads a process's {@code /proc/<pid>/as} address space via libc {@code pread}. Shared by the Solaris and AIX JNA
 * {@code PsInfo} drivers, which read a process's argument and environment vectors this way.
 */
@NotThreadSafe
public final class ProcAddressSpaceReader extends ProcAddressSpace {

    private static final Logger LOG = LoggerFactory.getLogger(ProcAddressSpaceReader.class);

    private final CLibrary libc;
    private final int fd;
    private final Memory buffer;
    private final size_t bufSize;

    private ProcAddressSpaceReader(CLibrary libc, int fd, Memory buffer, int argBytes) {
        super(buffer.getByteBuffer(0, buffer.size()), buffer.size() / 2, argBytes);
        this.libc = libc;
        this.fd = fd;
        this.buffer = buffer;
        this.bufSize = new size_t(buffer.size());
    }

    /**
     * Opens {@code /proc/<pid>/as} for reading.
     *
     * @param libc     the platform C library providing {@code open}/{@code pread}/{@code close}
     * @param pid      the process ID
     * @param pageSize the memory page size in bytes
     * @param argBytes the size of the platform's exec argument area, which bounds the string bytes decoded
     * @return a reader, or {@code null} if the address space could not be opened (e.g. insufficient permission)
     */
    public static @Nullable ProcAddressSpaceReader open(CLibrary libc, int pid, long pageSize, int argBytes) {
        String procas = "/proc/" + pid + "/as";
        int fd = libc.open(procas, 0);
        if (fd < 0) {
            LOG.trace("No permission to read file: {} ", procas);
            return null;
        }
        return new ProcAddressSpaceReader(libc, fd, new Memory(pageSize * 2), argBytes);
    }

    @Override
    protected long readPages(long offset) {
        return this.libc.pread(this.fd, this.buffer, this.bufSize, new NativeLong(offset)).longValue();
    }

    @Override
    public void close() {
        this.libc.close(this.fd);
        this.buffer.close();
    }
}
