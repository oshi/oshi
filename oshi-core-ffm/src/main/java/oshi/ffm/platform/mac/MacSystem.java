/*
 * Copyright 2025-2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.ffm.platform.mac;

import static java.lang.foreign.MemoryLayout.PathElement.groupElement;
import static java.lang.foreign.MemoryLayout.paddingLayout;
import static java.lang.foreign.MemoryLayout.sequenceLayout;
import static java.lang.foreign.MemoryLayout.structLayout;
import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_BYTE;
import static java.lang.foreign.ValueLayout.JAVA_DOUBLE;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_LONG;
import static java.lang.foreign.ValueLayout.JAVA_SHORT;

import java.lang.foreign.MemoryLayout;
import java.lang.foreign.MemoryLayout.PathElement;
import java.lang.foreign.StructLayout;

/**
 * Constants and structures defined in MacOS header files
 */
public interface MacSystem {

    // host_statistics()
    int HOST_LOAD_INFO = 1; // System loading stats
    int HOST_VM_INFO = 2; // Virtual memory stats
    int HOST_CPU_LOAD_INFO = 3; // CPU load stats

    // host_statistics64()
    int HOST_VM_INFO64 = 4; // 64-bit virtual memory stats

    // host_cpu_load_info()
    int CPU_STATE_MAX = 4;
    int CPU_STATE_USER = 0;
    int CPU_STATE_SYSTEM = 1;
    int CPU_STATE_IDLE = 2;
    int CPU_STATE_NICE = 3;

    // host_processor_info() flavor
    int PROCESSOR_BASIC_INFO = 1;
    int PROCESSOR_CPU_LOAD_INFO = 2;

    // processor_set_statistics() flavor, and the size of struct processor_set_load_info in natural_t units: the task
    // count, thread count, load average and Mach factor, in that order
    int PROCESSOR_SET_LOAD_INFO = 4;
    int PROCESSOR_SET_LOAD_INFO_COUNT = 4;

    // Data size
    int UINT64_SIZE = (int) JAVA_LONG.byteSize();
    int INT_SIZE = (int) JAVA_INT.byteSize();

    // params.h
    int MAXCOMLEN = 16;
    int MAXPATHLEN = 1024;
    int PROC_PIDPATHINFO_MAXSIZE = MAXPATHLEN * 4;

    // proc_info.h
    int PROC_ALL_PIDS = 1;
    int PROC_PIDTASKALLINFO = 2;
    int PROC_PIDTBSDINFO = 3;
    int PROC_PIDTASKINFO = 4;
    int PROC_PIDVNODEPATHINFO = 9;

    // length of fs type name including null
    int MFSTYPENAMELEN = 16;
    // length of buffer for returned name
    int MNAMELEN = MAXPATHLEN;

    // fsstat paths
    int MNT_WAIT = 0x0001;
    int MNT_NOWAIT = 0x0010;
    int MNT_DWAIT = 0x0100;

    // resource.h
    int RUSAGE_INFO_V2 = 2;

    int PROC_PIDLISTFDS = 1;
    int PROX_FDTYPE_SOCKET = 2;
    int PROC_PIDFDSOCKETINFO = 3;
    int TSI_T_NTIMERS = 4;
    int SOCKINFO_IN = 1;
    int SOCKINFO_TCP = 2;

    int UTX_USERSIZE = 256;
    int UTX_LINESIZE = 32;
    int UTX_IDSIZE = 4;
    int UTX_HOSTSIZE = 256;

    // utmpx entry types (utmpx.h)
    int LOGIN_PROCESS = 6; // Session leader of a logged in user
    int USER_PROCESS = 7; // Normal process

    // getaddrinfo flags (netdb.h)
    int AI_CANONNAME = 2;

    // Maximum hostname length (sys/param.h)
    int HOST_NAME_MAX = 255;

    int AF_INET = 2; // The Internet Protocol version 4 (IPv4) address family.
    int AF_INET6 = 30; // The Internet Protocol version 6 (IPv6) address family.

    StructLayout PROC_BSD_INFO = structLayout(//
            JAVA_INT.withName("pbi_flags"), //
            JAVA_INT.withName("pbi_status"), //
            JAVA_INT.withName("pbi_xstatus"), //
            JAVA_INT.withName("pbi_pid"), //
            JAVA_INT.withName("pbi_ppid"), //
            JAVA_INT.withName("pbi_uid"), //
            JAVA_INT.withName("pbi_gid"), //
            JAVA_INT.withName("pbi_ruid"), //
            JAVA_INT.withName("pbi_rgid"), //
            JAVA_INT.withName("pbi_svuid"), //
            JAVA_INT.withName("pbi_svgid"), //
            JAVA_INT.withName("rfu_1"), //
            sequenceLayout(MAXCOMLEN, JAVA_BYTE).withName("pbi_comm"), //
            sequenceLayout(2 * MAXCOMLEN, JAVA_BYTE).withName("pbi_name"), //
            JAVA_INT.withName("pbi_nfiles"), //
            JAVA_INT.withName("pbi_pgid"), //
            JAVA_INT.withName("pbi_pjobc"), //
            JAVA_INT.withName("e_tdev"), //
            JAVA_INT.withName("e_tpgid"), //
            JAVA_INT.withName("pbi_nice"), //
            JAVA_LONG.withName("pbi_start_tvsec"), //
            JAVA_LONG.withName("pbi_start_tvusec") //
    );
    PathElement PBI_STATUS = groupElement("pbi_status");
    PathElement PBI_FLAGS = groupElement("pbi_flags");
    PathElement PBI_PPID = groupElement("pbi_ppid");
    PathElement PBI_UID = groupElement("pbi_uid");
    PathElement PBI_GID = groupElement("pbi_gid");
    PathElement PBI_COMM = groupElement("pbi_comm");
    PathElement PBI_NFILES = groupElement("pbi_nfiles");
    PathElement PBI_START_TVSEC = groupElement("pbi_start_tvsec");
    PathElement PBI_START_TVUSEC = groupElement("pbi_start_tvusec");

    StructLayout PROC_TASK_INFO = structLayout(//
            JAVA_LONG.withName("pti_virtual_size"), // virtual memory size (bytes)
            JAVA_LONG.withName("pti_resident_size"), // resident memory size (bytes)
            JAVA_LONG.withName("pti_total_user"), // total time (nanoseconds)
            JAVA_LONG.withName("pti_total_system"), //
            JAVA_LONG.withName("pti_threads_user"), // existing threads only
            JAVA_LONG.withName("pti_threads_system"), //
            JAVA_INT.withName("pti_policy"), // default policy for new threads
            JAVA_INT.withName("pti_faults"), // number of page faults
            JAVA_INT.withName("pti_pageins"), // number of actual pageins
            JAVA_INT.withName("pti_cow_faults"), // number of copy-on-write faults
            JAVA_INT.withName("pti_messages_sent"), // number of messages sent
            JAVA_INT.withName("pti_messages_received"), // number of messages received
            JAVA_INT.withName("pti_syscalls_mach"), // number of mach system calls
            JAVA_INT.withName("pti_syscalls_unix"), // number of unix system calls
            JAVA_INT.withName("pti_csw"), // number of context switches
            JAVA_INT.withName("pti_threadnum"), // number of threads in the task
            JAVA_INT.withName("pti_numrunning"), // number of running threads
            JAVA_INT.withName("pti_priority") // task priority
    );
    PathElement PTI_VIRTUAL_SIZE = groupElement("pti_virtual_size");
    PathElement PTI_RESIDENT_SIZE = groupElement("pti_resident_size");
    PathElement PTI_TOTAL_USER = groupElement("pti_total_user");
    PathElement PTI_TOTAL_SYSTEM = groupElement("pti_total_system");
    PathElement PTI_FAULTS = groupElement("pti_faults");
    PathElement PTI_PAGEINS = groupElement("pti_pageins");
    PathElement PTI_CSW = groupElement("pti_csw");
    PathElement PTI_THREADNUM = groupElement("pti_threadnum");
    PathElement PTI_PRIORITY = groupElement("pti_priority");

    StructLayout PROC_TASK_ALL_INFO = structLayout(//
            PROC_BSD_INFO.withName("pbsd"), //
            PROC_TASK_INFO.withName("ptinfo") //
    );
    PathElement PBSD = groupElement("pbsd");
    PathElement PTINFO = groupElement("ptinfo");

    StructLayout PASSWD = structLayout(//
            ADDRESS.withName("pw_name"), // user name
            ADDRESS.withName("pw_passwd"), // encrypted password
            JAVA_INT.withName("pw_uid"), // user uid
            JAVA_INT.withName("pw_gid"), // user gid
            JAVA_LONG.withName("pw_change"), // password change time
            ADDRESS.withName("pw_class"), // user access class
            ADDRESS.withName("pw_gecos"), // Honeywell login info
            ADDRESS.withName("pw_dir"), // home directory
            ADDRESS.withName("pw_shell"), // default shell
            JAVA_LONG.withName("pw_expire") // account expiration
    );

    StructLayout GROUP = structLayout(//
            ADDRESS.withName("gr_name"), // group name
            ADDRESS.withName("gr_passwd"), // group password
            ADDRESS.withName("gr_gid"), // group id
            ADDRESS.withName("gr_mem") // group members
    );

    StructLayout RUSAGEINFOV2 = structLayout(//
            sequenceLayout(16, JAVA_BYTE).withName("ri_uuid"), //
            JAVA_LONG.withName("ri_user_time"), //
            JAVA_LONG.withName("ri_system_time"), //
            JAVA_LONG.withName("ri_pkg_idle_wkups"), //
            JAVA_LONG.withName("ri_interrupt_wkups"), //
            JAVA_LONG.withName("ri_pageins"), //
            JAVA_LONG.withName("ri_wired_size"), //
            JAVA_LONG.withName("ri_resident_size"), //
            JAVA_LONG.withName("ri_phys_footprint"), //
            JAVA_LONG.withName("ri_proc_start_abstime"), //
            JAVA_LONG.withName("ri_proc_exit_abstime"), //
            JAVA_LONG.withName("ri_child_user_time"), //
            JAVA_LONG.withName("ri_child_system_time"), //
            JAVA_LONG.withName("ri_child_pkg_idle_wkups"), //
            JAVA_LONG.withName("ri_child_interrupt_wkups"), //
            JAVA_LONG.withName("ri_child_pageins"), //
            JAVA_LONG.withName("ri_child_elapsed_abstime"), //
            JAVA_LONG.withName("ri_diskio_bytesread"), //
            JAVA_LONG.withName("ri_diskio_byteswritten") //
    );
    PathElement RI_DISKIO_BYTESREAD = groupElement("ri_diskio_bytesread");
    PathElement RI_DISKIO_BYTESWRITTEN = groupElement("ri_diskio_byteswritten");
    PathElement RI_PHYS_FOOTPRINT = groupElement("ri_phys_footprint");

    StructLayout VNODE_INFO_PATH = structLayout(//
            // sizeof(struct vnode_info); paddingLayout takes bytes, not bits
            paddingLayout(152), sequenceLayout(MAXPATHLEN, JAVA_BYTE).withName("vip_path"));
    PathElement VIP_PATH = groupElement("vip_path");

    StructLayout VNODE_PATH_INFO = structLayout(//
            VNODE_INFO_PATH.withName("pvi_cdir"), //
            VNODE_INFO_PATH.withName("pvi_rdir") //
    );
    PathElement PVI_CDIR = groupElement("pvi_cdir");

    StructLayout TIMEVAL = structLayout(//
            JAVA_LONG.withName("tv_sec"), // seconds
            JAVA_INT.withName("tv_usec"), // microseconds
            paddingLayout(4) // pad to the 8-byte alignment of struct timeval on macOS 64-bit
    );

    StructLayout RLIMIT = structLayout(//
            JAVA_LONG.withName("rlim_cur"), // current (soft) limit
            JAVA_LONG.withName("rlim_max") // hard limit
    );
    PathElement RLIM_CUR = groupElement("rlim_cur");
    PathElement RLIM_MAX = groupElement("rlim_max");

    StructLayout STATFS = structLayout(//
            JAVA_INT.withName("f_bsize"), // fundamental file system block size
            JAVA_INT.withName("f_iosize"), // optimal transfer block size
            JAVA_LONG.withName("f_blocks"), // total data blocks in file system
            JAVA_LONG.withName("f_bfree"), // free blocks in fs
            JAVA_LONG.withName("f_bavail"), // free blocks avail to non-superuser
            JAVA_LONG.withName("f_files"), // total file nodes in file system
            JAVA_LONG.withName("f_ffree"), // free file nodes in fs
            sequenceLayout(2, JAVA_INT).withName("f_fsid"), // file system id
            JAVA_INT.withName("f_owner"), // user that mounted the filesystem
            JAVA_INT.withName("f_type"), // type of filesystem
            JAVA_INT.withName("f_flags"), // copy of mount exported flags
            JAVA_INT.withName("f_fssubtype"), // fs sub-type (flavor)
            sequenceLayout(MFSTYPENAMELEN, JAVA_BYTE).withName("f_fstypename"), // fs type name
            sequenceLayout(MAXPATHLEN, JAVA_BYTE).withName("f_mntonname"), // directory on which mounted
            sequenceLayout(MAXPATHLEN, JAVA_BYTE).withName("f_mntfromname"), // mounted filesystem
            JAVA_INT.withName("f_flags_ext"), // extended flags
            paddingLayout(7 * 4).withName("f_reserved") // uint32_t f_reserved[7], for future use
    );
    PathElement F_BSIZE = groupElement("f_bsize");
    PathElement F_BLOCKS = groupElement("f_blocks");
    PathElement F_BFREE = groupElement("f_bfree");
    PathElement F_BAVAIL = groupElement("f_bavail");
    PathElement F_FILES = groupElement("f_files");
    PathElement F_FFREE = groupElement("f_ffree");
    PathElement F_FSTYPENAME = groupElement("f_fstypename");
    PathElement F_FLAGS = groupElement("f_flags");
    PathElement F_MNTONNAME = groupElement("f_mntonname");
    PathElement F_MNTFROMNAME = groupElement("f_mntfromname");

    StructLayout PROC_FD_INFO = structLayout(//
            JAVA_INT.withName("proc_fd"), //
            JAVA_INT.withName("proc_fdtype") //
    );
    PathElement PROC_FD = groupElement("proc_fd");
    PathElement PROC_FDTYPE = groupElement("proc_fdtype");

    StructLayout IN_SOCK_INFO = structLayout(//
            JAVA_INT.withName("insi_fport"), // foreign port
            JAVA_INT.withName("insi_lport"), // local port
            JAVA_LONG.withName("insi_gencnt"), // generation count
            JAVA_INT.withName("insi_flags"), // generic IP/datagram flags
            JAVA_INT.withName("insi_flow"), // flow info
            JAVA_BYTE.withName("insi_vflag"), // inet version flag
            JAVA_BYTE.withName("insi_ip_ttl"), // time to live
            paddingLayout(2), // align to 4 byte boundary
            JAVA_INT.withName("rfu_1"), // reserved
            sequenceLayout(4, JAVA_INT).withName("insi_faddr"), // foreign host table entry
            sequenceLayout(4, JAVA_INT).withName("insi_laddr"), // local host table entry
            JAVA_BYTE.withName("insi_v4"), // type of service
            paddingLayout(3), // align insi_v6 to 4 byte boundary
            structLayout(// insi_v6, not read but must be sized correctly: it terminates in_sockinfo
                    JAVA_BYTE.withName("in6_hlim"), //
                    paddingLayout(3), // align in6_cksum to 4 byte boundary
                    JAVA_INT.withName("in6_cksum"), //
                    JAVA_SHORT.withName("in6_ifindex"), //
                    JAVA_SHORT.withName("in6_hops") //
            ).withName("insi_v6") //
    );
    PathElement INSI_FPORT = groupElement("insi_fport");
    PathElement INSI_LPORT = groupElement("insi_lport");
    PathElement INSI_VFLAG = groupElement("insi_vflag");
    PathElement INSI_FADDR = groupElement("insi_faddr");
    PathElement INSI_LADDR = groupElement("insi_laddr");

    StructLayout TCP_SOCK_INFO = structLayout(//
            IN_SOCK_INFO.withName("tcpsi_ini"), //
            JAVA_INT.withName("tcpsi_state"), //
            sequenceLayout(TSI_T_NTIMERS, JAVA_INT).withName("tcpsi_timer"), //
            JAVA_INT.withName("tcpsi_mss"), //
            JAVA_INT.withName("tcpsi_flags"), //
            JAVA_INT.withName("rfu_1"), //
            JAVA_LONG.withName("tcpsi_tp") // opaque handle of TCP protocol control block
    );
    PathElement TCPSI_INI = groupElement("tcpsi_ini");
    PathElement TCPSI_STATE = groupElement("tcpsi_state");

    StructLayout PROC_FILE_INFO = structLayout(JAVA_INT.withName("fi_openflags"), JAVA_INT.withName("fi_status"),
            JAVA_LONG.withName("fi_offset"), JAVA_INT.withName("fi_type"), JAVA_INT.withName("fi_guardflags"));

    StructLayout SOCKET_INFO = structLayout(//
            sequenceLayout(17, JAVA_LONG).withName("soi_stat"), // vinfo_stat
            JAVA_LONG.withName("soi_so"), // opaque handle of socket
            JAVA_LONG.withName("soi_pcb"), // opaque handle of protocol control block
            JAVA_INT.withName("soi_type"), //
            JAVA_INT.withName("soi_protocol"), //
            JAVA_INT.withName("soi_family"), //
            JAVA_SHORT.withName("soi_options"), //
            JAVA_SHORT.withName("soi_linger"), //
            JAVA_SHORT.withName("soi_state"), //
            JAVA_SHORT.withName("soi_qlen"), //
            JAVA_SHORT.withName("soi_incqlen"), //
            JAVA_SHORT.withName("soi_qlimit"), //
            JAVA_SHORT.withName("soi_timeo"), //
            JAVA_SHORT.withName("soi_error"), //
            JAVA_INT.withName("soi_oobmark"), //
            sequenceLayout(6, JAVA_INT).withName("soi_rcv"), // sockbuf_info
            sequenceLayout(6, JAVA_INT).withName("soi_snd"), // sockbuf_info
            JAVA_INT.withName("soi_kind"), //
            JAVA_INT.withName("rfu_1"), // reserved
            // We only consider 2 of the 7 possible union structures, max size is 528 bytes
            paddingLayout(528).withName("soi_proto") // Union for Pri structure
    );
    PathElement SOI_FAMILY = groupElement("soi_family");
    PathElement SOI_KIND = groupElement("soi_kind");
    PathElement SOI_QLEN = groupElement("soi_qlen");
    PathElement SOI_INCQLEN = groupElement("soi_incqlen");
    PathElement SOI_RCV = groupElement("soi_rcv");
    PathElement SOI_SND = groupElement("soi_snd");
    PathElement SOI_PROTO = groupElement("soi_proto");

    StructLayout SOCKET_FD_INFO = structLayout(//
            PROC_FILE_INFO.withName("pfi"), //
            SOCKET_INFO.withName("psi") //
    );
    PathElement PFI = groupElement("pfi");
    PathElement PSI = groupElement("psi");

    // utmpx structure (utmpx.h) — MacOS-specific layout
    // Fields: ut_user, ut_id, ut_line, ut_pid, ut_type, ut_tv (timeval: tv_sec long + tv_usec int + 4 pad), ut_host,
    // ut_pad
    StructLayout UTMPX = structLayout(//
            sequenceLayout(UTX_USERSIZE, JAVA_BYTE).withName("ut_user"), // login name [0..255]
            sequenceLayout(UTX_IDSIZE, JAVA_BYTE).withName("ut_id"), // id [256..259]
            sequenceLayout(UTX_LINESIZE, JAVA_BYTE).withName("ut_line"), // tty name [260..291]
            JAVA_INT.withName("ut_pid"), // process id [292..295]
            JAVA_SHORT.withName("ut_type"), // entry type [296..297]
            paddingLayout(6), // align ut_tv (its tv_sec is a long) to 8-byte boundary [298..303]
            // nested rather than flattened so the audit can check ut_tv's offset against the header
            structLayout(JAVA_LONG.withName("tv_sec"), // tv_sec [304..311]
                    JAVA_INT.withName("tv_usec"), // tv_usec [312..315]
                    paddingLayout(4) // timeval's own tail padding [316..319]
            ).withName("ut_tv"), sequenceLayout(UTX_HOSTSIZE, JAVA_BYTE).withName("ut_host"), // host name [320..575]
            sequenceLayout(16, JAVA_INT).withName("ut_pad") // __uint32_t ut_pad[16], reserved [576..639]
    );
    PathElement UT_USER = groupElement("ut_user");
    PathElement UT_LINE = groupElement("ut_line");
    PathElement UT_PID = groupElement("ut_pid");
    PathElement UT_TYPE = groupElement("ut_type");
    PathElement UT_TV = groupElement("ut_tv");
    PathElement UT_TV_SEC = groupElement("tv_sec");
    PathElement UT_TV_USEC = groupElement("tv_usec");
    PathElement UT_HOST = groupElement("ut_host");

    // addrinfo structure (netdb.h)
    StructLayout ADDRINFO = structLayout(//
            JAVA_INT.withName("ai_flags"), //
            JAVA_INT.withName("ai_family"), //
            JAVA_INT.withName("ai_socktype"), //
            JAVA_INT.withName("ai_protocol"), //
            JAVA_INT.withName("ai_addrlen"), //
            paddingLayout(4), // align pointer to 8 bytes
            // BSD orders ai_canonname before ai_addr; glibc is the other way round
            ADDRESS.withName("ai_canonname"), //
            ADDRESS.withName("ai_addr"), //
            ADDRESS.withName("ai_next") //
    );
    PathElement AI_FLAGS = groupElement("ai_flags");
    PathElement ADDRINFO_CANONNAME = groupElement("ai_canonname");

    // CGPoint structure (CoreGraphics/CGGeometry.h)
    StructLayout CG_POINT = structLayout(//
            JAVA_DOUBLE.withName("x"), // CGFloat (double on 64-bit)
            JAVA_DOUBLE.withName("y") //
    );

    // CGSize structure (CoreGraphics/CGGeometry.h)
    StructLayout CG_SIZE = structLayout(//
            JAVA_DOUBLE.withName("width"), // CGFloat
            JAVA_DOUBLE.withName("height") //
    );

    // CGRect structure (CoreGraphics/CGGeometry.h)
    StructLayout CG_RECT = structLayout(//
            CG_POINT.withName("origin"), //
            CG_SIZE.withName("size") //
    );
    PathElement CG_ORIGIN = groupElement("origin");
    PathElement CG_SIZE_ELEM = groupElement("size");
    PathElement CG_X = groupElement("x");
    PathElement CG_Y = groupElement("y");
    PathElement CG_WIDTH = groupElement("width");
    PathElement CG_HEIGHT = groupElement("height");

    // host_cpu_load_info structure (cpu_ticks[CPU_STATE_MAX])
    StructLayout HOST_CPU_LOAD_INFO_DATA = structLayout(//
            sequenceLayout(CPU_STATE_MAX, JAVA_INT).withName("cpu_ticks") //
    );
    PathElement CPU_TICKS = groupElement("cpu_ticks");

    // VM Statistics structure for host_statistics calls
    StructLayout VM_STATISTICS = structLayout(//
            JAVA_INT.withName("free_count"), // # of pages free
            JAVA_INT.withName("active_count"), // # of pages active
            JAVA_INT.withName("inactive_count"), // # of pages inactive
            JAVA_INT.withName("wire_count"), // # of pages wired down
            JAVA_INT.withName("zero_fill_count"), // # of zero fill pages
            JAVA_INT.withName("reactivations"), // # of pages reactivated
            JAVA_INT.withName("pageins"), // # of pageins
            JAVA_INT.withName("pageouts"), // # of pageouts
            JAVA_INT.withName("faults"), // # of faults
            JAVA_INT.withName("cow_faults"), // # of copy-on-writes
            JAVA_INT.withName("lookups"), // object cache lookups
            JAVA_INT.withName("hits"), // object cache hits
            JAVA_INT.withName("purgeable_count"), // # of pages purgeable
            JAVA_INT.withName("purges"), // # of pages purged
            JAVA_INT.withName("speculative_count") // # of pages speculative
    );
    PathElement VM_FREE_COUNT = groupElement("free_count");
    PathElement VM_INACTIVE_COUNT = groupElement("inactive_count");
    PathElement VM_PAGEINS = groupElement("pageins");
    PathElement VM_PAGEOUTS = groupElement("pageouts");

    StructLayout XSW_USAGE = MemoryLayout.structLayout(//
            JAVA_LONG.withName("xsu_total"), // total pages
            JAVA_LONG.withName("xsu_avail"), // available pages
            JAVA_LONG.withName("xsu_used"), // used pages
            JAVA_INT.withName("xsu_pagesize"), // page size
            JAVA_INT.withName("xsu_encrypted") // boolean padded to int
    );
    PathElement XSW_USAGE_USED = groupElement("xsu_used");
    PathElement XSW_USAGE_TOTAL = groupElement("xsu_total");

    // SMC (System Management Controller) structures
    // SMCKeyDataVers: major(1) + minor(1) + build(1) + reserved(1) + release(2) = 6 bytes
    StructLayout SMC_KEY_DATA_VERS = structLayout(//
            JAVA_BYTE.withName("major"), //
            JAVA_BYTE.withName("minor"), //
            JAVA_BYTE.withName("build"), //
            JAVA_BYTE.withName("reserved"), //
            JAVA_SHORT.withName("release") //
    );

    // SMCKeyDataPLimitData: version(2) + length(2) + cpuPLimit(4) + gpuPLimit(4) + memPLimit(4) = 16 bytes
    StructLayout SMC_KEY_DATA_PLIMIT = structLayout(//
            JAVA_SHORT.withName("version"), //
            JAVA_SHORT.withName("length"), //
            JAVA_INT.withName("cpuPLimit"), //
            JAVA_INT.withName("gpuPLimit"), //
            JAVA_INT.withName("memPLimit") //
    );

    // SMCKeyDataKeyInfo: dataSize(4) + dataType(4) + dataAttributes(1) + padding(3) = 12 bytes
    StructLayout SMC_KEY_DATA_KEY_INFO = structLayout(//
            JAVA_INT.withName("dataSize"), //
            JAVA_INT.withName("dataType"), //
            JAVA_BYTE.withName("dataAttributes"), //
            paddingLayout(3) //
    );
    PathElement SMC_DATA_SIZE = groupElement("dataSize");
    PathElement SMC_DATA_TYPE = groupElement("dataType");
    PathElement SMC_DATA_ATTRIBUTES = groupElement("dataAttributes");

    // SMCKeyData: key(4) + vers(6) + pad(2) + pLimitData(16) + keyInfo(12) + result(1) + status(1) + data8(1) +
    // pad(1) + data32(4) + bytes[32] = 80 bytes
    StructLayout SMC_KEY_DATA = structLayout(//
            JAVA_INT.withName("key"), //
            SMC_KEY_DATA_VERS.withName("vers"), //
            paddingLayout(2), //
            SMC_KEY_DATA_PLIMIT.withName("pLimitData"), //
            SMC_KEY_DATA_KEY_INFO.withName("keyInfo"), //
            JAVA_BYTE.withName("result"), //
            JAVA_BYTE.withName("status"), //
            JAVA_BYTE.withName("data8"), //
            paddingLayout(1), //
            JAVA_INT.withName("data32"), //
            sequenceLayout(32, JAVA_BYTE).withName("bytes") //
    );
    PathElement SMC_KEY = groupElement("key");
    PathElement SMC_KEY_INFO = groupElement("keyInfo");
    PathElement SMC_RESULT = groupElement("result");
    PathElement SMC_STATUS = groupElement("status");
    PathElement SMC_DATA8 = groupElement("data8");
    PathElement SMC_DATA32 = groupElement("data32");
    PathElement SMC_BYTES = groupElement("bytes");

    // SMCVal: key[5](5) + pad(3) + dataSize(4) + dataType[5](5) + pad(3) + bytes[32](32) = 52 bytes
    StructLayout SMC_VAL = structLayout(//
            sequenceLayout(5, JAVA_BYTE).withName("key"), //
            paddingLayout(3), //
            JAVA_INT.withName("dataSize"), //
            sequenceLayout(5, JAVA_BYTE).withName("dataType"), //
            paddingLayout(3), //
            sequenceLayout(32, JAVA_BYTE).withName("bytes") //
    );
    PathElement SMC_VAL_KEY = groupElement("key");
    PathElement SMC_VAL_DATA_SIZE = groupElement("dataSize");
    PathElement SMC_VAL_DATA_TYPE = groupElement("dataType");
    PathElement SMC_VAL_BYTES = groupElement("bytes");

}
