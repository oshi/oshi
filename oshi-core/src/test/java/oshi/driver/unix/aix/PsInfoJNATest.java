/*
 * Copyright 2022-2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.driver.unix.aix;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import java.io.File;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;

import oshi.SystemInfo;
import oshi.driver.common.unix.aix.AixLwpsInfo;
import oshi.driver.common.unix.aix.AixPsInfo;
import oshi.driver.common.unix.aix.PsInfo;
import oshi.driver.unix.ProcAddressSpaceReader;
import oshi.jna.platform.unix.AixLibc;
import oshi.software.os.OperatingSystem;
import oshi.util.Constants;
import oshi.util.ParseUtil;
import oshi.util.tuples.Pair;

@EnabledOnOs(OS.AIX)
class PsInfoJNATest {
    @Test
    void testQueryPsInfo() {
        OperatingSystem os = new SystemInfo().getOperatingSystem();
        int pid = os.getProcessId();
        AixPsInfo psinfo = PsInfo.queryPsInfo(pid);
        assertNotNull(psinfo, "psinfo should be readable for the current process");
        assertThat("Process ID in structure should match PID", psinfo.pr_pid, is((long) pid));

        Pair<List<String>, Map<String, String>> argsEnv = PsInfo.queryArgsEnv(pid, psinfo,
                pageSize -> ProcAddressSpaceReader.open(AixLibc.INSTANCE, pid, pageSize, PsInfo.MAX_ARG_BYTES));
        assertThat("Arg list size should match argc", argsEnv.getA().size(), is(psinfo.pr_argc));

        // A thread that has just ended can stay listed after its lwpsinfo is gone, as the executor thread of a test
        // with a timeout does, so only the current thread must be readable
        int self = os.getThreadId();
        File directory = new File(String.format(Locale.ROOT, "/proc/%d/lwp", pid));
        File[] numericFiles = directory.listFiles(file -> Constants.DIGITS.matcher(file.getName()).matches());
        assertNotNull(numericFiles);
        boolean listedSelf = false;
        for (File lwpidFile : numericFiles) {
            int tid = ParseUtil.parseIntOrDefault(lwpidFile.getName(), 0);
            AixLwpsInfo lwpsinfo = PsInfo.queryLwpsInfo(pid, tid);
            if (tid == self) {
                listedSelf = true;
                assertNotNull(lwpsinfo, "lwpsinfo should be readable for the current thread");
            }
            if (lwpsinfo != null) {
                assertThat("Thread ID in structure should match TID", lwpsinfo.pr_lwpid, is((long) tid));
            }
        }
        assertThat("The current thread should be listed", listedSelf, is(true));
    }
}
