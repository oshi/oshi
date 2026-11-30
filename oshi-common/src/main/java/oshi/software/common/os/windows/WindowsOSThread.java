/*
 * Copyright 2020-2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.software.common.os.windows;

import static oshi.software.os.OSProcess.State.INVALID;
import static oshi.software.os.OSProcess.State.NEW;
import static oshi.software.os.OSProcess.State.OTHER;
import static oshi.software.os.OSProcess.State.RUNNING;
import static oshi.software.os.OSProcess.State.SLEEPING;
import static oshi.software.os.OSProcess.State.STOPPED;
import static oshi.software.os.OSProcess.State.SUSPENDED;
import static oshi.software.os.OSProcess.State.WAITING;

import org.jspecify.annotations.Nullable;

import oshi.annotation.concurrent.ThreadSafe;
import oshi.driver.common.windows.registry.ThreadPerfCounterBlock;
import oshi.software.common.AbstractOSThread;

/**
 * OSThread implementation for Windows, shared by the JNA and FFM backends: a thread's data comes from the performance
 * counter block the operating system object reads for it.
 */
@ThreadSafe
public class WindowsOSThread extends AbstractOSThread {

    private final WindowsOperatingSystem os;

    /**
     * Constructor.
     *
     * @param os       the operating system, whose cached thread data refreshes this thread
     * @param pid      the pid
     * @param tid      the tid
     * @param procName the procName
     * @param pcb      the pcb
     */
    public WindowsOSThread(WindowsOperatingSystem os, int pid, int tid, @Nullable String procName,
            @Nullable ThreadPerfCounterBlock pcb) {
        super(pid);
        this.os = os;
        this.threadId = tid;
        updateAttributes(procName, pcb);
    }

    /**
     * {@inheritDoc}
     * <p>
     * Reads this thread's counters from the performance data the operating system object caches briefly for every
     * thread, so a caller updating each thread of a process shares one read of it.
     */
    @Override
    public boolean updateAttributes() {
        ThreadPerfCounterBlock pcb = this.os.getCachedThreadMap().get(getThreadId());
        // Windows reuses thread IDs, so a block under this ID may belong to a thread of another process
        if (pcb != null && pcb.getOwningProcessID() != getOwningProcessId()) {
            pcb = null;
        }
        return updateAttributes(getProcName(), pcb);
    }

    /**
     * Updates thread attributes from a performance counter block.
     *
     * @param procName the owning process name
     * @param pcb      the thread performance counter block, or null if unavailable
     * @return true if the thread is valid after the update
     */
    private synchronized boolean updateAttributes(@Nullable String procName, @Nullable ThreadPerfCounterBlock pcb) {
        if (pcb == null) {
            this.state = INVALID;
            return false;
        } else if (pcb.getName().contains("/") || procName == null || procName.isEmpty()) {
            this.name = pcb.getName();
        } else {
            this.name = procName + "/" + pcb.getName();
        }
        if (pcb.getThreadWaitReason() == 5) {
            state = SUSPENDED;
        } else {
            switch (pcb.getThreadState()) {
                case 0:
                    state = NEW;
                    break;
                case 2:
                case 3:
                    state = RUNNING;
                    break;
                case 4:
                    state = STOPPED;
                    break;
                case 5:
                    state = SLEEPING;
                    break;
                case 1:
                case 6:
                    state = WAITING;
                    break;
                case 7:
                default:
                    state = OTHER;
            }
        }
        startMemoryAddress = pcb.getStartAddress();
        contextSwitches = pcb.getContextSwitches();
        kernelTime = pcb.getKernelTime();
        userTime = pcb.getUserTime();
        startTime = pcb.getStartTime();
        upTime = System.currentTimeMillis() - pcb.getStartTime();
        priority = pcb.getPriority();
        return true;
    }

    /**
     * Returns the process name prefix used for thread name construction.
     *
     * @return the process name (portion before "/" in the thread name)
     */
    private String getProcName() {
        return this.name == null ? "" : this.name.split("/", -1)[0];
    }
}
