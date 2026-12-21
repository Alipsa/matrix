# Published consumer verification

Run from the repository root with Java 21, Maven on PATH, and access to Maven
Central. These fixtures resolve only the published matrix-avro artifact, without
consumer-side version overrides. They exercise Gradle module metadata, Gradle
POM-only resolution, and Maven's transitive runtime tree. No logging provider is
expected. Update the version expectations alongside intentional dependency changes.

Use a new temporary directory for each run to avoid cached snapshot artifacts:

```sh
avro_consumer_dir=$(mktemp -d)
./gradlew :matrix-avro:publishMavenPublicationToConsumerCheckRepository \
  -I matrix-avro/src/test/consumer/publish.init.gradle \
  -Dmatrix.avro.consumer.repo="$avro_consumer_dir/repository" \
  --no-configuration-cache
avro_consumer_version=$(cat "$avro_consumer_dir/repository/consumer-version.txt")
./gradlew -p matrix-avro/src/test/consumer verifyVersions \
  -Dmatrix.avro.consumer.repo="$avro_consumer_dir/repository" \
  -PconsumerVersion="$avro_consumer_version" \
  --no-configuration-cache --refresh-dependencies
./gradlew -p matrix-avro/src/test/consumer verifyVersions -PpomOnly \
  -Dmatrix.avro.consumer.repo="$avro_consumer_dir/repository" \
  -PconsumerVersion="$avro_consumer_version" \
  --no-configuration-cache --refresh-dependencies
mvn -f matrix-avro/src/test/consumer/pom.xml \
  -DconsumerRepository="file://$avro_consumer_dir/repository" \
  -DconsumerVersion="$avro_consumer_version" \
  -Dmaven.repo.local="$avro_consumer_dir/m2" \
  -B -ntp dependency:tree -Dscope=runtime \
  -DoutputFile="$avro_consumer_dir/maven-tree.txt"
./gradlew -p matrix-avro/src/test/consumer verifyMavenVersions \
  -PmavenTree="$avro_consumer_dir/maven-tree.txt" \
  -PconsumerVersion="$avro_consumer_version" \
  -Dmatrix.avro.consumer.repo="$avro_consumer_dir/repository" \
  --no-configuration-cache
```

`matrix.avro.consumer.repo` is the required absolute path of the isolated
publication repository (no default). The publication task writes its actual
artifact version to `consumer-version.txt` in that repository. `consumerVersion`
is the required artifact version (no default), passed as a Gradle project property
or Maven system property; the example reads it from that file so version bumps
require no fixture edits. `pomOnly` selects POM-only metadata when
present (default: Gradle module metadata). `consumerRepository` is the required
file URL of the same repository for Maven. `mavenTree` is the required path to
Maven's generated runtime dependency tree when running `verifyMavenVersions`.
The temporary Maven local repository isolates downloaded and published artifacts
from the user's Maven cache. Maven's dependency plugin is used only for the tree;
its own dependencies do not form part of the consumer's runtime expectations.
