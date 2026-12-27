#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../../../.."
csv_consumer_dir=$(mktemp -d)
trap 'rm -rf "$csv_consumer_dir"' EXIT
csv_consumer_dir=$(cd "$csv_consumer_dir" && pwd -P)
./gradlew :matrix-csv:publishMavenPublicationToConsumerCheckRepository \
  -I matrix-csv/src/test/consumer/publish.init.gradle \
  -Dmatrix.csv.consumer.repo="$csv_consumer_dir/repository" \
  --no-configuration-cache
csv_consumer_version=$(cat "$csv_consumer_dir/repository/consumer-version.txt")
./gradlew -p matrix-csv/src/test/consumer verifyVersions \
  -Dmatrix.csv.consumer.repo="$csv_consumer_dir/repository" \
  -PconsumerVersion="$csv_consumer_version" \
  --no-configuration-cache --refresh-dependencies
./gradlew -p matrix-csv/src/test/consumer verifyVersions -PpomOnly \
  -Dmatrix.csv.consumer.repo="$csv_consumer_dir/repository" \
  -PconsumerVersion="$csv_consumer_version" \
  --no-configuration-cache --refresh-dependencies
mvn -f matrix-csv/src/test/consumer/pom.xml \
  -DconsumerRepoPath="$csv_consumer_dir/repository" \
  -DconsumerRepository="file://$csv_consumer_dir/repository" \
  -DconsumerVersion="$csv_consumer_version" \
  -Dmaven.repo.local="$csv_consumer_dir/m2" \
  -B -ntp validate dependency:resolve dependency:tree -Dscope=runtime \
  -DoutputFile="$csv_consumer_dir/maven-runtime-tree.txt"
mvn -f matrix-csv/src/test/consumer/pom.xml \
  -DconsumerRepoPath="$csv_consumer_dir/repository" \
  -DconsumerRepository="file://$csv_consumer_dir/repository" \
  -DconsumerVersion="$csv_consumer_version" \
  -Dmaven.repo.local="$csv_consumer_dir/m2" \
  -B -ntp validate dependency:tree -Dscope=compile \
  -DoutputFile="$csv_consumer_dir/maven-compile-tree.txt"
./gradlew -p matrix-csv/src/test/consumer verifyMavenVersions \
  -PmavenRuntimeTree="$csv_consumer_dir/maven-runtime-tree.txt" \
  -PmavenCompileTree="$csv_consumer_dir/maven-compile-tree.txt" \
  -PconsumerVersion="$csv_consumer_version" \
  -Dmatrix.csv.consumer.repo="$csv_consumer_dir/repository" \
  --no-configuration-cache
# Verify Maven used exactly the publication that this run produced.
for extension in pom jar; do
  artifact="se/alipsa/matrix/matrix-csv/$csv_consumer_version/matrix-csv-$csv_consumer_version.$extension"
  cmp "$csv_consumer_dir/repository/$artifact" "$csv_consumer_dir/m2/$artifact"
done
