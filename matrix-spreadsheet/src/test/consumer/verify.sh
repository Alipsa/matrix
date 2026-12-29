#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../../../.."
consumer_dir=$(mktemp -d)
trap 'rm -rf "$consumer_dir"' EXIT
consumer_dir=$(cd "$consumer_dir" && pwd -P)

# Publish the modules this artifact is built against into an isolated repository.
./gradlew :matrix-spreadsheet:publishMavenPublicationToConsumerCheckRepository \
  :matrix-core:publishMavenPublicationToConsumerCheckRepository \
  :matrix-groovy-ext:publishMavenPublicationToConsumerCheckRepository \
  -I matrix-spreadsheet/src/test/consumer/publish.init.gradle \
  -Dmatrix.spreadsheet.consumer.repo="$consumer_dir/repository" \
  --no-configuration-cache
consumer_version=$(cat "$consumer_dir/repository/consumer-version.txt")
core_version=$(cd matrix-core && grep -m1 "^version" build.gradle | sed -E "s/.*'([^']+)'.*/\\1/")

# Gradle metadata resolution
./gradlew -p matrix-spreadsheet/src/test/consumer verifyVersions smokeTest \
  -Dmatrix.spreadsheet.consumer.repo="$consumer_dir/repository" \
  -PconsumerVersion="$consumer_version" -PcoreVersion="$core_version" \
  --no-configuration-cache --refresh-dependencies

# POM-only resolution (Maven-style metadata)
./gradlew -p matrix-spreadsheet/src/test/consumer verifyVersions smokeTest -PpomOnly \
  -Dmatrix.spreadsheet.consumer.repo="$consumer_dir/repository" \
  -PconsumerVersion="$consumer_version" -PcoreVersion="$core_version" \
  --no-configuration-cache --refresh-dependencies

# Plain Maven resolution against the published POM
mvn -f matrix-spreadsheet/src/test/consumer/pom.xml \
  -DconsumerRepoPath="$consumer_dir/repository" \
  -DconsumerRepository="file://$consumer_dir/repository" \
  -DconsumerVersion="$consumer_version" -DcoreVersion="$core_version" \
  -Dmaven.repo.local="$consumer_dir/m2" \
  -B -ntp validate dependency:resolve dependency:tree -Dscope=runtime \
  -DoutputFile="$consumer_dir/maven-runtime-tree.txt"
./gradlew -p matrix-spreadsheet/src/test/consumer verifyMavenVersions \
  -PmavenRuntimeTree="$consumer_dir/maven-runtime-tree.txt" \
  -PconsumerVersion="$consumer_version" -PcoreVersion="$core_version" \
  -Dmatrix.spreadsheet.consumer.repo="$consumer_dir/repository" \
  --no-configuration-cache

# Verify Maven used exactly the publication that this run produced.
for extension in pom jar; do
  artifact="se/alipsa/matrix/matrix-spreadsheet/$consumer_version/matrix-spreadsheet-$consumer_version.$extension"
  cmp "$consumer_dir/repository/$artifact" "$consumer_dir/m2/$artifact"
done
