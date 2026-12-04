/*
 * Copyright 2016-2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.jna.platform.mac;

import com.sun.jna.Native;
import com.sun.jna.NativeLong;
import com.sun.jna.Pointer;
import com.sun.jna.Structure;
import com.sun.jna.Structure.FieldOrder;
import com.sun.jna.ptr.IntByReference;

import oshi.jna.platform.unix.CLibrary;

/**
 * System class. This class should be considered non-API as it may be removed if/when its code is incorporated into the
 * JNA project.
 */
public interface SystemB extends com.sun.jna.platform.mac.SystemB, CLibrary {

    /** Flavor of {@code proc_pidinfo} listing a process's thread handles. */
    int PROC_PIDLISTTHREADS = 6;
    /** Flavor of {@code proc_pidinfo} reading a {@code struct proc_threadinfo} for a thread handle. */
    int PROC_PIDTHREADINFO = 5;

    /**
     * Gets information about a process into an untyped buffer.
     *
     * @param pid        the process ID
     * @param flavor     the kind of information, a {@code PROC_PID*} constant
     * @param arg        the argument that kind takes, such as a thread handle, or 0
     * @param buffer     the buffer to fill
     * @param buffersize the size of the buffer in bytes
     * @return the number of bytes written, or 0 or less on failure
     */
    int proc_pidinfo(int pid, int flavor, long arg, Pointer buffer, int buffersize);

    SystemB INSTANCE = Native.load("System", SystemB.class);

    /** Flavor of {@code processor_set_statistics} reading a {@code struct processor_set_load_info}. */
    int PROCESSOR_SET_LOAD_INFO = 4;
    /**
     * Size of {@code struct processor_set_load_info} in {@code natural_t} units: the task count, thread count, load
     * average and Mach factor, in that order.
     */
    int PROCESSOR_SET_LOAD_INFO_COUNT = 4;

    /**
     * Gets the name port of the host's default processor set.
     *
     * @param host       the host port
     * @param defaultSet receives the processor set's name port, a send right the caller deallocates
     * @return 0 ({@code KERN_SUCCESS}) on success
     */
    int processor_set_default(int host, IntByReference defaultSet);

    /**
     * Gets statistics for a processor set.
     *
     * @param pset   the processor set's name port
     * @param flavor the kind of statistics, such as {@link #PROCESSOR_SET_LOAD_INFO}
     * @param info   the buffer to fill
     * @param count  on input the buffer's size in {@code natural_t} units, on output the number filled
     * @return 0 ({@code KERN_SUCCESS}) on success
     */
    int processor_set_statistics(int pset, int flavor, int[] info, IntByReference count);

    int UTX_USERSIZE = 256;
    int UTX_LINESIZE = 32;
    int UTX_IDSIZE = 4;
    int UTX_HOSTSIZE = 256;

    /**
     * Mac connection info
     */
    @FieldOrder({ "ut_user", "ut_id", "ut_line", "ut_pid", "ut_type", "ut_tv", "ut_host", "ut_pad" })
    class MacUtmpx extends Structure {
        public byte[] ut_user = new byte[UTX_USERSIZE]; // login name
        public byte[] ut_id = new byte[UTX_IDSIZE]; // id
        public byte[] ut_line = new byte[UTX_LINESIZE]; // tty name
        public int ut_pid; // process id creating the entry
        public short ut_type; // type of this entry
        public Timeval ut_tv; // time entry was created
        public byte[] ut_host = new byte[UTX_HOSTSIZE]; // host name
        public int[] ut_pad = new int[16]; // __uint32_t ut_pad[16], reserved for future use
    }

    /**
     * Reads a line from the current file position in the utmp file. It returns a pointer to a structure containing the
     * fields of the line.
     * <p>
     * Not thread safe
     *
     * @return a {@link MacUtmpx} on success, and NULL on failure (which includes the "record not found" case)
     */
    MacUtmpx getutxent();

    @FieldOrder({ "ru_utime_sec", "ru_utime_usec", "ru_stime_sec", "ru_stime_usec", "ru_maxrss", "ru_ixrss", "ru_idrss",
            "ru_isrss", "ru_minflt", "ru_majflt", "ru_nswap", "ru_inblock", "ru_oublock", "ru_msgsnd", "ru_msgrcv",
            "ru_nsignals", "ru_nvcsw", "ru_nivcsw" })
    class Rusage extends Structure {
        public NativeLong ru_utime_sec;
        public int ru_utime_usec;
        public NativeLong ru_stime_sec;
        public int ru_stime_usec;
        public NativeLong ru_maxrss;
        public NativeLong ru_ixrss;
        public NativeLong ru_idrss;
        public NativeLong ru_isrss;
        public NativeLong ru_minflt;
        public NativeLong ru_majflt;
        public NativeLong ru_nswap;
        public NativeLong ru_inblock;
        public NativeLong ru_oublock;
        public NativeLong ru_msgsnd;
        public NativeLong ru_msgrcv;
        public NativeLong ru_nsignals;
        public NativeLong ru_nvcsw;
        public NativeLong ru_nivcsw;
    }

    int getrusage(int who, Rusage rusage);

    /**
     * Creates an endpoint for communication.
     *
     * @param domain   the communication domain
     * @param type     the socket type
     * @param protocol the protocol, or 0 for the default
     * @return a file descriptor, or -1 on error
     */
    int socket(int domain, int type, int protocol);

    /**
     * Controls a device. The request takes a variable argument list, so the argument must be passed as a vararg for the
     * arm64 calling convention, which passes variadic arguments on the stack.
     *
     * @param fd      the file descriptor
     * @param request the request code
     * @param args    the request argument
     * @return 0 on success, -1 on error
     */
    int ioctl(int fd, NativeLong request, Object... args);
}
