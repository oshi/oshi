Releasing OSHI
=====================

### Credentials

* Put your [repository credentials in your Maven settings.xml file](https://central.sonatype.org/pages/apache-maven.html#distribution-management-and-authentication) for both snapshot and staging repositories in [pom.xml](pom.xml).
* Put your [gpg certificate credentials in the settings.xml file](https://central.sonatype.org/pages/apache-maven.html#gpg-signed-components)
* The `sonatype-central` server in `settings.xml` is also used by the upload script (see below).

### Snapshots

* Other than during releases, the version number in the pom.xml should end in -SNAPSHOT
* A GitHub Action deploys snapshots for pushes to the master branch. Snapshot releases may also be
manually deployed using `mvn clean deploy`

### Prepare

* Make sure tests pass on all configured CI operating systems. Two of the CI workflows do not run on
  every push, so dispatch them against the release candidate: `gh workflow run cfarm.yaml` (Solaris
  SPARC and s390x run only weekly otherwise) and `gh workflow run vm.yaml` (the emulated
  architectures, weekly otherwise). The VM run takes several hours.
* Manually run tests on any non-CI-covered OS using `mvn clean test`.
* Review [SonarQube](https://sonarcloud.io/dashboard?id=com.github.oshi%3Aoshi-parent) for any bugs.
* Run the javac lint sweep described under [Pre-release bug hunt](#pre-release-bug-hunt) below.
* Dispatch the two weekly scans, so the release is checked against its final code rather than last
  Saturday's: `gh workflow run coverity.yaml` and `gh workflow run ffm-audit.yaml`. Review new
  [Coverity Scan](https://scan.coverity.com/projects/oshi-oshi) defects, and download the artifacts
  of any failed FFM audit job.
* Benchmark the release candidate against the last release, so a performance regression is caught
  before it ships. Run the `Benchmarks (manual)` workflow twice, on the same day so both see the same
  runners: once on the snapshot, and once on the previous release.
    ```sh
    gh workflow run benchmarks.yaml -f version=x.x.x-SNAPSHOT
    gh workflow run benchmarks.yaml -f version=latest
    ```
    * The snapshot is deployed by each push to master that changes code, so check that the timestamped
      jar the `Resolve benchmark jar` job names is newer than the last code merge.
    * Compare each platform's two runs. A benchmark several times slower on the snapshot is a regression
      until shown otherwise; the nested-VM and AIX jobs are noisy, so look there for order-of-magnitude
      changes only. 7.8.1 shipped one: an `ifconfig` launch per interface took AIX `NetworkIF` from
      ~50 µs to ~30 ms.
    * Update the [PERFORMANCE.md](PERFORMANCE.md) tables from the snapshot run if they no longer match.
* For the first release of a calendar year, update the end year in [LICENSE](LICENSE), the `copyright` property in
  [pom.xml](pom.xml), and `oshi-benchmark/src/main/resources/META-INF/BUNDLED-LICENSES.txt`. Spotless maintains only
  the Java file headers.
* Choose an appropriate [version number](https://semver.org/) for the release
    * Proactively change version numbers in the download links on [README.md](README.md).
    * Change the `oshi-demo` version in every alias in [jbang-catalog.json](jbang-catalog.json). The
      aliases name an explicit version rather than `RELEASE` on purpose: jbang caches what `RELEASE`
      resolved to and never resolves it again, so users stayed on whichever release they first ran.
      The catalog itself is re-fetched after 12 hours, and a new version is a new dependency, so an
      explicit version moves every user to the release within half a day. Until the release reaches
      Central, the aliases fail to resolve; that window is short and corrects itself.
    * Copy `README.md` to `src/site/markdown/index.md`, then apply the site transformations below.
      The site is published at `oshi.ooo`, where repo-relative paths do not resolve, so a plain copy
      ships broken links. Re-copy the **whole file** rather than hand-editing the changed lines —
      every drift found so far came from partial syncs.
        * HTML-escape `&`, `<`, and `>` inside markdown link targets — but **not** inside fenced code
          blocks (`git clone ... && cd oshi` must stay unescaped)
        * Rewrite repo-relative links to full `https://github.com/oshi/oshi/blob/master/...` URLs:
          `FAQ.md`, `PERFORMANCE.md`, `UPGRADING.md`, `RELEASING.md`, `.github/CONTRIBUTING.md`,
          `.github/SECURITY.md`, `.github/SUPPORT.md`, `oshi-demo/`, `oshi-metrics/`,
          `oshi-benchmark/`, and `oshi-core/src/test/java/oshi/SystemInfoTest.java` (keep any
          `#anchor` suffix)
        * Rewrite links to docs that are themselves site pages to their sibling `.html`:
          `src/site/markdown/SampleOutput.md` → `SampleOutput.html`, and
          `src/site/resources/Projects.md` → `Projects.html`
        * Verify: `wc -l` should match between the two files, and every line in
          `diff README.md src/site/markdown/index.md` should be explained by one of the
          transformations above
    * Change release dates and in-progress versions in `CHANGELOG.md`
    * Move "Your contribution here" to a new empty "In Progress" section
    * Commit changes as a "x.x release" (no need to push upstream yet)
* Verify the release-profile build before tagging:
    ```sh
    mvn -Prelease clean install
    ```
    * The `attach-javadocs` execution binds `javadoc:jar`, which lives **only in the `release`
      profile** and is therefore not exercised by any routine build. It is stricter than the
      `javadoc:javadoc` report goal used in the normal gate: it fails on unresolved `{@link}`
      references that the report goal tolerates. A missing import for a type referenced only in
      javadoc is the usual culprit, and it will not surface until `release:perform`.
    * **Always `clean` first.** The javadoc goals skip when their output is already present, so a
      re-run without `clean` can report `BUILD SUCCESS` without checking anything.

### Pre-release bug hunt

Error Prone, SonarCloud, and the `oshi.comparison` twin-agreement tests all run on every PR, so
they need no pre-release step. Coverity and the FFM signature audit run weekly and are dispatched
by hand during [Prepare](#prepare). The one bug-hunting signal that is **not** run on any schedule
is javac's own `-Xlint`, and it is worth sweeping once per release.

It is deliberately not wired into the build. `-Xlint:all` expands to a different set of categories on
every JDK, and an unrecognized category is a hard `error: invalid flag` rather than a warning — so it
cannot be suppressed, and a blocking config would break the *oldest* JDK in the matrix rather than
the newest. `restricted` requires JDK 22+, `this-escape` requires 21+, and the cfarm Solaris SPARC
job builds on 17. Run it by hand instead, forking the compiler so javac reads the environment
variable:

```sh
JDK_JAVAC_OPTIONS="-Xlint:all -Xmaxwarns 100000" \
    ./mvnw clean install -DskipTests -Dmaven.compiler.fork=true > /tmp/lint.log 2>&1
grep '^\[WARNING\]' /tmp/lint.log | sed -E 's/.*\[([a-z-]+)\].*/\1/' | sort | uniq -c | sort -rn
```

* **`-Xmaxwarns` is not optional.** javac stops after 100 warnings *per compilation* by default and
  says nothing about it, which hid 48% of the findings (237 reported of 457 real) the first time this
  was surveyed — including both of the only two genuine bugs it found. A per-module count of exactly
  100 is truncation, not a result.
* **`clean` is not optional either**, or incremental compilation recompiles nothing and cheerfully
  reports zero warnings.
* Use a JDK 25+ toolchain, or `oshi-core-ffm`, `oshi-benchmark`, and `oshi-dist` are silently skipped.
  Findings are *not* OS-dependent — javac compiles every platform's sources on every host — so a
  single sweep on any one machine covers all supported platforms.
* **The value is the delta, not the total.** As of 7.9.0 the expected result is 559 findings in
  exactly four categories, all structural and all deliberate:

  | Category | Count | Why it is expected |
  |---|---|---|
  | `restricted` | 308 | FFM downcall and `reinterpret` calls, which are the entire point of `oshi-core-ffm`; the runtime side is declared by the native-access flag |
  | `this-escape` | 168 | Memoized `this::method` suppliers, invoked only after construction, plus abstract accessors whose implementations return stateless singletons |
  | `exports` | 80 | Public `oshi.ffm` methods returning types from non-exported packages, which [AGENTS.md](AGENTS.md) already declares off-limits to dependents |
  | `missing-explicit-ctor` | 3 | The two `SystemInfoTest` report classes. JUnit constructs them reflectively, so a private constructor would break the build, and neither is published; and `ThreadInfoTest`, made `public` so `MacProcessTreeTest` can share its fixtures |

  `exports` grew from 21 in 7.5.0 without any new API leakage. Two changes account for all of it:
  every `@Nullable` in a public `oshi.ffm` signature now reports, because `org.jspecify` is
  deliberately `requires static` rather than `requires transitive`; and test sources compile at
  release 17 on the module path, so JUnit's annotations count as unexported in the three
  `SystemInfoTest` classes. `missing-explicit-ctor` is new for the same module-path reason.

  Anything in a fifth category is new and worth reading. The 7.5.0 sweep surfaced two real defects
  this way — a missing `serialVersionUID` and a raw `List` array — both hidden under the 100-warning
  cap through several earlier passes. The 7.6.0 sweep surfaced an `unchecked` pair on a generic
  varargs method that wanted `@SafeVarargs`. The 7.7.0 sweep found nothing new: `restricted` grew
  with the NetBSD FFM port and the macOS CoreGraphics display calls, and `exports` by one more
  `@Nullable` in a public `oshi.ffm` signature. The 7.7.2 sweep found nothing new either:
  `this-escape` grew with memoized suppliers in new BSD classes, `restricted` by one DragonFly
  downcall, and `exports` fell when a `SystemInfoTest` class changed its JUnit annotations. The 7.8.0 sweep found nothing new:
  `restricted` grew with macOS downcalls and Windows DNS server reads, and `this-escape` with
  memoized suppliers and the pointer constructors of two new JNA structures. The 7.9.0 sweep found
  nothing new: `this-escape` grew by seven memoized suppliers in the Linux, AIX, FreeBSD and Solaris
  classes the performance work touched, in `AbstractOperatingSystem` for available updates, and in a
  JNA `Pdh` structure; `restricted` by one libc binding; and `exports` fell by one, as
  `SystemInfoTest` lost two with its `@EnabledForJreRange` and `PerfDataUtilFFM` gained one. The 7.9.1 sweep found one
  `deprecation`: the JNA Windows boot time read JNA's deprecated `EventLogRecord.getEventId()`,
  which was replaced with `getInstanceId()`, returning the same field. The four categories were unchanged.

### Release

* To perform a full release including the FFM artifact you must have `JAVA_HOME` pointing to JDK 25 or higher.

See [this page](https://central.sonatype.org/pages/apache-maven.html#performing-a-release-deployment-with-the-maven-release-plugin) for a summary of the below steps
* `mvn clean deploy`
    * Do a final snapshot release
    * Note this does **not** activate the `release` profile, so it will not catch the javadoc-jar
      errors described in the Prepare section — run `mvn -Prelease clean install` for those
    * If pom sorting or license headers are rewritten as part of this deployment, commit the changes
* `mvn release:clean`
    * Takes a few seconds
* `mvn release:prepare`
    * Takes a few minutes
    * This will ask for the version being released, removing -SNAPSHOT
    * This will suggest the next version, increment appropriately
* `mvn release:perform`
    * Takes a few minutes
    * This builds the release from the tag in `target/checkout`, creates `central-bundle.zip`, and uploads it to the Central Portal
    * **If the upload fails** (e.g. broken pipe), the bundle is preserved at `target/checkout/target/central-publishing/central-bundle.zip`. Upload it manually:
      ```sh
      ./scripts/upload-to-central.sh
      ```
      This reads credentials from `settings.xml` and uploads with retry/timeout handling. The deployment is created as `USER_MANAGED` for review before publishing.
* Log on to [Central Portal](https://central.sonatype.com/publishing) and publish the validated deployment (if the automatic publish did not succeed).

* Add a title and release notes [to the tag](https://github.com/oshi/oshi/tags) on GitHub and publish the release to make it current.
    * Publishing fires the `Attach dist archive and benchmark jar to GitHub Release` workflow, which
      rebuilds `oshi-dist-x.x.x.zip` and `oshi-benchmark-x.x.x.jar` from the tag and uploads them as
      release assets. **The workflow must
      already be on master before `release:prepare` cuts the tag**, or the checked-out tag will not
      contain it and nothing will fire.
    * If the workflow fails or the tag predates it, re-run it with an explicit tag:
      ```sh
      gh workflow run dist-release.yaml -f tag=oshi-parent-x.x.x
      ```
    * Or upload by hand from the `release:perform` build, which runs in `target/checkout`:
      ```sh
      cp target/checkout/oshi-benchmark/target/benchmarks.jar oshi-benchmark-x.x.x.jar
      gh release upload oshi-parent-x.x.x target/checkout/oshi-dist/target/oshi-dist-x.x.x.zip oshi-benchmark-x.x.x.jar
      ```
    * The rebuilt jars are functionally identical to Central's but not byte-identical: the manifest
      carries a `Build-Time` and no `project.build.outputTimestamp` is set, so checksums differ.
      Central remains authoritative for the individual jars, but starting with 7.6.0 the zip itself
      is no longer published there (see `excludeArtifacts` in the parent pom), so **this release
      asset is its only distribution point** — confirm the upload succeeded before announcing.
    * Publishing also fires the `Site` workflow, which builds the site from the tag and deploys it
      to `gh-pages`. To rebuild a release's site, dispatch it on the tag; to publish SNAPSHOT
      javadocs ahead of a release, dispatch it on master:
      ```sh
      gh workflow run site.yaml --ref oshi-parent-x.x.x
      ```

### After the Release

* Watch for the release on Maven Central. Expect it about 10 minutes after the Portal deployment
  reaches `PUBLISHED`:
    ```sh
    for a in oshi-parent oshi-common oshi-core oshi-core-ffm oshi-metrics oshi-demo; do
        echo "$a: $(curl -s https://repo1.maven.org/maven2/com/github/oshi/$a/maven-metadata.xml | grep -o '<release>[^<]*' | cut -c10-)"
    done
    ```
    * Every artifact should report the new version. `oshi-dist` is not published to Central.
    * The search pages at `central.sonatype.com` can take hours longer to catch up; the metadata
      above is what Maven resolves against.
    * If it has not appeared after 30 minutes, log on to the
      [Central Portal](https://central.sonatype.com/publishing) and check the deployment. One still
      `PUBLISHING` needs only more time. One sitting at `VALIDATED` was not auto-published: publish
      it. A `FAILED` one lists its validation errors: drop it, fix the bundle at
      `target/checkout/target/central-publishing/central-bundle.zip`, and upload it again with
      `./scripts/upload-to-central.sh`.
* Confirm that the three release workflows succeeded. The dist and site workflows take about 6
  minutes; the javadoc.io workflow first waits for the release to reach Maven Central:
    ```sh
    gh run list --workflow dist-release.yaml --limit 1
    gh run list --workflow site.yaml --limit 1
    gh run list --workflow javadoc-io.yaml --limit 1
    ```
    * The release should have `oshi-dist-x.x.x.zip` and `oshi-benchmark-x.x.x.jar` attached:
      `gh release view oshi-parent-x.x.x --json assets --jq '.assets[].name'`
    * The site should show the new version: `curl -sL https://oshi.ooo | grep x.x.x`. The `-L` is
      required, because `oshi.ooo` redirects to `www.oshi.ooo`, and without it the check reads the
      redirect page and never finds the version.
    * If either workflow failed, re-run it as described in the previous section.
* The javadoc.io workflow uploads the release to [javadoc.io](https://javadoc.io/doc/com.github.oshi)
  for `oshi-common`, `oshi-core`, `oshi-core-ffm`, and `oshi-metrics`; the docs appear about 10
  minutes after it finishes. javadoc.io no longer builds a version on first request, so if the
  workflow failed, re-run it from the Actions tab or run `./scripts/update-javadoc-io.sh x.x.x`.

### Ongoing Maintenance

As development progresses, update version in [pom.xml](pom.xml) using -SNAPSHOT appended to the new version using [Semantic Versioning](https://semver.org/) standards:
* Increment major version (x.0) for API-breaking changes or additions
* Increment minor version (x.1) for substantive additions, bugfixes and changes that are backwards compatible
* Increment patch version (x.x.1) for minor bugfixes or changes that are backwards compatible
