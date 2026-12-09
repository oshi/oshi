/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.software.common.os.unix.aix;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;

import oshi.driver.common.unix.aix.AixPsInfo;

class AixOSProcessTest {

    @Test
    void testSameImage() {
        AixPsInfo before = psinfo("/usr/bin/ksh -c ls", 0x1000L);
        assertThat(AixOSProcess.sameImage(before, psinfo("/usr/bin/ksh -c ls", 0x1000L)), is(true));
        // An exec moves the tables or changes the command
        assertThat(AixOSProcess.sameImage(before, psinfo("/usr/bin/ksh -c ls", 0x2000L)), is(false));
        assertThat(AixOSProcess.sameImage(before, psinfo("ls", 0x1000L)), is(false));
        // A failed later read is no evidence of an exec; a failed earlier read calls for another try with the later one
        assertThat(AixOSProcess.sameImage(before, null), is(true));
        assertThat(AixOSProcess.sameImage(null, null), is(true));
        assertThat(AixOSProcess.sameImage(null, before), is(false));
    }

    private static AixPsInfo psinfo(String psargs, long argv) {
        AixPsInfo info = new AixPsInfo(ByteBuffer.allocate(2048));
        byte[] bytes = psargs.getBytes(StandardCharsets.UTF_8);
        System.arraycopy(bytes, 0, info.pr_psargs, 0, bytes.length);
        info.pr_argc = 3;
        info.pr_argv = argv;
        info.pr_envp = argv + 0x100L;
        return info;
    }
}
