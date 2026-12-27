# Published consumer verification

Run from the repository root with Java 21, Maven on PATH, and access to Maven
Central. These fixtures resolve only the published matrix-csv artifact, without
consumer-side version overrides. They exercise Gradle module metadata, Gradle
POM-only resolution, and Maven's transitive compile/runtime trees.
Update the version expectations alongside intentional dependency changes.

The script creates a fresh publication and Maven cache for each run. CI runs the
same script for CSV and dependency/build changes:

```sh
bash matrix-csv/src/test/consumer/verify.sh
```

The script passes all required properties automatically. For manual invocations,
`matrix.csv.consumer.repo` is the required absolute path of the isolated
publication repository (no default). The publication task writes its actual
artifact version to `consumer-version.txt` in that repository. `consumerVersion`
is the required artifact version (no default), passed as a Gradle project property
or Maven system property; the example reads it from that file so version bumps
require no fixture edits. `pomOnly` selects POM-only metadata when
present (default: Gradle module metadata). `consumerRepository` is the required
file URL of the same repository for Maven. `consumerRepoPath` is its required
absolute filesystem path. Always run `validate dependency:tree` so Maven checks
that the local POM and JAR exist before resolving dependencies. The script also
compares Maven’s resolved POM and JAR with the local publication. Gradle uses
exclusive content for `se.alipsa.matrix`, preventing fallback to Central. `mavenRuntimeTree` and `mavenCompileTree` are the required paths to
Maven's generated runtime and compile trees when running `verifyMavenVersions`
(no defaults).
The temporary Maven local repository isolates downloaded and published artifacts
from the user's Maven cache. Maven's dependency plugin resolves artifacts and produces the trees;
its own dependencies do not form part of the consumer's runtime expectations.

Expected selections (no consumer-side overrides):

| Mode / classpath | Commons CSV | Commons IO | Commons Codec |
|------------------|-------------|------------|---------------|
| Gradle metadata compile | 1.14.1 | 2.20.0 | 1.19.0 |
| Gradle metadata runtime | 1.14.1 | 2.22.0 | 1.23.0 |
| Gradle POM-only compile | 1.14.1 | 2.20.0 | 1.19.0 |
| Gradle POM-only runtime | 1.14.1 | 2.22.0 | 1.23.0 |
| Maven compile / runtime | 1.14.1 | 2.22.0 | 1.23.0 |

Maven assigns all three dependencies compile scope after mediation. Gradle
compile classpaths retain Commons CSV's transitive versions because Matrix's
IO implementation and Codec runtime dependencies upgrade only the runtime
variant. This difference is intentional; CSV exposes no Codec types.
The consumer does not add matrix-core or Groovy because it checks published
dependency resolution only; running CSV operations requires those dependencies.
