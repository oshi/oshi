/*
 * Copyright 2020-2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.software.common;

import static oshi.util.Memoizer.defaultExpiration;
import static oshi.util.Memoizer.memoize;

import java.io.File;
import java.util.function.Supplier;

import org.jspecify.annotations.Nullable;

import oshi.annotation.concurrent.ThreadSafe;
import oshi.software.os.OSProcess;
import oshi.util.FileUtil;

/**
 * A process is an instance of a computer program that is being executed. It contains the program code and its current
 * activity. Depending on the operating system (OS), a process may be made up of multiple threads of execution that
 * execute instructions concurrently.
 */
@ThreadSafe
public abstract class AbstractOSProcess implements OSProcess {

    private final Supplier<Double> cumulativeCpuLoad = memoize(this::queryCumulativeCpuLoad, defaultExpiration());

    private final int processID;

    // Common attributes populated by each platform's updateAttributes(). Declared protected (rather than private with
    // setters) so the platform subclasses can assign them directly in their native refresh methods; see the
    // VisibilityModifier suppression for this file.
    protected volatile String name = "";
    protected volatile String path = "";
    protected volatile State state = State.INVALID;
    protected volatile int parentProcessID;
    protected volatile int threadCount;
    protected volatile int priority;
    protected volatile long virtualSize;
    protected volatile long kernelTime;
    protected volatile long userTime;
    protected volatile long startTime;
    protected volatile long upTime;
    protected volatile long bytesRead;
    protected volatile long bytesWritten;

    /**
     * Creates an AbstractOSProcess for the given process ID.
     *
     * @param pid the process ID
     */
    protected AbstractOSProcess(int pid) {
        this.processID = pid;
    }

    @Override
    public int getProcessID() {
        return this.processID;
    }

    @Override
    public String getName() {
        return this.name;
    }

    @Override
    public String getPath() {
        return this.path;
    }

    @Override
    public State getState() {
        return this.state;
    }

    @Override
    public int getParentProcessID() {
        return this.parentProcessID;
    }

    @Override
    public int getThreadCount() {
        return this.threadCount;
    }

    @Override
    public int getPriority() {
        return this.priority;
    }

    @Override
    public long getVirtualSize() {
        return this.virtualSize;
    }

    @Override
    public long getKernelTime() {
        return this.kernelTime;
    }

    @Override
    public long getUserTime() {
        return this.userTime;
    }

    @Override
    public long getUpTime() {
        return this.upTime;
    }

    @Override
    public long getStartTime() {
        return this.startTime;
    }

    @Override
    public long getBytesRead() {
        return this.bytesRead;
    }

    @Override
    public long getBytesWritten() {
        return this.bytesWritten;
    }

    @Override
    public double getProcessCpuLoadCumulative() {
        return cumulativeCpuLoad.get();
    }

    private double queryCumulativeCpuLoad() {
        return getUpTime() > 0d ? (getKernelTime() + getUserTime()) / (double) getUpTime() : 0d;
    }

    @Override
    public double getProcessCpuLoadBetweenTicks(@Nullable OSProcess priorSnapshot) {
        if (priorSnapshot != null && this.processID == priorSnapshot.getProcessID()
                && getUpTime() > priorSnapshot.getUpTime()) {
            return (getUserTime() - priorSnapshot.getUserTime() + getKernelTime() - priorSnapshot.getKernelTime())
                    / (double) (getUpTime() - priorSnapshot.getUpTime());
        }
        return getProcessCpuLoadCumulative();
    }

    @Override
    public String toString() {
        StringBuilder builder = new StringBuilder("OSProcess@");
        builder.append(Integer.toHexString(hashCode()));
        builder.append("[processID=").append(this.processID);
        builder.append(", name=").append(getName()).append(']');
        return builder.toString();
    }

    /**
     * Reads a {@code /proc} link to a process's working directory. Reads the link itself rather than resolving its
     * target, which would look up every component of the path and block on a working directory whose network file
     * system does not answer.
     *
     * @param link the path of the link
     * @return the working directory, or the empty string if the link cannot be read
     */
    protected static String readWorkingDirectoryLink(String link) {
        String cwd = FileUtil.readSymlinkTarget(new File(link));
        return cwd == null ? "" : trimTrailingSeparators(cwd);
    }

    /**
     * Drops the separators that end a path, as resolving the path did, keeping the root. AIX ends a working directory
     * link's target with one.
     *
     * @param path an absolute path
     * @return the path without trailing separators, or {@code /} for the root
     */
    static String trimTrailingSeparators(String path) {
        int end = path.length();
        while (end > 1 && path.charAt(end - 1) == '/') {
            end--;
        }
        return path.substring(0, end);
    }
}
