/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.software.os;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.notNullValue;

import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.function.Predicate;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

import oshi.software.os.OperatingSystem.OSVersionInfo;

class OperatingSystemTest {

    /**
     * Base stub providing shared no-op implementations for OperatingSystem methods. Subclasses override only the
     * methods relevant to each test scenario.
     */
    private abstract static class StubOperatingSystem implements OperatingSystem {
        @Override
        public FileSystem getFileSystem() {
            throw new UnsupportedOperationException("not exercised by this test");
        }

        @Override
        public InternetProtocolStats getInternetProtocolStats() {
            throw new UnsupportedOperationException("not exercised by this test");
        }

        @Override
        public List<OSProcess> getProcesses(@Nullable Predicate<OSProcess> filter, @Nullable Comparator<OSProcess> sort,
                int limit) {
            return Collections.emptyList();
        }

        @Override
        public @Nullable OSProcess getProcess(int pid) {
            // Load-bearing: the getCurrentProcess() default-method test needs a failed lookup
            return null;
        }

        @Override
        public List<OSProcess> getChildProcesses(int parentPid, @Nullable Predicate<OSProcess> filter,
                @Nullable Comparator<OSProcess> sort, int limit) {
            return Collections.emptyList();
        }

        @Override
        public List<OSProcess> getDescendantProcesses(int parentPid, @Nullable Predicate<OSProcess> filter,
                @Nullable Comparator<OSProcess> sort, int limit) {
            return Collections.emptyList();
        }

        @Override
        public int getProcessCount() {
            return 0;
        }

        @Override
        public OSThread getCurrentThread() {
            throw new UnsupportedOperationException("not exercised by this test");
        }

        @Override
        public int getThreadCount() {
            return 0;
        }

        @Override
        public int getBitness() {
            return 64;
        }

        @Override
        public long getSystemUptime() {
            return 0L;
        }

        @Override
        public long getSystemBootTime() {
            return 0L;
        }

        @Override
        public NetworkParams getNetworkParams() {
            throw new UnsupportedOperationException("not exercised by this test");
        }
    }

    // Minimal stub — returns null for getProcess(pid), exercises default method behavior
    private static final OperatingSystem MINIMAL = new StubOperatingSystem() {
        @Override
        public String getFamily() {
            return "TestOS";
        }

        @Override
        public String getManufacturer() {
            return "TestCorp";
        }

        @Override
        public OSVersionInfo getVersionInfo() {
            return new OSVersionInfo("1.0", "Codename", "1000");
        }

        @Override
        public int getProcessId() {
            return 1;
        }

        @Override
        public int getThreadId() {
            return 1;
        }
    };

    private static final OperatingSystem OVERRIDING = new StubOperatingSystem() {
        @Override
        public String getFamily() {
            return "OverrideOS";
        }

        @Override
        public String getManufacturer() {
            return "OverrideCorp";
        }

        @Override
        public OSVersionInfo getVersionInfo() {
            return new OSVersionInfo("2.0", null, null);
        }

        @Override
        public int getProcessId() {
            return 2;
        }

        @Override
        public int getThreadId() {
            return 2;
        }

        @Override
        public boolean isElevated() {
            return true;
        }

        @Override
        public List<OSService> getServices() {
            return List.of(new OSService("svc", 1, OSService.State.RUNNING));
        }

        @Override
        public List<OSSession> getSessions() {
            return List.of(new OSSession("user", "tty1", 0L, "localhost"));
        }

        @Override
        public List<OSDesktopWindow> getDesktopWindows(boolean visibleOnly) {
            return List
                    .of(new OSDesktopWindow(1L, "Title", "cmd", new java.awt.Rectangle(0, 0, 100, 100), 1L, 0, true));
        }

        @Override
        public List<ApplicationInfo> getInstalledApplications() {
            return List.of(new ApplicationInfo("App", "1.0", "Vendor", 0L, null));
        }
    };

    @Test
    void testDefaultGetProcessesNoArg() {
        assertThat(MINIMAL.getProcesses(), is(notNullValue()));
        assertThat(MINIMAL.getProcesses(), is(empty()));
    }

    @Test
    void testDefaultGetProcessesCollection() {
        // getProcess returns null, so filtered out
        assertThat(MINIMAL.getProcesses(List.of(1, 2, 3)), is(empty()));
    }

    /**
     * MINIMAL implements the interface directly rather than extending AbstractOperatingSystem, so this covers the
     * default method itself: its getProcess(int) returns null for every pid, as a failed native read would, and
     * getCurrentProcess() must still honor its non-null contract.
     */
    @Test
    void testDefaultGetCurrentProcess() {
        OSProcess proc = MINIMAL.getCurrentProcess();
        assertThat("never null, even when getProcess cannot find it", proc, is(notNullValue()));
        assertThat("keeps the real process ID", proc.getProcessID(), is(MINIMAL.getProcessId()));
        assertThat("we are, in fact, running", proc.getState(), is(OSProcess.State.RUNNING));
        assertThat("threads empty rather than null", proc.getThreadDetails(), is(empty()));
        assertThat("arguments empty rather than null", proc.getArguments(), is(empty()));
        assertThat("name not null", proc.getName(), is(notNullValue()));
        assertThat("user not null", proc.getUser(), is(notNullValue()));
    }

    /**
     * An unknown process ID is reported as 0, which names a real kernel or idle process on most platforms, so
     * getCurrentProcess() must return the stand-in rather than look it up.
     */
    @Test
    void testDefaultGetCurrentProcessUnknownPid() {
        OperatingSystem unknownPid = new StubOperatingSystem() {
            @Override
            public String getFamily() {
                return "TestOS";
            }

            @Override
            public String getManufacturer() {
                return "TestCorp";
            }

            @Override
            public OSVersionInfo getVersionInfo() {
                return new OSVersionInfo("1.0", null, null);
            }

            @Override
            public int getProcessId() {
                return 0;
            }

            @Override
            public int getThreadId() {
                return 0;
            }

            @Override
            public @Nullable OSProcess getProcess(int pid) {
                throw new AssertionError("getCurrentProcess() looked up pid " + pid);
            }
        };
        OSProcess proc = unknownPid.getCurrentProcess();
        assertThat("never null", proc, is(notNullValue()));
        assertThat("reports the unknown process ID", proc.getProcessID(), is(0));
    }

    @Test
    void testDefaultIsElevated() {
        assertThat(MINIMAL.isElevated(), is(false));
    }

    @Test
    void testDefaultGetServices() {
        assertThat(MINIMAL.getServices(), is(notNullValue()));
        assertThat(MINIMAL.getServices(), is(empty()));
    }

    @Test
    void testDefaultGetSessions() {
        assertThat(MINIMAL.getSessions(), is(notNullValue()));
        assertThat(MINIMAL.getSessions(), is(empty()));
    }

    @Test
    void testDefaultGetDesktopWindows() {
        assertThat(MINIMAL.getDesktopWindows(true), is(notNullValue()));
        assertThat(MINIMAL.getDesktopWindows(true), is(empty()));
    }

    @Test
    void testDefaultGetInstalledApplications() {
        assertThat(MINIMAL.getInstalledApplications(), is(notNullValue()));
        assertThat(MINIMAL.getInstalledApplications(), is(empty()));
    }

    @Test
    void testDefaultGetAvailableUpdates() {
        assertThat(MINIMAL.getAvailableUpdates().getLastChecked(), is(0L));
        assertThat(MINIMAL.getAvailableUpdates().getUpdates(), is(empty()));
    }

    @Test
    void testOverriddenDefaults() {
        assertThat(OVERRIDING.isElevated(), is(true));
        assertThat(OVERRIDING.getServices(), hasSize(1));
        assertThat(OVERRIDING.getSessions(), hasSize(1));
        assertThat(OVERRIDING.getDesktopWindows(true), hasSize(1));
        assertThat(OVERRIDING.getInstalledApplications(), hasSize(1));
    }

    @Test
    void testOSVersionInfoWithCodeNameAndBuild() {
        OSVersionInfo v = new OSVersionInfo("11", "Bullseye", "20211010");
        assertThat(v.getVersion(), is("11"));
        assertThat(v.getCodeName(), is("Bullseye"));
        assertThat(v.getBuildNumber(), is("20211010"));
        assertThat(v.toString(), is("11 (Bullseye) build 20211010"));
    }

    @Test
    void testOSVersionInfoNullCodeNameAndBuild() {
        OSVersionInfo v = new OSVersionInfo("2.0", null, null);
        assertThat(v.toString(), is("2.0"));
    }
}
