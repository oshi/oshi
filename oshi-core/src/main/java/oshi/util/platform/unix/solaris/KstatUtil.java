/*
 * Copyright 2016-2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.util.platform.unix.solaris;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.Structure;
import com.sun.jna.platform.unix.solaris.Kstat2;
import com.sun.jna.platform.unix.solaris.Kstat2.Kstat2Handle;
import com.sun.jna.platform.unix.solaris.Kstat2.Kstat2Map;
import com.sun.jna.platform.unix.solaris.Kstat2.Kstat2MatcherList;
import com.sun.jna.platform.unix.solaris.Kstat2StatusException;
import com.sun.jna.platform.unix.solaris.LibKstat;
import com.sun.jna.platform.unix.solaris.LibKstat.Kstat;
import com.sun.jna.platform.unix.solaris.LibKstat.KstatNamed;

import oshi.annotation.concurrent.GuardedBy;
import oshi.annotation.concurrent.ThreadSafe;
import oshi.jna.platform.unix.SolarisLibKstat;
import oshi.software.os.unix.solaris.SolarisOperatingSystemJNA;
import oshi.util.FormatUtil;
import oshi.util.Util;
import oshi.util.tuples.Pair;

/**
 * Provides access to kstat information on Solaris
 */
@ThreadSafe
public final class KstatUtil {

    private static final Logger LOG = LoggerFactory.getLogger(KstatUtil.class);

    private static final Lock CHAIN = new ReentrantLock();
    // Only one thread may access the chain at any time, so we wrap this object in
    // the KstatChain class locked until the lock is released on auto-close.
    // The kstat_ctl_t stays an opaque Pointer rather than JNA's KstatCtl structure; see SolarisLibKstat.
    @GuardedBy("CHAIN")
    private static @Nullable Pointer kstatCtl = null;

    private static final String US_ASCII = StandardCharsets.US_ASCII.name();

    // The instances queryKstat2List found for each pattern, with the kstat chain ID they were found under. Finding them
    // means probing for instances until 256 in a row are missing, each miss a thrown exception, and processor IDs need
    // not start at 0. While the chain ID is unchanged no kstat has come or gone, so later queries look up only these.
    private static final Map<String, Pair<Integer, int[]>> INSTANCES = new ConcurrentHashMap<>();

    private KstatUtil() {
    }

    /**
     * The offsets in {@code kstat_t} of the fields a chain walk compares, from JNA's own layout of the structure.
     */
    private static final class KstatFields extends Kstat {
        private static final KstatFields LAYOUT = new KstatFields();
        static final long NEXT = LAYOUT.fieldOffset("ks_next");
        static final long MODULE = LAYOUT.fieldOffset("ks_module");
        static final long INSTANCE = LAYOUT.fieldOffset("ks_instance");
        static final long NAME = LAYOUT.fieldOffset("ks_name");
    }

    /**
     * A copy of the Kstat chain, encapsulating a {@code kstat_ctl_t} object. Only one thread may actively use this
     * object at any time.
     * <p>
     * The chain is created once calling {@link SolarisLibKstat#kstat_open} and then this object is instantiated using
     * the {@link KstatUtil#openChain} method. Instantiating this object updates the chain using
     * {@link SolarisLibKstat#kstat_chain_update}. The control object should be closed with {@link #close}, which
     * releases the lock and allows another instance to be instantiated.
     */
    public static final class KstatChain implements AutoCloseable {

        private final Pointer localCtlRef;

        private KstatChain(Pointer ctl) {
            this.localCtlRef = ctl;
            update();
        }

        /**
         * Reads the chain ID, {@code kc_chain_id}, the first field of {@code kstat_ctl_t}. The kernel changes it
         * whenever a kstat is added or removed, and opening this object brought it up to date.
         *
         * @return the kstat chain ID
         */
        @GuardedBy("CHAIN")
        public int chainId() {
            return localCtlRef.getInt(0);
        }

        /**
         * Convenience method for {@link SolarisLibKstat#kstat_read} which gets data from the kernel for the kstat
         * pointed to by {@code ksp}. {@code ksp.ks_data} is automatically allocated (or reallocated) to be large enough
         * to hold all of the data. {@code ksp.ks_ndata} is set to the number of data fields, {@code ksp.ks_data_size}
         * is set to the total size of the data, and ksp.ks_snaptime is set to the high-resolution time at which the
         * data snapshot was taken.
         *
         * @param ksp The kstat from which to retrieve data
         * @return {@code true} if successful; {@code false} otherwise
         */
        @GuardedBy("CHAIN")
        public boolean read(Kstat ksp) {
            int retry = 0;
            while (0 > SolarisLibKstat.INSTANCE.kstat_read(localCtlRef, ksp, null)) {
                if (LibKstat.EAGAIN != Native.getLastError() || 5 <= ++retry) {
                    if (LOG.isDebugEnabled()) {
                        LOG.debug("Failed to read kstat {}:{}:{}",
                                Native.toString(ksp.ks_module, StandardCharsets.US_ASCII), ksp.ks_instance,
                                Native.toString(ksp.ks_name, StandardCharsets.US_ASCII));
                    }
                    return false;
                }
                Util.sleep(8 << retry);
            }
            return true;
        }

        /**
         * Convenience method for {@link SolarisLibKstat#kstat_lookup}. Traverses the kstat chain, searching for a kstat
         * with the same {@code module}, {@code instance}, and {@code name} fields; this triplet uniquely identifies a
         * kstat. If {@code module} is {@code null}, {@code instance} is -1, or {@code name} is {@code null}, then those
         * fields will be ignored in the search.
         *
         * @param module   The module, or null to ignore
         * @param instance The instance, or -1 to ignore
         * @param name     The name, or null to ignore
         * @return The first match of the requested Kstat structure if found, or {@code null}
         */
        @GuardedBy("CHAIN")
        public @Nullable Kstat lookup(@Nullable String module, int instance, @Nullable String name) {
            return SolarisLibKstat.INSTANCE.kstat_lookup(localCtlRef, module, instance, name);
        }

        /**
         * Convenience method for {@link SolarisLibKstat#kstat_lookup}. Traverses the kstat chain, searching for all
         * kstats with the same {@code module}, {@code instance}, and {@code name} fields; this triplet uniquely
         * identifies a kstat. If {@code module} is {@code null}, {@code instance} is -1, or {@code name} is
         * {@code null}, then those fields will be ignored in the search.
         *
         * @param module   The module, or null to ignore
         * @param instance The instance, or -1 to ignore
         * @param name     The name, or null to ignore
         * @return All matches of the requested Kstat structure if found, or an empty list otherwise
         */
        @GuardedBy("CHAIN")
        public List<Kstat> lookupAll(@Nullable String module, int instance, @Nullable String name) {
            List<Kstat> kstats = new ArrayList<>();
            Kstat first = SolarisLibKstat.INSTANCE.kstat_lookup(localCtlRef, module, instance, name);
            if (first == null) {
                return kstats;
            }
            kstats.add(first);
            // The chain runs on past the first match to its end, thousands of entries. Read only the fields compared,
            // and build a structure only for a match: Kstat.next() reads every field of every entry.
            for (Pointer p = first.ks_next; p != null; p = p.getPointer(KstatFields.NEXT)) {
                if ((module == null || module.equals(p.getString(KstatFields.MODULE, US_ASCII)))
                        && (instance < 0 || instance == p.getInt(KstatFields.INSTANCE))
                        && (name == null || name.equals(p.getString(KstatFields.NAME, US_ASCII)))) {
                    Kstat ksp = Structure.newInstance(Kstat.class, p);
                    ksp.read();
                    kstats.add(ksp);
                }
            }
            return kstats;
        }

        /**
         * Convenience method for {@link SolarisLibKstat#kstat_chain_update}. Brings this kstat header chain in sync
         * with that of the kernel.
         * <p>
         * This function compares the kernel's current kstat chain ID(KCID), which is incremented every time the kstat
         * chain changes, to this object's KCID.
         *
         * @return the new KCID if the kstat chain has changed, 0 if it hasn't, or -1 on failure.
         */
        @GuardedBy("CHAIN")
        public int update() {
            return SolarisLibKstat.INSTANCE.kstat_chain_update(localCtlRef);
        }

        /**
         * Release the lock on the chain.
         */
        @Override
        public void close() {
            CHAIN.unlock();
        }
    }

    /**
     * Lock the Kstat chain for use by this object until it's closed.
     *
     * @return A locked copy of the chain. It should be unlocked/released when you are done with it with
     *         {@link KstatChain#close()}.
     * @throws IllegalStateException if {@link SolarisLibKstat#kstat_open} fails, in which case the lock is released
     *                               first
     */
    public static synchronized KstatChain openChain() {
        CHAIN.lock();
        if (kstatCtl == null) {
            Pointer ctl = SolarisLibKstat.INSTANCE.kstat_open();
            if (ctl == null) {
                // Releasing the lock here is what keeps a failed open from wedging every later query: the chain is a
                // static ReentrantLock, so an exception thrown while holding it would block all other threads forever.
                CHAIN.unlock();
                throw new IllegalStateException("kstat_open returned NULL");
            }
            kstatCtl = ctl;
        }
        return new KstatChain(kstatCtl);
    }

    /**
     * Convenience method for {@link SolarisLibKstat#kstat_data_lookup} with String return values. Searches the kstat's
     * data section for the record with the specified name. This operation is valid only for kstat types which have
     * named data records. Currently, only the KSTAT_TYPE_NAMED and KSTAT_TYPE_TIMER kstats have named data records.
     *
     * @param ksp  The kstat to search
     * @param name The key for the name-value pair, or name of the timer as applicable
     * @return The value as a String.
     */
    public static String dataLookupString(Kstat ksp, String name) {
        if (ksp.ks_type != LibKstat.KSTAT_TYPE_NAMED && ksp.ks_type != LibKstat.KSTAT_TYPE_TIMER) {
            throw new IllegalArgumentException("Not a kstat_named or kstat_timer kstat.");
        }
        Pointer p = SolarisLibKstat.INSTANCE.kstat_data_lookup(ksp, name);
        if (p == null) {
            LOG.debug("Failed to lookup kstat value for key {}", name);
            return "";
        }
        KstatNamed data = new KstatNamed(p);
        switch (data.data_type) {
            case LibKstat.KSTAT_DATA_CHAR:
                return Native.toString(data.value.charc, StandardCharsets.UTF_8);
            case LibKstat.KSTAT_DATA_INT32:
                return Integer.toString(data.value.i32);
            case LibKstat.KSTAT_DATA_UINT32:
                return FormatUtil.toUnsignedString(data.value.ui32);
            case LibKstat.KSTAT_DATA_INT64:
                return Long.toString(data.value.i64);
            case LibKstat.KSTAT_DATA_UINT64:
                return FormatUtil.toUnsignedString(data.value.ui64);
            case LibKstat.KSTAT_DATA_STRING:
                return data.value.str.addr.getString(0);
            default:
                LOG.error("Unimplemented kstat data type {}", data.data_type);
                return "";
        }
    }

    /**
     * Convenience method for {@link SolarisLibKstat#kstat_data_lookup} with numeric return values. Searches the kstat's
     * data section for the record with the specified name. This operation is valid only for kstat types which have
     * named data records. Currently, only the KSTAT_TYPE_NAMED and KSTAT_TYPE_TIMER kstats have named data records.
     *
     * @param ksp  The kstat to search
     * @param name The key for the name-value pair, or name of the timer as applicable
     * @return The value as a long. If the data type is a character or string type, returns 0 and logs an error.
     */
    public static long dataLookupLong(Kstat ksp, String name) {
        if (ksp.ks_type != LibKstat.KSTAT_TYPE_NAMED && ksp.ks_type != LibKstat.KSTAT_TYPE_TIMER) {
            throw new IllegalArgumentException("Not a kstat_named or kstat_timer kstat.");
        }
        Pointer p = SolarisLibKstat.INSTANCE.kstat_data_lookup(ksp, name);
        if (p == null) {
            if (LOG.isDebugEnabled()) {
                LOG.debug("Failed lo lookup kstat value on {}:{}:{} for key {}",
                        Native.toString(ksp.ks_module, StandardCharsets.US_ASCII), ksp.ks_instance,
                        Native.toString(ksp.ks_name, StandardCharsets.US_ASCII), name);
            }
            return 0L;
        }
        KstatNamed data = new KstatNamed(p);
        switch (data.data_type) {
            case LibKstat.KSTAT_DATA_INT32:
                return data.value.i32;
            case LibKstat.KSTAT_DATA_UINT32:
                return FormatUtil.getUnsignedInt(data.value.ui32);
            case LibKstat.KSTAT_DATA_INT64:
                return data.value.i64;
            case LibKstat.KSTAT_DATA_UINT64:
                return data.value.ui64;
            default:
                LOG.error("Unimplemented or non-numeric kstat data type {}", data.data_type);
                return 0L;
        }
    }

    /**
     * Query Kstat2 with a single map
     *
     * @param mapStr The map to query
     * @param names  Names of data to query
     * @return An object array with the data corresponding to the names
     */
    public static Object[] queryKstat2(String mapStr, String... names) {
        if (!SolarisOperatingSystemJNA.HAS_KSTAT2) {
            throw new UnsupportedOperationException(
                    "Kstat2 requires Solaris 11.4+. Use SolarisOperatingSystemJNA#HAS_KSTAT2 to test this.");
        }
        Object[] result = new Object[names.length];
        Kstat2MatcherList matchers = new Kstat2MatcherList();
        KstatUtil.CHAIN.lock();
        try {
            matchers.addMatcher(Kstat2.KSTAT2_M_STRING, mapStr);
            // The matcher limits the handle's snapshot to this map, which is most of the cost of opening one
            Kstat2Handle handle = new Kstat2Handle(matchers);
            try {
                Kstat2Map map = handle.lookupMap(mapStr);
                for (int i = 0; i < names.length; i++) {
                    result[i] = map.getValue(names[i]);
                }
            } finally {
                handle.close();
            }
        } catch (Kstat2StatusException e) {
            LOG.debug("Failed to get stats on {} for names {}", mapStr, Arrays.toString(names), e);
        } finally {
            KstatUtil.CHAIN.unlock();
            matchers.free();
        }
        return result;
    }

    /**
     * Query Kstat2 iterating over maps using a wildcard for a numbered instance, such as a cpu. The first query of a
     * pattern probes for its instances; later queries of the pattern look up only the instances that one found, until
     * the kstat chain changes.
     *
     * @param beforeStr The part of the string before the wildcard
     * @param afterStr  The part of the string after the wildcard
     * @param names     Names of data to query
     * @return A list of object arrays with the data corresponding to the names
     */
    public static List<Object[]> queryKstat2List(String beforeStr, String afterStr, String... names) {
        if (!SolarisOperatingSystemJNA.HAS_KSTAT2) {
            throw new UnsupportedOperationException(
                    "Kstat2 requires Solaris 11.4+. Use SolarisOperatingSystemJNA#HAS_KSTAT2 to test this.");
        }
        List<Object[]> results = new ArrayList<>();
        String glob = beforeStr + "*" + afterStr;
        // Before taking the lock: openChain synchronizes on this class and then locks the chain, so calling it with the
        // chain already locked could deadlock against a thread waiting inside it
        int chainId = currentChainId();
        Kstat2MatcherList matchers = new Kstat2MatcherList();
        KstatUtil.CHAIN.lock();
        try {
            matchers.addMatcher(Kstat2.KSTAT2_M_GLOB, glob);
            Kstat2Handle handle = new Kstat2Handle(matchers);
            try {
                Pair<Integer, int[]> cached = INSTANCES.get(glob);
                if (cached == null || chainId < 0 || cached.getA() != chainId) {
                    List<Integer> found = new ArrayList<>();
                    int consecutiveMisses = 0;
                    for (int s = 0; consecutiveMisses < 256; s++) {
                        Object @Nullable [] result = lookupKstat2(handle, beforeStr + s + afterStr, names);
                        if (result == null) {
                            consecutiveMisses++;
                        } else {
                            results.add(result);
                            found.add(s);
                            consecutiveMisses = 0;
                        }
                    }
                    if (!found.isEmpty() && chainId >= 0) {
                        INSTANCES.put(glob, new Pair<>(chainId, found.stream().mapToInt(Integer::intValue).toArray()));
                    }
                } else {
                    for (int s : cached.getB()) {
                        Object @Nullable [] result = lookupKstat2(handle, beforeStr + s + afterStr, names);
                        if (result != null) {
                            results.add(result);
                        }
                    }
                }
            } finally {
                handle.close();
            }
        } catch (Kstat2StatusException e) {
            LOG.debug("Failed to initialize kstat2 handle for {}", glob, e);
        } finally {
            KstatUtil.CHAIN.unlock();
            matchers.free();
        }
        return results;
    }

    private static int currentChainId() {
        try (KstatChain kc = openChain()) {
            return kc.chainId();
        } catch (IllegalStateException e) {
            LOG.debug("Failed to open the kstat chain", e);
            return -1;
        }
    }

    private static Object @Nullable [] lookupKstat2(Kstat2Handle handle, String mapStr, String... names) {
        try {
            Kstat2Map map = handle.lookupMap(mapStr);
            Object[] result = new Object[names.length];
            for (int i = 0; i < names.length; i++) {
                result[i] = map.getValue(names[i]);
            }
            return result;
        } catch (Kstat2StatusException e) {
            // This instance is not present
            return null;
        }
    }
}
