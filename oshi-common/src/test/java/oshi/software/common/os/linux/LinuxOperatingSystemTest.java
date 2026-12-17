/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.software.common.os.linux;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import oshi.software.os.OSService;
import oshi.software.os.OSService.State;
import oshi.util.Constants;
import oshi.util.tuples.Triplet;

@EnabledOnOs(OS.LINUX)
class LinuxOperatingSystemTest {

    // Fixture: /etc/os-release from Ubuntu 22.04
    private static final List<String> OS_RELEASE_UBUNTU = List.of("NAME=\"Ubuntu\"",
            "VERSION=\"22.04.3 LTS (Jammy Jellyfish)\"", "ID=ubuntu", "VERSION_ID=\"22.04\"",
            "PRETTY_NAME=\"Ubuntu 22.04.3 LTS\"");

    // Fixture: /etc/os-release from CentOS Stream (no codename in VERSION)
    private static final List<String> OS_RELEASE_CENTOS = List.of("NAME=\"CentOS Stream\"", "VERSION=\"9\"",
            "ID=\"centos\"", "VERSION_ID=\"9\"");

    // Fixture: lsb_release -a output
    private static final List<String> LSB_RELEASE = List.of(
            "LSB Version:\tcore-11.1.0ubuntu4-noarch:security-11.1.0ubuntu4-noarch", "Distributor ID:\tUbuntu",
            "Description:\tUbuntu 22.04.3 LTS", "Release:\t22.04", "Codename:\tjammy");

    @Test
    void testReadOsReleaseUbuntu() {
        Triplet<String, String, String> result = LinuxOperatingSystem.readOsRelease(OS_RELEASE_UBUNTU);
        assertNotNull(result);
        assertThat(result.getA(), is("Ubuntu"));
        assertThat(result.getB(), is("22.04.3 LTS"));
        assertThat(result.getC(), is("Jammy Jellyfish"));
    }

    @Test
    void testReadOsReleaseCentOS() {
        Triplet<String, String, String> result = LinuxOperatingSystem.readOsRelease(OS_RELEASE_CENTOS);
        assertNotNull(result);
        assertThat(result.getA(), is("CentOS Stream"));
        assertThat(result.getB(), is("9"));
    }

    @Test
    void testReadOsReleaseEmpty() {
        assertThat(LinuxOperatingSystem.readOsRelease(Collections.emptyList()), is(nullValue()));
    }

    @Test
    void testReadOsReleaseNoName() {
        List<String> noName = List.of("VERSION=\"1.0\"", "VERSION_ID=\"1\"");
        assertThat(LinuxOperatingSystem.readOsRelease(noName), is(nullValue()));
    }

    @Test
    void testExecLsbRelease() {
        Triplet<String, String, String> result = LinuxOperatingSystem.execLsbRelease(LSB_RELEASE);
        assertNotNull(result);
        assertThat(result.getA(), is("Ubuntu"));
        assertThat(result.getB(), is("22.04"));
        assertThat(result.getC(), is("jammy"));
    }

    @Test
    void testExecLsbReleaseEmpty() {
        assertThat(LinuxOperatingSystem.execLsbRelease(Collections.emptyList()), is(nullValue()));
    }

    @Test
    void testExecLsbReleaseDescriptionOnly() {
        List<String> descOnly = List.of("Description:\tFedora release 38 (Thirty Eight)");
        Triplet<String, String, String> result = LinuxOperatingSystem.execLsbRelease(descOnly);
        assertNotNull(result);
        assertThat(result.getA(), is("Fedora"));
        assertThat(result.getB(), is("38"));
        assertThat(result.getC(), is("Thirty Eight"));
    }

    // -------------------------------------------------------------------------
    // getParentPidFromStat — parses /proc/[pid]/stat
    // -------------------------------------------------------------------------

    @Test
    void testGetParentPidFromStat() {
        // Real /proc/[pid]/stat line: pid (comm) state ppid ...
        String stat = "1234 (bash) S 567 1234 1234 0 -1 4194304 1234 0 0 0 0 0 0 0 20 0 1 0 12345 67890 0 "
                + "18446744073709551615 0 0 0 0 0 0 0 0 65536 0 0 0 17 0 0 0 0 0 0 0 0 0 0 0 0 0 0";
        assertThat(LinuxOperatingSystem.getParentPidFromStat(stat), is(567));
    }

    @Test
    void testGetParentPidFromStatInit() {
        // PID 1 (init/systemd) has PPID 0
        String stat = "1 (systemd) S 0 1 1 0 -1 4194560 12345 0 0 0 0 0 0 0 20 0 1 0 1 67890 0 "
                + "18446744073709551615 0 0 0 0 0 0 0 0 65536 0 0 0 17 0 0 0 0 0 0 0 0 0 0 0 0 0 0";
        assertThat(LinuxOperatingSystem.getParentPidFromStat(stat), is(0));
    }

    @Test
    void testGetParentPidFromStatEmpty() {
        assertThat(LinuxOperatingSystem.getParentPidFromStat(""), is(0));
    }

    @Test
    void testGetParentPidFromStatCommWithSpaces() {
        // Process name can contain spaces and parentheses
        String stat = "42 (Web Content (pid 42)) S 100 42 42 0 -1 0 0 0 0 0 0 0 0 0 20 0 1 0 0 0 0 "
                + "18446744073709551615 0 0 0 0 0 0 0 0 0 0 0 0 17 0 0 0 0 0 0 0 0 0 0 0 0 0 0";
        assertThat(LinuxOperatingSystem.getParentPidFromStat(stat), is(100));
    }

    // -------------------------------------------------------------------------
    // readLsbRelease — parses /etc/lsb-release
    // -------------------------------------------------------------------------

    @Test
    void testReadLsbRelease() {
        List<String> lines = """
                DISTRIB_ID=Ubuntu
                DISTRIB_RELEASE=20.04
                DISTRIB_CODENAME=focal
                DISTRIB_DESCRIPTION="Ubuntu 20.04.6 LTS"
                """.lines().toList();
        Triplet<String, String, String> result = LinuxOperatingSystem.readLsbRelease(lines);
        assertNotNull(result);
        assertThat(result.getA(), is("Ubuntu"));
        assertThat(result.getB(), is("20.04"));
        assertThat(result.getC(), is("focal"));
    }

    @Test
    void testReadLsbReleaseDescriptionWithRelease() {
        List<String> lines = List.of("DISTRIB_DESCRIPTION=\"Fedora release 38 (Thirty Eight)\"");
        Triplet<String, String, String> result = LinuxOperatingSystem.readLsbRelease(lines);
        assertNotNull(result);
        assertThat(result.getA(), is("Fedora"));
        assertThat(result.getB(), is("38"));
        assertThat(result.getC(), is("Thirty Eight"));
    }

    @Test
    void testReadLsbReleaseEmpty() {
        assertThat(LinuxOperatingSystem.readLsbRelease(Collections.emptyList()), is(nullValue()));
    }

    // -------------------------------------------------------------------------
    // readDistribRelease — parses distrib-release files
    // -------------------------------------------------------------------------

    @Test
    void testReadDistribRelease() {
        List<String> lines = List.of("CentOS release 6.10 (Final)");
        Triplet<String, String, String> result = LinuxOperatingSystem.readDistribRelease(lines);
        assertNotNull(result);
        assertThat(result.getA(), is("CentOS"));
        assertThat(result.getB(), is("6.10"));
        assertThat(result.getC(), is("Final"));
    }

    @Test
    void testReadDistribReleaseVersion() {
        List<String> lines = List.of("SUSE Linux Enterprise Server VERSION 15");
        Triplet<String, String, String> result = LinuxOperatingSystem.readDistribRelease(lines);
        assertNotNull(result);
        assertThat(result.getA(), is("SUSE Linux Enterprise Server"));
        assertThat(result.getB(), is("15"));
        assertThat(result.getC(), is(Constants.UNKNOWN));
    }

    @Test
    void testReadDistribReleaseEmpty() {
        assertThat(LinuxOperatingSystem.readDistribRelease(Collections.emptyList()), is(nullValue()));
    }

    // -------------------------------------------------------------------------
    // parseRelease — pure parsing logic
    // -------------------------------------------------------------------------

    @Test
    void testParseRelease() {
        Triplet<String, String, String> result = LinuxOperatingSystem
                .parseRelease("Red Hat Enterprise Linux release 8.5 (Ootpa)", " release ");
        assertThat(result.getA(), is("Red Hat Enterprise Linux"));
        assertThat(result.getB(), is("8.5"));
        assertThat(result.getC(), is("Ootpa"));
    }

    @Test
    void testParseReleaseNoCodename() {
        Triplet<String, String, String> result = LinuxOperatingSystem.parseRelease("Debian release 11", " release ");
        assertNotNull(result);
        assertThat(result.getA(), is("Debian"));
        assertThat(result.getB(), is("11"));
        assertThat(result.getC(), is(Constants.UNKNOWN));
    }

    @Test
    void testParseReleaseNoVersion() {
        Triplet<String, String, String> result = LinuxOperatingSystem.parseRelease("MyLinux", " release ");
        assertNotNull(result);
        assertThat(result.getA(), is("MyLinux"));
        assertThat(result.getB(), is(Constants.UNKNOWN));
        assertThat(result.getC(), is(Constants.UNKNOWN));
    }

    // -------------------------------------------------------------------------
    // filenameToFamily — maps release filename to distro family
    // -------------------------------------------------------------------------

    @Test
    void testFilenameToFamilyEmpty() {
        assertThat(LinuxOperatingSystem.filenameToFamily(""), is("Solaris"));
    }

    @Test
    void testFilenameToFamilyIssue() {
        assertThat(LinuxOperatingSystem.filenameToFamily("issue"), is("Unknown"));
    }

    @Test
    void testFilenameToFamilyUnknown() {
        // Unknown name gets capitalized
        assertThat(LinuxOperatingSystem.filenameToFamily("mylinux"), is("Mylinux"));
    }

    @Test
    void testReleaseFilenameToFamily() {
        // A table entry, every suffix, and a name with no entry
        assertThat(LinuxOperatingSystem.releaseFilenameToFamily("/etc/redhat-release"), is("Red Hat Linux"));
        assertThat(LinuxOperatingSystem.releaseFilenameToFamily("/etc/debian_version"), is("Debian"));
        assertThat(LinuxOperatingSystem.releaseFilenameToFamily("/etc/slackware-version"), is("Slackware"));
        assertThat(LinuxOperatingSystem.releaseFilenameToFamily("/etc/pld_release"), is("PLD"));
        assertThat(LinuxOperatingSystem.releaseFilenameToFamily("/etc/release"), is("Solaris"));
        assertThat(LinuxOperatingSystem.releaseFilenameToFamily("/etc/issue"), is("Unknown"));
    }

    @Test
    void testReleaseFilenameToFamilyMatchesTableKeysAfterStripping() {
        // The lookup lower-cases the name and strips hyphens, so these rows have to be keyed that way
        assertThat(LinuxOperatingSystem.releaseFilenameToFamily("/etc/SuSE-release"), is("SUSE Linux"));
        assertThat(LinuxOperatingSystem.releaseFilenameToFamily("/etc/e-smith-release"), is("SME Server"));
        assertThat(LinuxOperatingSystem.releaseFilenameToFamily("/etc/mandrakelinux-release"), is("Mandrake"));
        assertThat(LinuxOperatingSystem.releaseFilenameToFamily("/etc/UnitedLinux-release"), is("UnitedLinux"));
        assertThat(LinuxOperatingSystem.releaseFilenameToFamily("/etc/openwrt_release"), is("OpenWrt"));
        assertThat(LinuxOperatingSystem.releaseFilenameToFamily("/etc/amazon-linux-release"), is("Amazon Linux"));
    }

    // -------------------------------------------------------------------------
    // readOsRelease — additional branch coverage
    // -------------------------------------------------------------------------

    @Test
    void testReadOsReleaseCommaSeparator() {
        // VERSION uses ", " separator instead of parentheses
        List<String> lines = List.of("NAME=\"Ubuntu\"", "VERSION=\"22.04, Jammy\"", "VERSION_ID=\"22.04\"");
        Triplet<String, String, String> result = LinuxOperatingSystem.readOsRelease(lines);
        assertNotNull(result);
        assertThat(result.getA(), is("Ubuntu"));
        assertThat(result.getB(), is("22.04"));
        assertThat(result.getC(), is("Jammy"));
    }

    @Test
    void testReadOsReleaseVersionIdFallback() {
        // No VERSION= line, falls back to VERSION_ID=
        List<String> lines = List.of("NAME=\"Alpine Linux\"", "VERSION_ID=\"3.18.4\"");
        Triplet<String, String, String> result = LinuxOperatingSystem.readOsRelease(lines);
        assertNotNull(result);
        assertThat(result.getA(), is("Alpine Linux"));
        assertThat(result.getB(), is("3.18.4"));
        assertThat(result.getC(), is(Constants.UNKNOWN));
    }

    @Test
    void testReadOsReleaseNameAfterVersion() {
        // NAME= appears after VERSION= to verify order independence
        List<String> lines = """
                VERSION="20.04.6 LTS (Focal Fossa)"
                VERSION_ID="20.04"
                NAME="Ubuntu"
                """.lines().toList();
        Triplet<String, String, String> result = LinuxOperatingSystem.readOsRelease(lines);
        assertNotNull(result);
        assertThat(result.getA(), is("Ubuntu"));
        assertThat(result.getB(), is("20.04.6 LTS"));
        assertThat(result.getC(), is("Focal Fossa"));
    }

    // -------------------------------------------------------------------------
    // execLsbRelease — Description with " release " plus explicit Release/Codename
    // -------------------------------------------------------------------------

    @Test
    void testExecLsbReleaseDescriptionWithExplicitReleaseCodename() {
        // When Release:/Codename: lines appear before Description:, the explicit
        // values are set first. Description's parsed version/codename do not override
        // because the code only sets them when versionId/codeName are still UNKNOWN.
        List<String> lines = """
                Distributor ID:\tFedora
                Release:\t39
                Codename:\tThirtyNine
                Description:\tFedora release 38 (Thirty Eight)
                """.lines().toList();
        Triplet<String, String, String> result = LinuxOperatingSystem.execLsbRelease(lines);
        assertNotNull(result);
        assertThat(result.getA(), is("Fedora"));
        assertThat(result.getB(), is("39"));
        assertThat(result.getC(), is("ThirtyNine"));
    }

    // -------------------------------------------------------------------------
    // readDistribRelease — " VERSION " delimiter
    // -------------------------------------------------------------------------

    @Test
    void testReadDistribReleaseVersionWithCodename() {
        // " VERSION " delimiter with a codename in parentheses
        List<String> lines = List.of("SUSE Linux Enterprise Server VERSION 15 (SP3)");
        Triplet<String, String, String> result = LinuxOperatingSystem.readDistribRelease(lines);
        assertNotNull(result);
        assertThat(result.getA(), is("SUSE Linux Enterprise Server"));
        assertThat(result.getB(), is("15"));
        assertThat(result.getC(), is("SP3"));
    }

    // -------------------------------------------------------------------------
    // parseServices — systemctl list-unit-files and /etc/init fallback
    // -------------------------------------------------------------------------

    @Test
    void testParseServicesSystemctl() {
        // Real `systemctl list-unit-files` columns: UNIT FILE, STATE, [VENDOR PRESET]. Only ".service"/"enabled"
        // rows count; already-running services are dropped by full name or short (last dotted segment) name.
        List<String> systemctl = """
                UNIT FILE                              STATE      VENDOR PRESET
                cron.service                           enabled    enabled
                ssh.service                            enabled    enabled
                dbus-org.freedesktop.resolve1.service  enabled    enabled
                bluetooth.service                      disabled   enabled

                247 unit files listed.
                """.lines().toList();
        Set<String> running = new HashSet<>(List.of("ssh", "resolve1"));
        List<OSService> services = LinuxOperatingSystem.parseServices(systemctl, running, "/nonexistent-init-dir",
                "/nonexistent-init.d-dir");
        // ssh (full-name match) and resolve1 (short-name match) deduped; bluetooth disabled; only cron remains
        assertThat(services, hasSize(1));
        assertThat(services.get(0).getName(), is("cron"));
        assertThat(services.get(0).getState(), is(State.STOPPED));
        // systemctl produced a service, so the init-dir fallback (nonexistent path) is not consulted
    }

    @Test
    void testParseServicesSystemctlFoundSuppressesFallback(@TempDir Path initDir) throws IOException {
        // The only enabled unit is already running, so no stopped service is emitted -- but systemctl DID produce
        // output, so the /etc/init fallback must not run even though a .conf job is present in the init dir
        Files.writeString(initDir.resolve("tty1.conf"), "start on runlevel\n");
        List<String> systemctl = List.of("UNIT FILE          STATE      VENDOR PRESET",
                "ssh.service        enabled    enabled");
        Set<String> running = new HashSet<>(List.of("ssh"));
        List<OSService> services = LinuxOperatingSystem.parseServices(systemctl, running, initDir.toString(),
                initDir.toString());
        assertThat(services, is(empty()));
    }

    @Test
    void testParseServicesInitFallback(@TempDir Path initDir) throws IOException {
        // No systemctl services -> scan the init directory for *.conf upstart jobs
        Files.writeString(initDir.resolve("tty1.conf"), "start on runlevel\n");
        Files.writeString(initDir.resolve("ssh.conf"), "start on runlevel\n");
        Files.writeString(initDir.resolve("README.txt"), "not a job\n");
        Set<String> running = new HashSet<>(List.of("ssh"));
        List<OSService> services = LinuxOperatingSystem.parseServices(Collections.emptyList(), running,
                initDir.toString(), initDir.resolve("no-init.d").toString());
        // ssh.conf deduped against running, README.txt is not a .conf; only tty1 remains
        assertThat(services, hasSize(1));
        assertThat(services.get(0).getName(), is("tty1"));
        assertThat(services.get(0).getState(), is(State.STOPPED));
    }

    @Test
    void testParseServicesInitDirMissing(@TempDir Path tempDir) {
        // No systemctl services and a nonexistent init directory -> empty list (error logged)
        List<OSService> services = LinuxOperatingSystem.parseServices(Collections.emptyList(), new HashSet<>(),
                tempDir.resolve("does-not-exist").toString(), tempDir.resolve("does-not-exist.d").toString());
        assertThat(services, is(empty()));
    }

    @Test
    // A file's executable bit is not settable through java.io.File on Windows
    @DisabledOnOs(OS.WINDOWS)
    void testParseServicesInitdFallback(@TempDir Path tempDir) throws IOException {
        // OpenRC (Alpine) and SysV keep executable service scripts in /etc/init.d
        Path initd = Files.createDirectories(tempDir.resolve("init.d"));
        for (String script : List.of("sshd", "crond", "networking")) {
            Path p = initd.resolve(script);
            Files.writeString(p, "#!/sbin/openrc-run\n");
            assertThat(p.toFile().setExecutable(true), is(true));
        }
        // RHEL's helper library is not executable, and dotfiles are dependency caches
        Files.writeString(initd.resolve("functions"), "# sourced\n");
        Files.writeString(initd.resolve(".depend.boot"), "");
        Path upstart = Files.createDirectories(tempDir.resolve("init"));
        // An Upstart job of the same name as a script is the same service
        Files.writeString(upstart.resolve("networking.conf"), "start on runlevel\n");
        Set<String> running = new HashSet<>(List.of("sshd"));
        List<OSService> services = LinuxOperatingSystem.parseServices(Collections.emptyList(), running,
                upstart.toString(), initd.toString());
        assertThat(services.stream().map(OSService::getName).sorted().toList(), is(List.of("crond", "networking")));
    }

    // -------------------------------------------------------------------------
    // lsb_release -a and /etc/lsb-release — a Description with " release " overrides the family in either order
    // -------------------------------------------------------------------------

    @Test
    void testExecLsbReleaseDescriptionAfterDistributorIdOverridesFamily() {
        // lsb_release -a on RHEL 7 prints Distributor ID before Description
        List<String> lines = """
                LSB Version:\t:core-4.1-amd64:core-4.1-noarch
                Distributor ID:\tRedHatEnterpriseServer
                Description:\tRed Hat Enterprise Linux Server release 7.9 (Maipo)
                Release:\t7.9
                Codename:\tMaipo
                """.lines().toList();
        Triplet<String, String, String> result = LinuxOperatingSystem.execLsbRelease(lines);
        assertNotNull(result);
        assertThat(result.getA(), is("Red Hat Enterprise Linux Server"));
        assertThat(result.getB(), is("7.9"));
        assertThat(result.getC(), is("Maipo"));
    }

    @Test
    void testExecLsbReleaseDescriptionBeforeDistributorIdKeepsFamily() {
        List<String> lines = """
                Description:\tRed Hat Enterprise Linux Server release 7.9 (Maipo)
                Distributor ID:\tRedHatEnterpriseServer
                Release:\t7.9
                Codename:\tMaipo
                """.lines().toList();
        Triplet<String, String, String> result = LinuxOperatingSystem.execLsbRelease(lines);
        assertNotNull(result);
        assertThat(result.getA(), is("Red Hat Enterprise Linux Server"));
        assertThat(result.getB(), is("7.9"));
        assertThat(result.getC(), is("Maipo"));
    }

    @Test
    void testReadLsbReleaseDescriptionAfterOtherFieldsOverridesFamily() {
        // /etc/lsb-release lists DISTRIB_DESCRIPTION last. The explicit release and codename still win, and only the
        // family comes from the description
        List<String> lines = """
                DISTRIB_ID=CentOS
                DISTRIB_RELEASE=7.9.2009
                DISTRIB_CODENAME=Core
                DISTRIB_DESCRIPTION="CentOS Linux release 7 (Seven)"
                """.lines().toList();
        Triplet<String, String, String> result = LinuxOperatingSystem.readLsbRelease(lines);
        assertNotNull(result);
        assertThat(result.getA(), is("CentOS Linux"));
        assertThat(result.getB(), is("7.9.2009"));
        assertThat(result.getC(), is("Core"));
    }

    @Test
    void testReadLsbReleaseDescriptionFirstIgnoresLaterFields() {
        List<String> lines = """
                DISTRIB_DESCRIPTION="CentOS Linux release 7.9.2009 (Core)"
                DISTRIB_ID=CentOS
                DISTRIB_RELEASE=7
                DISTRIB_CODENAME=Seven
                """.lines().toList();
        Triplet<String, String, String> result = LinuxOperatingSystem.readLsbRelease(lines);
        assertNotNull(result);
        assertThat(result.getA(), is("CentOS Linux"));
        assertThat(result.getB(), is("7.9.2009"));
        assertThat(result.getC(), is("Core"));
    }

    // -------------------------------------------------------------------------
    // getReleaseFilename — /etc scan for *-release / *-version files
    // -------------------------------------------------------------------------

    @Test
    void testGetReleaseFilenameMatchesDistribFile(@TempDir Path etc) throws IOException {
        Files.writeString(etc.resolve("redhat-release"), "CentOS release 7\n");
        assertThat(LinuxOperatingSystem.getReleaseFilename(etc.toString()),
                is(etc.resolve("redhat-release").toString()));
    }

    @Test
    void testGetReleaseFilenameSkipsExcludedThenReleaseFallback(@TempDir Path etc) throws IOException {
        // os-release/lsb-release/system-release are handled elsewhere and excluded from the scan; with only those
        // present the scan falls back to the "release" file (Solaris-style) when it exists
        Files.writeString(etc.resolve("os-release"), "NAME=Ubuntu\n");
        Files.writeString(etc.resolve("lsb-release"), "DISTRIB_ID=Ubuntu\n");
        Files.writeString(etc.resolve("release"), "Solaris\n");
        assertThat(LinuxOperatingSystem.getReleaseFilename(etc.toString()), is(etc.resolve("release").toString()));
    }

    @Test
    void testGetReleaseFilenameIssueFallback(@TempDir Path etc) {
        // No matching *-release files and no "release" file -> fall back to the "issue" path
        assertThat(LinuxOperatingSystem.getReleaseFilename(etc.toString()), is(etc.resolve("issue").toString()));
    }

    @Test
    void testGetReleaseFilenameMatchesEverySuffix(@TempDir Path tempDir) throws IOException {
        for (String name : List.of("arch-release", "slackware-version", "pld_release", "debian_version")) {
            Path etc = Files.createDirectory(tempDir.resolve(name + ".d"));
            Files.writeString(etc.resolve(name), "x\n");
            assertThat(name, LinuxOperatingSystem.getReleaseFilename(etc.toString()), is(etc.resolve(name).toString()));
        }
    }

    @Test
    void testGetReleaseFilenameIgnoresOtherNames(@TempDir Path etc) throws IOException {
        // Neither the suffix in the middle of a name nor a different separator counts
        for (String name : List.of("release-notes", "hostname", "os-release.bak", "redhatrelease")) {
            Files.writeString(etc.resolve(name), "x\n");
        }
        assertThat(LinuxOperatingSystem.getReleaseFilename(etc.toString()), is(etc.resolve("issue").toString()));
    }

    @Test
    void testGetReleaseFilenameOnlyExcludesExactNames(@TempDir Path tempDir) throws IOException {
        // centos-release ends in "os-release" but is a distribution file
        Path etc = Files.createDirectory(tempDir.resolve("etc"));
        Files.writeString(etc.resolve("os-release"), "NAME=x\n");
        Files.writeString(etc.resolve("centos-release"), "x\n");
        assertThat(LinuxOperatingSystem.getReleaseFilename(etc.toString()),
                is(etc.resolve("centos-release").toString()));
    }
}
