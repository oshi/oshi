/*
 * Copyright 2022-2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.driver.unix.solaris;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import java.io.File;
import java.util.Locale;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;

import oshi.SystemInfo;
import oshi.driver.common.unix.solaris.PsInfo;
import oshi.driver.common.unix.solaris.SolarisLwpsInfo;
import oshi.driver.common.unix.solaris.SolarisPsInfo;
import oshi.software.os.OperatingSystem;
import oshi.util.Constants;
import oshi.util.ParseUtil;

@EnabledOnOs(OS.SOLARIS)
class PsInfoTest {
    @Test
    void testQueryPsInfo() {
        OperatingSystem os = new SystemInfo().getOperatingSystem();
        int pid = os.getProcessId();
        SolarisPsInfo psinfo = PsInfo.queryPsInfo(pid);
        assertNotNull(psinfo, "psinfo should not be null for the current process");
        assertThat("Process ID in structure should match PID", psinfo.pr_pid, is(pid));
        // A thread that has just ended can stay listed after its lwpsinfo is gone, as the executor thread of a test
        // with a timeout does, so only the current thread must be readable
        int self = os.getThreadId();
        File directory = new File(String.format(Locale.ROOT, "/proc/%d/lwp", pid));
        File[] numericFiles = directory.listFiles(file -> Constants.DIGITS.matcher(file.getName()).matches());
        assertNotNull(numericFiles);
        boolean listedSelf = false;
        for (File lwpidFile : numericFiles) {
            int tid = ParseUtil.parseIntOrDefault(lwpidFile.getName(), 0);
            SolarisLwpsInfo lwpsinfo = PsInfo.queryLwpsInfo(pid, tid);
            if (tid == self) {
                listedSelf = true;
                assertNotNull(lwpsinfo, "lwpsinfo should be readable for the current thread");
            }
            if (lwpsinfo != null) {
                assertThat("Thread ID in structure should match TID", lwpsinfo.pr_lwpid, is(tid));
            }
        }
        assertThat("The current thread should be listed", listedSelf, is(true));
    }
}
