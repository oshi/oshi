/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.software.common.os.unix.netbsd;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.jspecify.annotations.Nullable;

import oshi.annotation.concurrent.ThreadSafe;
import oshi.software.common.UpdateQueries;
import oshi.software.os.ApplicationInfo;
import oshi.software.os.AvailableUpdates;
import oshi.software.os.SoftwareUpdate;
import oshi.software.os.SoftwareUpdate.Classification;
import oshi.util.ExecutingCommand;
import oshi.util.ParseUtil;

/**
 * Reads the updates available from pkgin, the binary package manager most NetBSD systems use over pkgsrc's package
 * tools, from the package summaries it last fetched. pkgin itself is not run, since it refreshes its catalogs when it
 * starts if its repository list has changed; its database is read instead, with {@code sqlite3}, which is in the base
 * system, in read-only mode. Without pkgin there is no offline record of newer packages, and no updates are reported.
 */
@ThreadSafe
public final class NetBsdAvailableUpdates {

    /** pkgin's database, holding the installed and the available packages. */
    private static final String PKGIN_DB = "/var/db/pkgin/pkgin.db";

    /** A line of {@code pkg_admin audit-pkg}: {@code Package name-version has a ... vulnerability, see ...}. */
    private static final Pattern VULNERABLE = Pattern.compile("^Package (\\S+) has ");

    private NetBsdAvailableUpdates() {
    }

    /**
     * Queries the available updates from pkgin's database.
     *
     * @param pkgDb         the package database directory, which holds the vulnerability list
     * @param installedApps supplies the installed applications, whose versions the available ones are compared with
     * @return the available updates, or {@link AvailableUpdates#NONE} if pkgin is not installed or could not be queried
     */
    public static AvailableUpdates queryAvailableUpdates(String pkgDb, Supplier<List<ApplicationInfo>> installedApps) {
        if (!new File(PKGIN_DB).exists()) {
            return AvailableUpdates.NONE;
        }
        long lastChecked = pkginLastChecked(sqlite("SELECT MAX(REPO_MTIME) FROM REPOS;"));
        List<String> available = sqlite("SELECT PKGNAME, PKGVERS, REPOSITORY FROM REMOTE_PKG;");
        if (available == null) {
            return AvailableUpdates.NONE;
        }
        List<SoftwareUpdate> updates = newer(installedApps.get(), available);
        if (!new File(pkgDb, "pkg-vulnerabilities").exists()) {
            return new AvailableUpdates(lastChecked, updates);
        }
        // pkg_admin audit-pkg checks any package named, installed or not
        return new AvailableUpdates(lastChecked,
                UpdateQueries.classifyByAudit(updates, new String[] { "pkg_admin", "audit-pkg" }, line -> {
                    Matcher m = VULNERABLE.matcher(line);
                    return m.find() ? m.group(1) : null;
                }));
    }

    private static @Nullable List<String> sqlite(String query) {
        // -init /dev/null keeps a ~/.sqliterc from changing the output format
        return ExecutingCommand.runNativeIfSucceeded(
                new String[] { "sqlite3", "-init", "/dev/null", "-readonly", PKGIN_DB, query }, 0);
    }

    /**
     * Finds the installed packages that have a newer version available, as pkgin's {@code -l '<'} does, taking the
     * newest when more than one repository offers a package.
     *
     * @param installedApps the installed applications
     * @param available     the available packages, as {@code name|version|repository} lines from pkgin's database
     * @return the updates, with an unknown classification, in the order of the installed applications
     */
    static List<SoftwareUpdate> newer(List<ApplicationInfo> installedApps, List<String> available) {
        Map<String, String[]> newest = new HashMap<>();
        for (String line : available) {
            String[] fields = line.split("\\|", 3);
            if (fields.length == 3 && !fields[0].isEmpty() && !fields[1].isEmpty()) {
                String[] known = newest.get(fields[0]);
                if (known == null || compareVersions(known[1], fields[1]) < 0) {
                    newest.put(fields[0], fields);
                }
            }
        }
        List<SoftwareUpdate> updates = new ArrayList<>();
        for (ApplicationInfo app : installedApps) {
            String[] candidate = newest.get(app.getName());
            if (candidate != null && compareVersions(app.getVersion(), candidate[1]) < 0) {
                // The installed applications record no architecture, so the update records none either
                updates.add(UpdateQueries.update(app.getName(), app.getVersion(), candidate[1], Classification.UNKNOWN,
                        null, candidate[2].isEmpty() ? null : candidate[2]));
            }
        }
        return updates;
    }

    /**
     * Compares two pkgsrc versions as {@code pkg_install}'s {@code dewey.c} does. Each version becomes a list of
     * numbers: a run of digits is its value, {@code alpha}, {@code beta}, {@code pre} and {@code rc} are -3, -2, -1 and
     * -1, {@code pl}, {@code .} and {@code _} are 0, and any other letter is 0 then its place in the alphabet. The
     * lists are compared number by number, the shorter padded with zeros, and then the {@code nb} revisions.
     *
     * @param a a version
     * @param b another version
     * @return a negative number, zero or a positive number as {@code a} is older than, the same as or newer than
     *         {@code b}
     */
    static int compareVersions(String a, String b) {
        long[] va = dewey(a);
        long[] vb = dewey(b);
        // The last element of each holds the nb revision, compared only when all else is equal
        int n = Math.max(va.length, vb.length) - 1;
        for (int i = 0; i < n; i++) {
            long x = i < va.length - 1 ? va[i] : 0L;
            long y = i < vb.length - 1 ? vb[i] : 0L;
            if (x != y) {
                return Long.compare(x, y);
            }
        }
        return Long.compare(va[va.length - 1], vb[vb.length - 1]);
    }

    private static long[] dewey(String version) {
        String s = version.toLowerCase(Locale.ROOT);
        List<Long> parts = new ArrayList<>();
        long nb = 0L;
        int i = 0;
        while (i < s.length()) {
            char c = s.charAt(i);
            if (c >= '0' && c <= '9') {
                long n = 0L;
                for (; i < s.length() && s.charAt(i) >= '0' && s.charAt(i) <= '9'; i++) {
                    n = n * 10 + (s.charAt(i) - '0');
                }
                parts.add(n);
            } else if (s.startsWith("alpha", i)) {
                parts.add(-3L);
                i += 5;
            } else if (s.startsWith("beta", i)) {
                parts.add(-2L);
                i += 4;
            } else if (s.startsWith("pre", i)) {
                parts.add(-1L);
                i += 3;
            } else if (s.startsWith("rc", i) || s.startsWith("pl", i)) {
                parts.add(s.charAt(i) == 'r' ? -1L : 0L);
                i += 2;
            } else if (c == '.' || c == '_') {
                parts.add(0L);
                i++;
            } else if (s.startsWith("nb", i)) {
                nb = 0L;
                for (i += 2; i < s.length() && s.charAt(i) >= '0' && s.charAt(i) <= '9'; i++) {
                    nb = nb * 10 + (s.charAt(i) - '0');
                }
            } else if (c >= 'a' && c <= 'z') {
                parts.add(0L);
                parts.add((long) (c - 'a' + 1));
                i++;
            } else {
                i++;
            }
        }
        long[] out = new long[parts.size() + 1];
        for (int j = 0; j < parts.size(); j++) {
            out[j] = parts.get(j);
        }
        out[parts.size()] = nb;
        return out;
    }

    /**
     * Gets when a repository's package summary last changed, from the modification time pkgin records for each
     * repository's summary. pkgin records it only when a refresh brings a changed summary, so this may be earlier than
     * the last check but is never later.
     *
     * @param output the output of the {@code sqlite3} query of pkgin's database, or {@code null} if it failed
     * @return the time in milliseconds since the epoch, or 0 if unknown
     */
    static long pkginLastChecked(@Nullable List<String> output) {
        return output == null || output.isEmpty() ? 0L : ParseUtil.parseLongOrDefault(output.get(0).trim(), 0L) * 1000L;
    }
}
