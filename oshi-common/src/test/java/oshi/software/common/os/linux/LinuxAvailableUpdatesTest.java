/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.software.common.os.linux;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import oshi.software.os.ApplicationInfo;
import oshi.software.os.SoftwareUpdate;
import oshi.software.os.SoftwareUpdate.Classification;

class LinuxAvailableUpdatesTest {

    private static final List<ApplicationInfo> RPM_INSTALLED = List.of(
            app("curl-minimal", "7.76.1-29.el9_4", "aarch64"), app("expat", "2.5.0-2.el9_4", "aarch64"),
            app("python3-very-long-package-name-for-wrapping", "1.0-1.el9", "noarch"));

    private static ApplicationInfo app(String name, String version, String arch) {
        return new ApplicationInfo(name, version, "", 0L, Map.of("architecture", arch));
    }

    private static void assertUpdate(SoftwareUpdate update, String name, String installed, String available,
            Classification classification, String arch) {
        assertThat(update.getName(), is(name));
        assertThat(update.getInstalledVersion(), is(installed));
        assertThat(update.getAvailableVersion(), is(available));
        assertThat(update.getClassification(), is(classification));
        assertThat(update.getAdditionalInfo().get("architecture"), is(arch));
    }

    @Test
    void testParseAptDebian() {
        List<String> lines = """
                NOTE: This is only a simulation!
                      apt-get needs root privileges for real execution.
                Reading package lists...
                The following packages will be upgraded:
                  libssl3t64 login.defs
                Inst libssl3t64 [3.5.9-1~deb13u1] (3.5.10-1~deb13u1 Debian-Security:13/stable-security [arm64])
                Conf libssl3t64 (3.5.10-1~deb13u1 Debian-Security:13/stable-security [arm64])
                Inst login.defs [1:4.17.4-2] (1:4.17.4-2+deb13u1 Debian-Security:13/stable-security [all])
                Inst base-files [13.8] (13.9 Debian:13.3/stable [arm64])
                Inst libnew1 (2.0-1 Debian:13.3/stable [arm64])
                Inst libc6:i386 [2.41-12] (2.41-12+deb13u1 Debian:13.3/stable [i386]) []
                """.lines().toList();

        List<SoftwareUpdate> updates = LinuxAvailableUpdates.parseApt(lines);

        // The newly installed dependency is not an update
        assertThat(updates, hasSize(4));
        assertUpdate(updates.get(0), "libssl3t64", "3.5.9-1~deb13u1", "3.5.10-1~deb13u1", Classification.SECURITY,
                "arm64");
        assertThat(updates.get(0).getAdditionalInfo().get("repository"), is("Debian-Security:13/stable-security"));
        assertUpdate(updates.get(1), "login.defs", "1:4.17.4-2", "1:4.17.4-2+deb13u1", Classification.SECURITY, "all");
        assertUpdate(updates.get(2), "base-files", "13.8", "13.9", Classification.OTHER, "arm64");
        // dpkg names a foreign-architecture package without the :arch suffix
        assertUpdate(updates.get(3), "libc6", "2.41-12", "2.41-12+deb13u1", Classification.OTHER, "i386");
    }

    @Test
    void testParseAptUbuntuSecurityInEitherSuite() {
        List<String> lines = List.of(
                "Inst libc6 [2.39-0ubuntu8.8] (2.39-0ubuntu8.12 Ubuntu:24.04/noble-updates, Ubuntu:24.04/noble-security [amd64])",
                "Inst base-files [13ubuntu10.4] (13ubuntu10.5 Ubuntu:24.04/noble-updates [amd64])");

        List<SoftwareUpdate> updates = LinuxAvailableUpdates.parseApt(lines);

        assertThat(updates, hasSize(2));
        assertUpdate(updates.get(0), "libc6", "2.39-0ubuntu8.8", "2.39-0ubuntu8.12", Classification.SECURITY, "amd64");
        assertUpdate(updates.get(1), "base-files", "13ubuntu10.4", "13ubuntu10.5", Classification.OTHER, "amd64");
    }

    @Test
    void testParseDnf4WithWrappedName() {
        List<String> all = """

                curl-minimal.aarch64                7.76.1-44.el9_9.1                     baseos
                expat.aarch64                       2.5.0-9.el9_9.8                       baseos
                python3-very-long-package-name-for-wrapping.noarch
                                                    1.1-1.el9                             appstream
                kernel.aarch64                      5.14.0-611.el9                        baseos
                Obsoleting Packages
                grub2-tools.aarch64                 1:2.06-104.el9                        baseos
                    grub2-tools.aarch64             1:2.06-94.el9                         @anaconda
                """.lines().toList();
        List<String> security = """

                curl-minimal.aarch64                   7.76.1-44.el9_9.1                  baseos
                expat.aarch64                          2.5.0-9.el9_9.8                    baseos
                """.lines().toList();

        List<SoftwareUpdate> updates = LinuxAvailableUpdates.parseDnf(all, security, RPM_INSTALLED);

        assertThat(updates, hasSize(4));
        assertUpdate(updates.get(0), "curl-minimal", "7.76.1-29.el9_4", "7.76.1-44.el9_9.1", Classification.SECURITY,
                "aarch64");
        assertThat(updates.get(0).getAdditionalInfo().get("repository"), is("baseos"));
        assertUpdate(updates.get(1), "expat", "2.5.0-2.el9_4", "2.5.0-9.el9_9.8", Classification.SECURITY, "aarch64");
        assertUpdate(updates.get(2), "python3-very-long-package-name-for-wrapping", "1.0-1.el9", "1.1-1.el9",
                Classification.OTHER, "noarch");
        // Not among the installed applications passed in, so no installed version
        assertUpdate(updates.get(3), "kernel", "", "5.14.0-611.el9", Classification.OTHER, "aarch64");
    }

    @Test
    void testParseDnfWrappedNameWithoutContinuation() {
        // A wrapped name whose next line is not a version/repository continuation must not swallow that line:
        // a following ordinary entry, and a following wrapped entry, are still read.
        List<String> all = """
                python3-very-long-package-name-for-wrapping.noarch
                expat.aarch64                       2.5.0-9.el9_9.8                       baseos
                curl-minimal.aarch64
                python3-very-long-package-name-for-wrapping.noarch
                                                    1.1-1.el9                             appstream
                kernel.aarch64
                """.lines().toList();

        List<SoftwareUpdate> updates = LinuxAvailableUpdates.parseDnf(all, Collections.emptyList(), RPM_INSTALLED);

        assertThat(updates, hasSize(2));
        assertUpdate(updates.get(0), "expat", "2.5.0-2.el9_4", "2.5.0-9.el9_9.8", Classification.OTHER, "aarch64");
        assertUpdate(updates.get(1), "python3-very-long-package-name-for-wrapping", "1.0-1.el9", "1.1-1.el9",
                Classification.OTHER, "noarch");
    }

    @Test
    void testParseDnf5() {
        List<String> all = """
                Updating and loading repositories:
                Repositories loaded.
                Upgrades
                audit-libs.aarch64                   4.2.2-2.fc45      updates
                curl.aarch64                         8.21.0-10.fc45    updates
                """.lines().toList();
        List<String> security = """
                Upgrades
                curl.aarch64          8.21.0-10.fc45 updates
                """.lines().toList();

        List<SoftwareUpdate> updates = LinuxAvailableUpdates.parseDnf(all, security, Collections.emptyList());

        assertThat(updates, hasSize(2));
        assertUpdate(updates.get(0), "audit-libs", "", "4.2.2-2.fc45", Classification.OTHER, "aarch64");
        assertUpdate(updates.get(1), "curl", "", "8.21.0-10.fc45", Classification.SECURITY, "aarch64");

        List<SoftwareUpdate> unclassified = LinuxAvailableUpdates.parseDnf(all, null, Collections.emptyList());
        assertThat(unclassified, hasSize(2));
        assertUpdate(unclassified.get(1), "curl", "", "8.21.0-10.fc45", Classification.UNKNOWN, "aarch64");
    }

    @Test
    void testDnfCacheDir() {
        List<String> conf = """
                # see `man dnf.conf` for defaults and possible options
                [main]
                gpgcheck=1
                cachedir = /srv/dnf-cache
                [updates]
                system_cachedir=/elsewhere
                """.lines().toList();
        assertThat(LinuxAvailableUpdates.dnfCacheDir(conf, "cachedir", "/var/cache/dnf"), is("/srv/dnf-cache"));
        assertThat(LinuxAvailableUpdates.dnfCacheDir(conf, "system_cachedir", "/var/cache/libdnf5"),
                is("/var/cache/libdnf5"));
        assertThat(LinuxAvailableUpdates.dnfCacheDir(List.of("[main]", "cachedir="), "cachedir", "/var/cache/dnf"),
                is("/var/cache/dnf"));
        assertThat(LinuxAvailableUpdates.dnfCacheDir(Collections.emptyList(), "cachedir", "/var/cache/dnf"),
                is("/var/cache/dnf"));
    }

    @Test
    void testParseZypper() {
        List<String> lines = """
                S  | Repository                 | Name               | Current Version | Available Version | Arch
                ---+----------------------------+--------------------+-----------------+-------------------+--------
                v  | openSUSE-Tumbleweed-Update | openSUSE-build-key | 1.0-68.1        | 1.0-69.1          | aarch64
                """.lines().toList();

        List<SoftwareUpdate> updates = LinuxAvailableUpdates.parseZypper(lines);

        assertThat(updates, hasSize(1));
        assertUpdate(updates.get(0), "openSUSE-build-key", "1.0-68.1", "1.0-69.1", Classification.UNKNOWN, "aarch64");
        assertThat(updates.get(0).getAdditionalInfo().get("repository"), is("openSUSE-Tumbleweed-Update"));
    }

    @Test
    void testParseApk() {
        List<String> lines = """
                apk-tools-2.14.13-r0 x86_64 {apk-tools} (GPL-2.0-only) [upgradable from: apk-tools-2.14.4-r1]
                ca-certificates-bundle-20261020-r0 x86_64 {ca-certificates} (MPL-2.0 AND MIT) [upgradable from: ca-certificates-bundle-20260413-r0]
                lua5.4-libs-5.4.7-r0 x86_64 {lua5.4} (MIT) [upgradable from: lua5.4-libs-5.4.6-r1]
                not an update line
                """
                .lines().toList();

        List<SoftwareUpdate> updates = LinuxAvailableUpdates.parseApk(lines);

        assertThat(updates, hasSize(3));
        assertUpdate(updates.get(0), "apk-tools", "2.14.4-r1", "2.14.13-r0", Classification.UNKNOWN, "x86_64");
        assertUpdate(updates.get(1), "ca-certificates-bundle", "20260413-r0", "20261020-r0", Classification.UNKNOWN,
                "x86_64");
        assertUpdate(updates.get(2), "lua5.4-libs", "5.4.6-r1", "5.4.7-r0", Classification.UNKNOWN, "x86_64");
    }

    @Test
    void testParsePacman() {
        List<String> lines = List.of("archlinux-keyring 20260909-1 -> 20261204-1", "audit 4.2.1-1 -> 4.2.2-1",
                "linux 6.17.9.arch1-1 -> 6.17.10.arch1-1 [ignored]");
        List<ApplicationInfo> installed = List.of(app("archlinux-keyring", "20260909-1", "any"),
                app("audit", "4.2.1-1", "x86_64"));

        List<SoftwareUpdate> updates = LinuxAvailableUpdates.parsePacman(lines, installed);

        assertThat(updates, hasSize(3));
        assertUpdate(updates.get(0), "archlinux-keyring", "20260909-1", "20261204-1", Classification.UNKNOWN, "any");
        assertUpdate(updates.get(1), "audit", "4.2.1-1", "4.2.2-1", Classification.UNKNOWN, "x86_64");
        assertUpdate(updates.get(2), "linux", "6.17.9.arch1-1", "6.17.10.arch1-1", Classification.UNKNOWN, "unknown");
    }

    @Test
    void testParseEmptyOutput() {
        List<String> none = Collections.emptyList();
        assertThat(LinuxAvailableUpdates.parseApt(none), is(empty()));
        assertThat(LinuxAvailableUpdates.parseDnf(none, none, Collections.emptyList()), is(empty()));
        assertThat(LinuxAvailableUpdates.parseZypper(none), is(empty()));
        assertThat(LinuxAvailableUpdates.parseApk(none), is(empty()));
        assertThat(LinuxAvailableUpdates.parsePacman(none, Collections.emptyList()), is(empty()));
    }

    private static void touch(Path file, long millis) throws IOException {
        Files.createDirectories(file.getParent());
        if (!Files.exists(file)) {
            Files.createFile(file);
        }
        Files.setLastModifiedTime(file, FileTime.fromMillis(millis));
    }

    @Test
    void testAptLastCheckedPrefersLaterOfStampAndLists(@TempDir Path dir) throws IOException {
        Path lists = dir.resolve("lists");
        Files.createDirectories(lists);
        Files.setLastModifiedTime(lists, FileTime.fromMillis(1_000_000L));
        Path stamp = dir.resolve("update-success-stamp");

        assertThat(LinuxAvailableUpdates.aptLastChecked(lists.toString(), stamp.toString()), is(1_000_000L));
        touch(stamp, 5_000_000L);
        assertThat(LinuxAvailableUpdates.aptLastChecked(lists.toString(), stamp.toString()), is(5_000_000L));
        Files.setLastModifiedTime(lists, FileTime.fromMillis(7_000_000L));
        assertThat(LinuxAvailableUpdates.aptLastChecked(lists.toString(), stamp.toString()), is(7_000_000L));
        assertThat(
                LinuxAvailableUpdates.aptLastChecked(dir.resolve("none").toString(), dir.resolve("nostamp").toString()),
                is(0L));
    }

    @Test
    void testDnfLastCheckedReadsPrimaryMetadata(@TempDir Path dir) throws IOException {
        Path cache = dir.resolve("libdnf5");
        touch(cache.resolve("updates-1234/repodata/abc-primary.xml.zck"), 3_000_000L);
        touch(cache.resolve("updates-1234/repodata/repomd.xml"), 9_000_000L);
        touch(cache.resolve("baseos-5678/repodata/def-primary.xml.gz"), 4_000_000L);
        touch(cache.resolve("baseos.solv"), 8_000_000L);

        assertThat(LinuxAvailableUpdates.dnfLastChecked(cache.toString()), is(4_000_000L));
        assertThat(LinuxAvailableUpdates.dnfLastChecked(dir.resolve("none").toString()), is(0L));
    }

    @Test
    void testZypperApkPacmanLastChecked(@TempDir Path dir) throws IOException {
        Path raw = dir.resolve("raw");
        touch(raw.resolve("repo-oss/repodata/repomd.xml"), 2_000_000L);
        touch(raw.resolve("repo-update/repodata/repomd.xml"), 6_000_000L);
        assertThat(LinuxAvailableUpdates.zypperLastChecked(raw.toString()), is(6_000_000L));

        Path apk = dir.resolve("apk");
        touch(apk.resolve("APKINDEX.e0297a25.tar.gz"), 7_000_000L);
        touch(apk.resolve("APKINDEX.f86367c4.tar.gz"), 7_500_000L);
        touch(apk.resolve("installed.apk"), 9_000_000L);
        assertThat(LinuxAvailableUpdates.apkLastChecked(apk.toString()), is(7_500_000L));

        Path sync = dir.resolve("sync");
        for (String name : Arrays.asList("core.db", "extra.db")) {
            touch(sync.resolve(name), "core.db".equals(name) ? 1_500_000L : 2_500_000L);
        }
        touch(sync.resolve("extra.db.sig"), 9_000_000L);
        assertThat(LinuxAvailableUpdates.pacmanLastChecked(sync.toString()), is(2_500_000L));
    }
}
