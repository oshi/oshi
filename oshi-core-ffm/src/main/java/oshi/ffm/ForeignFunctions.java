/*
 * Copyright 2025-2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.ffm;

import static java.lang.foreign.ValueLayout.JAVA_BYTE;

import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemoryLayout;
import java.lang.foreign.MemoryLayout.PathElement;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.StructLayout;
import java.lang.foreign.SymbolLookup;
import java.lang.foreign.ValueLayout;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.VarHandle;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;

import oshi.util.ExceptionUtil;
import oshi.util.LogLevel;
import oshi.util.NativeLibraryUtil;

/**
 * Base class providing utility methods for working with the Java Foreign Function and Memory (FFM) API.
 * <p>
 * Subclasses use these helpers to load native libraries and frameworks, create downcall handles, and read data from
 * native memory segments.
 */
public abstract class ForeignFunctions {

    /**
     * Represents an operation that uses a confined {@link Arena} and returns an object.
     *
     * @param <T> the return type
     */
    @FunctionalInterface
    public interface ArenaCallable<T extends @Nullable Object> {
        /**
         * Executes this operation with the provided arena.
         *
         * @param arena the confined arena scoped to this operation
         * @return the operation result
         * @throws Throwable if the operation fails
         */
        T call(Arena arena) throws Throwable;
    }

    /**
     * Represents an operation that uses a confined {@link Arena} and returns an {@code int}.
     */
    @FunctionalInterface
    public interface ArenaIntCallable {
        /**
         * Executes this operation with the provided arena.
         *
         * @param arena the confined arena scoped to this operation
         * @return the operation result
         * @throws Throwable if the operation fails
         */
        int call(Arena arena) throws Throwable;
    }

    /**
     * Represents an operation that uses a confined {@link Arena} and returns a {@code long}.
     */
    @FunctionalInterface
    public interface ArenaLongCallable {
        /**
         * Executes this operation with the provided arena.
         *
         * @param arena the confined arena scoped to this operation
         * @return the operation result
         * @throws Throwable if the operation fails
         */
        long call(Arena arena) throws Throwable;
    }

    /**
     * Represents an operation that uses a confined {@link Arena} and returns a {@code double}.
     */
    @FunctionalInterface
    public interface ArenaDoubleCallable {
        /**
         * Executes this operation with the provided arena.
         *
         * @param arena the confined arena scoped to this operation
         * @return the operation result
         * @throws Throwable if the operation fails
         */
        double call(Arena arena) throws Throwable;
    }

    /**
     * Represents an operation that uses a confined {@link Arena} and returns a {@code boolean}.
     */
    @FunctionalInterface
    public interface ArenaBooleanCallable {
        /**
         * Executes this operation with the provided arena.
         *
         * @param arena the confined arena scoped to this operation
         * @return the operation result
         * @throws Throwable if the operation fails
         */
        boolean call(Arena arena) throws Throwable;
    }

    /** The native linker for the current platform. */
    protected static final Linker LINKER = Linker.nativeLinker();

    /** A shared auto arena used for library symbol lookups. */
    protected static final Arena LIBRARY_ARENA = Arena.ofAuto();

    /** Symbol lookup for libraries already loaded into the current process. */
    protected static final SymbolLookup SYMBOL_LOOKUP = SymbolLookup.loaderLookup();

    /** The size in bytes of the C {@code long} type on this platform. */
    public static final long NATIVE_LONG_SIZE = canonicalSize("long");

    /** The size in bytes of the C {@code size_t} type on this platform. */
    public static final long NATIVE_SIZE_T_SIZE = canonicalSize("size_t");

    /**
     * Looks up the byte size of a C type in the linker's canonical layouts.
     *
     * @param cType the C type name
     * @return the type's size in bytes
     * @throws IllegalStateException if this linker defines no canonical layout for the type, which would mean the
     *                               platform is one the FFM implementation cannot describe
     */
    private static long canonicalSize(String cType) {
        MemoryLayout layout = LINKER.canonicalLayouts().get(cType);
        if (layout == null) {
            throw new IllegalStateException("Linker defines no canonical layout for C type " + cType);
        }
        return layout.byteSize();
    }

    /** The size in bytes of a native pointer on this platform. */
    public static final long NATIVE_POINTER_SIZE = ValueLayout.ADDRESS.byteSize();

    /** Not intended for instantiation. */
    protected ForeignFunctions() {
    }

    /**
     * Executes an operation in a confined arena, returning a default value if the operation throws.
     * <p>
     * This helper centralizes the common FFM call pattern where temporary native memory is scoped to a confined arena
     * and failures from method-handle invocation or native binding are logged at the caller's chosen level. The
     * provided arena is closed before this method returns, so returned objects must not depend on memory allocated from
     * it.
     *
     * @param <T>          the return type
     * @param callable     the operation to execute
     * @param logger       the logger for the calling class
     * @param level        the level at which to log thrown failures
     * @param message      the message to log if the operation throws
     * @param defaultValue the value to return if the operation throws
     * @return the operation result, or {@code defaultValue} if the operation throws
     */
    public static <T extends @Nullable Object> T callInArenaOrDefault(ArenaCallable<T> callable, Logger logger,
            LogLevel level, String message, T defaultValue) {
        Objects.requireNonNull(callable, "callable");
        try (Arena arena = Arena.ofConfined()) {
            return callable.call(arena);
        } catch (Throwable t) {
            logThrowable(logger, level, message, t);
            return defaultValue;
        }
    }

    // ---- parameterized-message variants ----
    // The overloads above take the default value last, which leaves no room for a trailing varargs. These take it
    // second instead, matching ExceptionUtil's (operation, defaultValue, log, level, msg, args...) order so both
    // utilities read the same way. Second rather than merely swapped with the message on purpose: with the default
    // fourth, a no-argument call whose T is String would match both overloads, and Java's fixed-arity-first
    // resolution would silently pick the older one with message and default transposed.

    /**
     * Executes an operation in a confined arena, returning a default value if the operation throws, and logging a
     * message whose {@code {}} placeholders are filled by {@code args}.
     *
     * @param <T>          the return type
     * @param callable     the operation to execute
     * @param defaultValue the value to return if the operation throws
     * @param logger       the logger for the calling class
     * @param level        the level at which to log thrown failures
     * @param message      the message to log, with one {} per argument and none for the exception
     * @param args         the arguments filling the message placeholders
     * @return the operation result, or {@code defaultValue} if the operation throws
     */
    public static <T extends @Nullable Object> T callInArenaOrDefault(ArenaCallable<T> callable, T defaultValue,
            Logger logger, LogLevel level, String message, @Nullable Object... args) {
        Objects.requireNonNull(callable, "callable");
        try (Arena arena = Arena.ofConfined()) {
            return callable.call(arena);
        } catch (Throwable t) {
            logThrowable(logger, level, message, t, args);
            return defaultValue;
        }
    }

    /**
     * Executes an {@code int}-returning operation in a confined arena, returning a default value if the operation
     * throws.
     * <p>
     * Use this primitive-specialized variant to avoid boxing when wrapping FFM calls whose result is an {@code int}.
     * The provided arena is closed before this method returns.
     *
     * @param callable     the operation to execute
     * @param logger       the logger for the calling class
     * @param level        the level at which to log thrown failures
     * @param message      the message to log if the operation throws
     * @param defaultValue the value to return if the operation throws
     * @return the operation result, or {@code defaultValue} if the operation throws
     */
    public static int callInArenaIntOrDefault(ArenaIntCallable callable, Logger logger, LogLevel level, String message,
            int defaultValue) {
        Objects.requireNonNull(callable, "callable");
        try (Arena arena = Arena.ofConfined()) {
            return callable.call(arena);
        } catch (Throwable t) {
            logThrowable(logger, level, message, t);
            return defaultValue;
        }
    }

    /**
     * Executes an {@code int}-returning operation in a confined arena, returning a default value if the operation
     * throws, and logging a message whose {@code {}} placeholders are filled by {@code args}.
     *
     * @param callable     the operation to execute
     * @param defaultValue the value to return if the operation throws
     * @param logger       the logger for the calling class
     * @param level        the level at which to log thrown failures
     * @param message      the message to log, with one {} per argument and none for the exception
     * @param args         the arguments filling the message placeholders
     * @return the operation result, or {@code defaultValue} if the operation throws
     */
    public static int callInArenaIntOrDefault(ArenaIntCallable callable, int defaultValue, Logger logger,
            LogLevel level, String message, @Nullable Object... args) {
        Objects.requireNonNull(callable, "callable");
        try (Arena arena = Arena.ofConfined()) {
            return callable.call(arena);
        } catch (Throwable t) {
            logThrowable(logger, level, message, t, args);
            return defaultValue;
        }
    }

    /**
     * Executes a {@code long}-returning operation in a confined arena, returning a default value if the operation
     * throws.
     * <p>
     * Use this primitive-specialized variant to avoid boxing when wrapping FFM calls whose result is a {@code long}.
     * The provided arena is closed before this method returns.
     *
     * @param callable     the operation to execute
     * @param logger       the logger for the calling class
     * @param level        the level at which to log thrown failures
     * @param message      the message to log if the operation throws
     * @param defaultValue the value to return if the operation throws
     * @return the operation result, or {@code defaultValue} if the operation throws
     */
    public static long callInArenaLongOrDefault(ArenaLongCallable callable, Logger logger, LogLevel level,
            String message, long defaultValue) {
        Objects.requireNonNull(callable, "callable");
        try (Arena arena = Arena.ofConfined()) {
            return callable.call(arena);
        } catch (Throwable t) {
            logThrowable(logger, level, message, t);
            return defaultValue;
        }
    }

    /**
     * Executes a {@code long}-returning operation in a confined arena, returning a default value if the operation
     * throws, and logging a message whose {@code {}} placeholders are filled by {@code args}.
     *
     * @param callable     the operation to execute
     * @param defaultValue the value to return if the operation throws
     * @param logger       the logger for the calling class
     * @param level        the level at which to log thrown failures
     * @param message      the message to log, with one {} per argument and none for the exception
     * @param args         the arguments filling the message placeholders
     * @return the operation result, or {@code defaultValue} if the operation throws
     */
    public static long callInArenaLongOrDefault(ArenaLongCallable callable, long defaultValue, Logger logger,
            LogLevel level, String message, @Nullable Object... args) {
        Objects.requireNonNull(callable, "callable");
        try (Arena arena = Arena.ofConfined()) {
            return callable.call(arena);
        } catch (Throwable t) {
            logThrowable(logger, level, message, t, args);
            return defaultValue;
        }
    }

    /**
     * Executes a {@code double}-returning operation in a confined arena, returning a default value if the operation
     * throws.
     * <p>
     * Use this primitive-specialized variant to avoid boxing when wrapping FFM calls whose result is a {@code double}.
     * The provided arena is closed before this method returns.
     *
     * @param callable     the operation to execute
     * @param logger       the logger for the calling class
     * @param level        the level at which to log thrown failures
     * @param message      the message to log if the operation throws
     * @param defaultValue the value to return if the operation throws
     * @return the operation result, or {@code defaultValue} if the operation throws
     */
    public static double callInArenaDoubleOrDefault(ArenaDoubleCallable callable, Logger logger, LogLevel level,
            String message, double defaultValue) {
        Objects.requireNonNull(callable, "callable");
        try (Arena arena = Arena.ofConfined()) {
            return callable.call(arena);
        } catch (Throwable t) {
            logThrowable(logger, level, message, t);
            return defaultValue;
        }
    }

    /**
     * Executes a {@code double}-returning operation in a confined arena, returning a default value if the operation
     * throws, and logging a message whose {@code {}} placeholders are filled by {@code args}.
     *
     * @param callable     the operation to execute
     * @param defaultValue the value to return if the operation throws
     * @param logger       the logger for the calling class
     * @param level        the level at which to log thrown failures
     * @param message      the message to log, with one {} per argument and none for the exception
     * @param args         the arguments filling the message placeholders
     * @return the operation result, or {@code defaultValue} if the operation throws
     */
    public static double callInArenaDoubleOrDefault(ArenaDoubleCallable callable, double defaultValue, Logger logger,
            LogLevel level, String message, @Nullable Object... args) {
        Objects.requireNonNull(callable, "callable");
        try (Arena arena = Arena.ofConfined()) {
            return callable.call(arena);
        } catch (Throwable t) {
            logThrowable(logger, level, message, t, args);
            return defaultValue;
        }
    }

    /**
     * Executes a {@code boolean}-returning operation in a confined arena, returning a default value if the operation
     * throws.
     * <p>
     * Use this primitive-specialized variant to avoid boxing when wrapping FFM calls whose result is a {@code boolean}.
     * The provided arena is closed before this method returns.
     *
     * @param callable     the operation to execute
     * @param logger       the logger for the calling class
     * @param level        the level at which to log thrown failures
     * @param message      the message to log if the operation throws
     * @param defaultValue the value to return if the operation throws
     * @return the operation result, or {@code defaultValue} if the operation throws
     */
    public static boolean callInArenaBooleanOrDefault(ArenaBooleanCallable callable, Logger logger, LogLevel level,
            String message, boolean defaultValue) {
        Objects.requireNonNull(callable, "callable");
        try (Arena arena = Arena.ofConfined()) {
            return callable.call(arena);
        } catch (Throwable t) {
            logThrowable(logger, level, message, t);
            return defaultValue;
        }
    }

    /**
     * Executes a {@code boolean}-returning operation in a confined arena, returning a default value if the operation
     * throws, and logging a message whose {@code {}} placeholders are filled by {@code args}.
     *
     * @param callable     the operation to execute
     * @param defaultValue the value to return if the operation throws
     * @param logger       the logger for the calling class
     * @param level        the level at which to log thrown failures
     * @param message      the message to log, with one {} per argument and none for the exception
     * @param args         the arguments filling the message placeholders
     * @return the operation result, or {@code defaultValue} if the operation throws
     */
    public static boolean callInArenaBooleanOrDefault(ArenaBooleanCallable callable, boolean defaultValue,
            Logger logger, LogLevel level, String message, @Nullable Object... args) {
        Objects.requireNonNull(callable, "callable");
        try (Arena arena = Arena.ofConfined()) {
            return callable.call(arena);
        } catch (Throwable t) {
            logThrowable(logger, level, message, t, args);
            return defaultValue;
        }
    }

    /**
     * Lookup a native library by simple name, mapping it to the platform-specific filename (e.g. {@code "c"} →
     * {@code "libc.so"} on Linux).
     *
     * @param libraryName the platform-independent library name
     * @return the symbol lookup for the library
     */
    public static SymbolLookup libraryLookup(String libraryName) {
        return SymbolLookup.libraryLookup(System.mapLibraryName(libraryName), LIBRARY_ARENA);
    }

    /**
     * Lookup an optional native library by simple name, falling back to versioned file names. The unversioned
     * {@code lib<name>.so} is usually installed only with a library's development package, while its versioned soname
     * is present wherever the library is, so a lookup by the unversioned name alone fails on many systems where JNA,
     * which also tries versioned names, succeeds.
     * <p>
     * Each name is tried only if {@link NativeLibraryUtil#isSafeToLoad(String)} allows it, so a missing file is skipped
     * rather than attempted on platforms where a failed load is unsafe.
     *
     * @param libraryName   the platform-independent library name, tried first
     * @param versionedName the file names to try next, in order, such as {@code libsystemd.so.0}
     * @return the symbol lookup for the first name that loads
     * @throws IllegalArgumentException if none of the names can be loaded
     */
    public static SymbolLookup libraryLookup(String libraryName, String... versionedName) {
        List<String> names = new ArrayList<>();
        names.add(System.mapLibraryName(libraryName));
        names.addAll(Arrays.asList(versionedName));
        for (String name : names) {
            if (NativeLibraryUtil.isSafeToLoad(name)) {
                try {
                    return SymbolLookup.libraryLookup(name, LIBRARY_ARENA);
                } catch (IllegalArgumentException _) {
                    // try the next name
                }
            }
        }
        throw new IllegalArgumentException("Cannot open library " + libraryName + "; tried " + names);
    }

    // ---- dlopen/dlsym escape hatch ----
    // SymbolLookup.libraryLookup() can't pass custom flags; some platforms need them (notably AIX
    // archive-member loading via RTLD_MEMBER). We bind dlopen/dlsym from libc directly so callers
    // can dlopen with whatever flags they need and wrap the handle into a SymbolLookup.
    //
    // Bill Pugh holder pattern: these symbols are POSIX-only (Windows has LoadLibrary +
    // GetProcAddress instead), so binding them eagerly in <clinit> on ForeignFunctions would break
    // every Windows FFM class that extends this one. The holder class is only loaded on first
    // access — i.e., on the first call to dlopenWithFlags — which Windows code paths never make.

    private static final class DlSyms {
        static final MethodHandle DLOPEN = LINKER.downcallHandle(LINKER.defaultLookup().findOrThrow("dlopen"),
                FunctionDescriptor.of(java.lang.foreign.ValueLayout.ADDRESS, java.lang.foreign.ValueLayout.ADDRESS,
                        java.lang.foreign.ValueLayout.JAVA_INT));

        static final MethodHandle DLSYM = LINKER.downcallHandle(LINKER.defaultLookup().findOrThrow("dlsym"),
                FunctionDescriptor.of(java.lang.foreign.ValueLayout.ADDRESS, java.lang.foreign.ValueLayout.ADDRESS,
                        java.lang.foreign.ValueLayout.ADDRESS));
    }

    /**
     * Calls {@code dlopen(path, flags)} directly through the C runtime, returning a {@link SymbolLookup} over the
     * loaded library. Use this when {@link SymbolLookup#libraryLookup(java.nio.file.Path, Arena)} can't pass the flag
     * set the platform requires — most notably AIX's {@code RTLD_MEMBER} for archive-member loading.
     * <p>
     * The library is loaded into {@link Arena#global()} so the lookup persists for the JVM lifetime, mirroring how
     * statically-bound system libraries are loaded.
     *
     * @param path  absolute path passed verbatim to {@code dlopen} (must include any platform-specific syntax, e.g.
     *              {@code "/usr/lib/libperfstat.a(shr_64.o)"} on AIX)
     * @param flags bitwise-OR of the {@code RTLD_*} flags from the platform's {@code <dlfcn.h>}
     * @return a {@link SymbolLookup} backed by {@code dlsym} on the loaded library
     * @throws UnsatisfiedLinkError if {@code dlopen} returns {@code NULL}
     */
    public static SymbolLookup dlopenWithFlags(String path, int flags) {
        try {
            Arena global = Arena.global();
            MemorySegment pathSeg = global.allocateFrom(path);
            MemorySegment handle = (MemorySegment) DlSyms.DLOPEN.invokeExact(pathSeg, flags);
            if (handle.address() == 0L) {
                throw new UnsatisfiedLinkError("dlopen returned NULL for " + path);
            }
            return dlsymLookup(handle);
        } catch (UnsatisfiedLinkError e) {
            throw e;
        } catch (Throwable t) {
            // UnsatisfiedLinkError has no (String, Throwable) constructor, so attach the cause separately;
            // without it the stack trace stops here and loses what dlopen actually threw.
            UnsatisfiedLinkError e = new UnsatisfiedLinkError("dlopen failed for " + path);
            e.initCause(t);
            throw e;
        }
    }

    /**
     * Calls {@link #dlopenWithFlags(String, int)} on each path in turn, returning the first lookup that succeeds.
     * Useful for libraries that may live under multiple names — e.g. AIX's 64-bit/32-bit shared-object members of
     * {@code libperfstat.a}.
     *
     * @param paths candidate absolute paths to try, in order
     * @param flags bitwise-OR of {@code RTLD_*} flags
     * @return the first successful {@link SymbolLookup}
     * @throws UnsatisfiedLinkError if every path's {@code dlopen} returns {@code NULL}
     */
    public static SymbolLookup dlopenFirstAvailable(java.util.List<String> paths, int flags) {
        UnsatisfiedLinkError last = null;
        for (String path : paths) {
            try {
                return dlopenWithFlags(path, flags);
            } catch (UnsatisfiedLinkError e) {
                last = e;
            }
        }
        throw new UnsatisfiedLinkError(
                "dlopen returned NULL for every candidate: " + paths + (last == null ? "" : " (" + last + ")"));
    }

    private static SymbolLookup dlsymLookup(MemorySegment libHandle) {
        return name -> {
            try (Arena local = Arena.ofConfined()) {
                MemorySegment nameSeg = local.allocateFrom(name);
                MemorySegment sym = (MemorySegment) DlSyms.DLSYM.invokeExact(libHandle, nameSeg);
                return sym.address() == 0L ? java.util.Optional.empty()
                        : java.util.Optional.of(MemorySegment.ofAddress(sym.address()));
            } catch (Throwable _) {
                return java.util.Optional.empty();
            }
        };
    }

    /**
     * Reinterpret a raw native pointer as a struct of the given layout, scoped to the provided arena.
     *
     * @param pointer the native pointer, which may be {@code null}
     * @param layout  the struct layout
     * @param arena   the arena to scope the resulting segment to
     * @return a memory segment over the struct, or {@code null} if the pointer is null or {@link MemorySegment#NULL}
     */
    public static @Nullable MemorySegment getStructFromNativePointer(@Nullable MemorySegment pointer,
            StructLayout layout, Arena arena) {
        if (pointer == null || pointer.equals(MemorySegment.NULL)) {
            return null;
        }
        return MemorySegment.ofAddress(pointer.address()).reinterpret(layout.byteSize(), arena, null);
    }

    /**
     * Read a null-terminated UTF-8 string from a raw native pointer.
     *
     * @param pointer the native pointer, which may be {@code null}
     * @param arena   the arena to scope the reinterpreted segment to
     * @return the Java string, or {@code null} if the pointer is null or {@link MemorySegment#NULL}
     */
    public static @Nullable String getStringFromNativePointer(@Nullable MemorySegment pointer, Arena arena) {
        if (pointer == null || pointer.equals(MemorySegment.NULL)) {
            return null;
        }
        // More than enough space for 255 UTF characters
        return MemorySegment.ofAddress(pointer.address()).reinterpret(1024, arena, null).getString(0);
    }

    /**
     * Copy {@code length} bytes from a raw native pointer into a Java byte array.
     *
     * @param pointer the native pointer, which may be {@code null}
     * @param length  the number of bytes to copy
     * @param arena   the arena to scope the reinterpreted segment to
     * @return the byte array, or {@code null} if the pointer is null or {@link MemorySegment#NULL}
     */
    public static byte @Nullable [] getByteArrayFromNativePointer(@Nullable MemorySegment pointer, long length,
            Arena arena) {
        if (pointer == null || pointer.equals(MemorySegment.NULL)) {
            return null;
        }
        MemorySegment bytesSegment = MemorySegment.ofAddress(pointer.address()).reinterpret(length, arena, null);
        byte[] result = new byte[(int) length];
        MemorySegment.copy(bytesSegment, JAVA_BYTE, 0, result, 0, (int) length);
        return result;
    }

    /**
     * Decodes a fixed-width native {@code char} field as UTF-8, stopping at the first NUL or the field boundary. A
     * field that exactly fills its width carries no NUL terminator, so an unbounded {@code getString} would scan past
     * it.
     *
     * @param segment the segment containing the field
     * @param offset  the field offset within the segment
     * @param size    the field width in bytes
     * @return the decoded string
     */
    public static String readFixedWidthString(MemorySegment segment, long offset, int size) {
        byte[] bytes = segment.asSlice(offset, size).toArray(JAVA_BYTE);
        int len = 0;
        while (len < size && bytes[len] != 0) {
            len++;
        }
        return new String(bytes, 0, len, StandardCharsets.UTF_8);
    }

    /**
     * Lookup a library by name in the global arena.
     *
     * @param name the library name
     * @return the symbol lookup for the library
     */
    public static SymbolLookup lib(String name) {
        return SymbolLookup.libraryLookup(name, Arena.global());
    }

    /**
     * Create a downcall handle for a symbol in a library.
     *
     * @param lib        the symbol lookup
     * @param symbol     the symbol name
     * @param resLayout  the return layout, or {@code null} for a void function
     * @param argLayouts the argument layouts
     * @return the method handle
     */
    public static MethodHandle downcall(SymbolLookup lib, String symbol, @Nullable MemoryLayout resLayout,
            MemoryLayout... argLayouts) {
        MemorySegment sym = lib.findOrThrow(symbol);
        FunctionDescriptor fd = (resLayout == null) ? FunctionDescriptor.ofVoid(argLayouts)
                : FunctionDescriptor.of(resLayout, argLayouts);
        return LINKER.downcallHandle(sym, fd);
    }

    /** Linker option to capture {@code errno} after a native call. */
    protected static final Linker.Option CAPTURE_CALL_STATE = Linker.Option.captureCallState("errno");

    /** Layout of the captured call state segment, containing {@code errno}. */
    public static final StructLayout CAPTURED_STATE_LAYOUT = Linker.Option.captureStateLayout();

    /** Handle to read the {@code errno} field from a captured call state segment. */
    protected static final VarHandle ERRNO_HANDLE = CAPTURED_STATE_LAYOUT.varHandle(PathElement.groupElement("errno"));

    /**
     * Read the {@code errno} value from a captured call state segment.
     *
     * @param callState the memory segment returned by a call made with {@link #CAPTURE_CALL_STATE}
     * @return the {@code errno} value
     */
    public static int getErrno(MemorySegment callState) {
        return (int) ERRNO_HANDLE.get(callState, 0);
    }

    // logCaught rather than logAtLevel: every caller of this is a catch block around a native call, so a
    // WrongMethodTypeException here is a binding defect. It is logged at ERROR and rethrown instead of becoming the
    // wrapper's default value -- see ExceptionUtil.logCaught.
    private static void logThrowable(Logger logger, LogLevel level, String message, Throwable t,
            @Nullable Object... args) {
        Objects.requireNonNull(logger, "logger");
        Objects.requireNonNull(level, "level");
        ExceptionUtil.logCaught(logger, level, message, t, args);
    }
}
