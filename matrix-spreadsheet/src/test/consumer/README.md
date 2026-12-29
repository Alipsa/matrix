# Published-consumer verification

Verifies that the locally published `matrix-spreadsheet` artifact resolves its intended
runtime dependency versions through three independent metadata paths, and that a minimal
XLSX/ODS read/write/append flow works in that isolated consumer:

1. normal Gradle module metadata resolution,
2. POM-only metadata resolution (`-PpomOnly`, Maven-style),
3. plain Maven resolution via `pom.xml`.

Run from the repository root (requires JDK 21, Gradle wrapper and `mvn`):

```bash
bash matrix-spreadsheet/src/test/consumer/verify.sh
```

The script publishes `matrix-groovy-ext`, `matrix-core` and `matrix-spreadsheet` into a
temporary isolated repository, then asserts the resolved versions of fastexcel,
fastexcel-reader, stax2-api, commons-codec, commons-io, commons-lang3, aalto-xml and
commons-compress, runs the smoke flow (`smoke.groovy`) in both Gradle resolution modes,
and checks the Maven dependency tree. The published repository, the Maven local cache
and the smoke files live in the temporary directory, which the script removes on exit.
The run also reuses (and writes to) the normal Gradle user home cache and creates
per-project `build/` folders and a `src/test/consumer/.gradle/` state directory in the
source tree (both git-ignored); nothing else is written outside the temporary directory.
