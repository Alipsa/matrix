[![Maven Central](https://maven-badges.sml.io/maven-central/se.alipsa.matrix/matrix-datasets/badge.svg)](https://maven-badges.sml.io/maven-central/se.alipsa.matrix/matrix-datasets)
[![javadoc](https://javadoc.io/badge2/se.alipsa.matrix/matrix-datasets/javadoc.svg)](https://javadoc.io/doc/se.alipsa.matrix/matrix-datasets)
# Matrix Datasets
Common, public domain and oss datasets in Matrix format for Groovy applications running on JDK 21 or later.

Includes mtcars, iris, PlantGrowth, ToothGrowth, USArrests, diamonds, mpg, and map data

## Setup
Gradle:
```groovy
implementation 'org.apache.groovy:groovy:6.0.2'
implementation 'org.apache.groovy:groovy-ginq:6.0.2'
implementation 'se.alipsa.matrix:matrix-core:3.9.0'
implementation 'se.alipsa.matrix:matrix-datasets:2.2.1'
```
Maven:
```xml
<dependencies>
  <dependency>
      <groupId>org.apache.groovy</groupId>
      <artifactId>groovy</artifactId>
      <version>6.0.2</version>
  </dependency>
  <dependency>
      <groupId>org.apache.groovy</groupId>
      <artifactId>groovy-ginq</artifactId>
      <version>6.0.2</version>
  </dependency>
  <dependency>
      <groupId>se.alipsa.matrix</groupId>
      <artifactId>matrix-core</artifactId>
      <version>3.9.0</version>
  </dependency>
  <dependency>
      <groupId>se.alipsa.matrix</groupId>
      <artifactId>matrix-datasets</artifactId>
      <version>2.2.1</version>
  </dependency>
</dependencies>
```

### Unreleased 3.0.0 development setup

The examples above use released artifacts: datasets **2.2.1**, core **3.9.0**,
and Groovy/GINQ **6.0.2** have been verified together by `verifyReleasedConsumer`.
Version 3.0.0 is not a released Central artifact. Its URL preservation features
require **matrix-core 4.0.0** or later and **Groovy 6**. During development use the
updated **4.0.0-SNAPSHOT** core; an older snapshot without the parser capability
is rejected too. Core 3.x silently ignores `trim: false`, so the capability guard
rejects it before source retrieval. Runtime linkage errors retain their original
diagnostic rather than being relabelled as a version mismatch.

To try this checkout with JDK 21, publish all local runtime components first:

```sh
./gradlew :matrix-groovy-ext:publishToMavenLocal :matrix-core:publishToMavenLocal :matrix-datasets:publishToMavenLocal
```

Then use a separate consumer build:

```groovy
repositories {
  mavenLocal()
  mavenCentral()
}
dependencies {
  implementation 'org.apache.groovy:groovy:6.0.2'
  implementation 'org.apache.groovy:groovy-ginq:6.0.2'
  implementation 'se.alipsa.matrix:matrix-core:4.0.0-SNAPSHOT'
  implementation 'se.alipsa.matrix:matrix-datasets:3.0.0-SNAPSHOT'
}
```

Maven automatically checks its local repository. For the snapshot consumer,
use the same Groovy dependencies as the released Maven example and change core
to `4.0.0-SNAPSHOT` and datasets to `3.0.0-SNAPSHOT` after the publication command.
Core, Groovy and GINQ remain explicitly supplied dependencies for BOM/version
flexibility. jsoup and core's matrix-groovy-ext runtime dependency are transitive.

## Usage:
```groovy
import se.alipsa.matrix.datasets.*
import se.alipsa.matrix.core.*

Matrix iris = Dataset.iris()
Matrix speciesMeans = Stat.meanBy(iris, 'Sepal Length', 'Species')
println speciesMeans.content()
```
| Species         | Sepal Length |
|-----------------|--------------|
| Iris-versicolor | 5.936        |
| Iris-virginica	 | 6.588        |
| Iris-setosa	    | 5.006        |

## Datasets included
The following datasets are included in the matrix-datasets module through the Dataset class:

| Dataset     | Description                                                                                                           | Method                              |
|-------------|-----------------------------------------------------------------------------------------------------------------------|-------------------------------------|
| airquality  | Daily air quality measurements in New York, 1973-1974. 153 obs of 6 vars.                                             | Dataset.airquality()                |
| cars        | The data give the speed of cars and the distances taken to stop. 50 obs of 2 vars                                     | Dataset.cars()                      |
| mtcars      | Motor Trend Car Road Tests. 32 obs of 12 vars (model + 11 numeric).                                                    | Dataset.mtcars()                    |
| diamonds    | Prices of over 50,000 round cut diamonds. 53940 obs of 10 vars.                                                       | Dataset.diamonds()                  |
| iris        | Measurements of iris flowers. 150 obs of 5 vars.                                                                      | Dataset.iris()                      |
| PlantGrowth | Results from an experiment on the effect of different treatments on plant growth. 30 obs of 3 vars.                   | Dataset.plantGrowth()               |
| ToothGrowth | The effect of vitamin C on tooth growth in guinea pigs. 60 obs of 4 vars.                                             | Dataset.toothGrowth()               |
| USArrests   | Statistics on arrests per 100,000 residents for assault, murder, and rape in each of the 50 US states in 1973         | Dataset.usArrests()                 |
| mpg         | The mpg (miles per gallon) dataset includes information about the fuel economy of popular car models in 1999 and 2008 | Dataset.mpg()                       |
| mapdata     | Geographical data in 6 variables for various regions                                                                  | mapData(datasetName, region, exact) |

### Discoverability helpers
Use these when you want to list or load datasets by name, e.g. in a REPL or scripting context:

```groovy
// List all built-in dataset names (sorted)
List<String> names = Dataset.names()

// Load a dataset by name (case-insensitive)
Matrix iris = Dataset.load('iris')

// List valid map dataset names
List<String> mapNames = Dataset.mapNames()

// List distinct region values for a map dataset
List<String> regions = Dataset.mapRegions('world')
```

`Dataset.describe(String name)` returns a human-readable description for any dataset name.

### Loading a URL (3.0.0)

This complete local example needs no network after dependency resolution:

```groovy
import se.alipsa.matrix.core.Matrix
import se.alipsa.matrix.datasets.Dataset
import java.nio.charset.StandardCharsets
import java.nio.file.Files

// Quote tokens default to disabled; opt into double-quote parsing for multiline CSV.
def file = Files.createTempFile('names-', '.csv')
try {
  Files.writeString(file, '" name ",note\r\n" Alice ","first\r\nsecond"\r\n')
  Matrix data = Dataset.fromUrl(file.toUri().toString(), ',', '"')
  assert data.columnNames() == [' name ', 'note']
  assert data[0, ' name '] == ' Alice '
  assert data[0, 'note'] == 'first\r\nsecond'

  Files.write(file, 'name\nZürich\n'.getBytes(StandardCharsets.ISO_8859_1))
  Matrix latin1 = Dataset.fromUrl(file.toUri().toString(), ',', '', StandardCharsets.ISO_8859_1)
  assert latin1[0, 'name'] == 'Zürich'
} finally {
  Files.delete(file)
}
```

| Parameter | Default | Contract |
|-----------|---------|----------|
| `url` | Required | Encoded absolute URL. Raw spaces/control characters and HTTP hostnames containing underscores are rejected before I/O; HttpClient requires a valid server host. Use `Path.toUri()` for files; preserve existing percent escapes in HTTP paths/queries. |
| `delimiter` | `','` | Nonempty String token without CR/LF. Multi-character tokens are supported. |
| `stringQuote` | `''` | Null/empty disables quoting. Nonempty tokens cannot contain CR/LF or contain/be contained in the delimiter. Use `'"'` for quoted multiline CSV. |
| `charset` (four-argument overload) | No default; non-null | Overrides HTTP Content-Type. Other overloads honor a supported response charset, falling back to UTF-8. Non-HTTP sources use UTF-8 unless overridden. |

Downloaded headers and values retain whitespace inside **and outside** quotes;
`a, "b"` reads as `['a', ' b']`. All columns are String. Trimmed `NA`, `NULL`,
and `null` tokens still become null, including quoted/padded tokens; quoted
empty strings remain empty. A header-only source returns zero rows with headers.
The name comes from the decoded final URL path segment, without extension,
query, or fragment. Hash-prefixed rows remain data.

CRLF record endings are removed without leaving CR in the final column, while
CRLF inside quoted cells survives. With the default LF row delimiter, a lone
CR at EOF remains data: `a,b\n1,2\r` ends with `'2\r'`. This differs from
matrix-csv/Commons CSV's automatic CR record detection, which yields `'2'`.
Automatic CR-only record detection is not provided by this core-backed path.
Malformed quoted input follows core's documented warning/recovery policy; this
is not a promise of strict malformed-CSV rejection.

`Dataset.fromUrl` accepts a URL String, not a caller-owned stream. It closes
streams/readers it opens on success and failure. HTTP has a 15-second connect
timeout and a 120-second deadline for headers **and body**. Other URLConnection
protocols use connect/read timeouts, not a guaranteed whole-response deadline.

A UTF-8 BOM is a known limitation: it is not stripped and becomes part of the
first header, such as `\uFEFFPackage`. A body containing only `\uFEFF` is not blank;
it produces a zero-row matrix with that single header. No BOM-removal feature is
implied by response charset decoding.

### The Rdatasets

Matrix-datasets provides access to the [R datasets repository](https://vincentarelbundock.github.io/Rdatasets/).
The index and its CSV/Doc entries are restricted to HTTP/HTTPS; file, jar, FTP,
and other schemes are rejected as invalid upstream URLs before retrieval.
Caller-supplied `Dataset.fromUrl` file URLs remain supported.
The index is loaded on first use and cached. `Rdatasets.overview()` returns an
independent copy; `Rdatasets.refresh()` clears the cache for the next call.

```groovy
import se.alipsa.matrix.core.Matrix
import se.alipsa.matrix.datasets.Rdatasets

Matrix matches = Rdatasets.search('iris')
Matrix iris = Rdatasets.fetchData('datasets/iris')
String html = Rdatasets.fetchInfo('AER', 'BankWages')
String text = Rdatasets.fetchInfo('AER', 'BankWages', true)
```

`search(text)` matches Item or Title case-insensitively. A null field contributes
no match; an empty result retains the overview's complete column names and types.
Returned search results and overviews are independent of the cache. `fetchData`
also accepts `(packageName, itemName)`. Names/search text must be nonblank;
`fetchInfo` defaults to raw HTML, and `toPlainText=true` uses jsoup to decode
entities and remove markup. Downloaded CSV preserves whitespace, quoted logical
records and String columns; use `Matrix.convert()` for explicit type conversion.
It uses double quotes, comma fields, and the same null-token/CRLF/BOM policies
as the URL loader above.

### Remote failure contract (3.0.0)

| Failure | Dataset URL loading | Rdatasets |
|---------|---------------------|-----------|
| Invalid caller arguments/encoded URL | `IllegalArgumentException`, before probe or I/O | Invalid names/search text: `IllegalArgumentException`. Missing dataset: `IllegalArgumentException("Dataset not found: package/item")`. |
| Core probe value mismatch | `IllegalStateException` requiring core 4.0.0 preservation support | Same; probe runs before index/resource retrieval, outside parse-failure catches. Exceptions/errors thrown by the probe pass through unchanged. |
| Transport/non-200, timeout, empty/whitespace-only body | `IOException`; timeout/file-not-found subtypes retained | Index errors wrap the IOException in `UncheckedIOException`; selected-resource errors are IOException. |
| CSV parse failure actually raised by core | `IOException` with a diagnostic cause | Index wraps in `UncheckedIOException`; selected CSV parsing is IOException, distinct from missing-dataset errors. |
| Null/blank/malformed or non-HTTP(S) CSV/Doc URL from index | Not applicable | `IOException` identifying package/item and `field=CSV` or `field=Doc`; no attempted retrieval of the invalid URL. |

Existing URL/Rdatasets signatures keep their unchecked Groovy exception behavior;
Java callers can catch `Exception`. The **new four-argument** URL overload
explicitly declares `throws IOException`. Empty sources and parse failures that
previously escaped from Dataset URL loading as IllegalArgumentException now
follow the I/O contract above.

Module-owned diagnostics show only the URL scheme and host/port, omitting path,
userinfo, query and fragment (paths may contain API keys). Every selected
Rdatasets transport, timeout, blank-body or parse failure also identifies the
package/item and CSV/Doc field. Cold-cache index errors identify index retrieval.
Callers matching full-URL message text must update. Unsafe retained exception
messages and suppressed/cyclic chains are copied into bounded diagnostic causes
that retain class names and stack context without the raw source text. Safe
transport and parse causes retain their original messages and identity; known
source components, including native local-file paths, are still redacted. Checks
cover exception messages, localized messages, and rendered text after removing
the standard exception class prefix, throughout cause and suppressed-exception
chains. Package names in that prefix do not count as private source fragments.
A wrapper message copied verbatim from its cause's rendered text is assessed at
the cause level; custom localized or rendered text is still checked separately. Raw and decoded
path segments and query values of at least four characters are also matched.
Shorter standalone fragments are ignored to limit false matches; complete URL
components are checked regardless of length. This protects URL/source
diagnostics, not arbitrary dataset-cell secrets or all third-party logs.

### Verification

```sh
./gradlew :matrix-datasets:test
./gradlew :matrix-datasets:testNonUtf8DefaultEncoding
# These isolated consumers resolve Central artifacts and are deliberately opt-in:
./gradlew :matrix-datasets:verifyCoreCompatibility
./gradlew :matrix-datasets:verifyReleasedConsumer
```

Consumer checks use Java 21 and explicitly resolved Groovy/GINQ artifacts. The
local-build checks follow catalog `v_groovy` (currently 6.0.2); the released
consumer remains pinned to 6.0.2. They print complete classpaths, and do not run as dependencies of `test`, `check`, or `build`.
They require Central access unless all pinned artifacts are cached. The core
check runs the real production probe with core 3.9.0/ext 0.4.0 (expected rejection)
and local core 4.0.0-SNAPSHOT/ext 0.5.0-SNAPSHOT (expected exact preservation),
including jsoup 1.24.1 and the full Groovy/GINQ runtime closure. The released
check uses datasets 2.2.1/core 3.9.0/ext 0.4.0/jsoup 1.23.2 and tests bundled data
and offline Rdatasets validation without modifying private fields. The encoding
check runs in its own ISO-8859-1-default JVM and is included in `check`.

# Release version compatibility matrix

| Matrix datasets | Matrix core | Groovy / GINQ |
|-----------------|-------------|---------------|
| 2.2.0 | 3.7.0–3.7.1 | See that release's dependency setup |
| 2.2.1 | 3.9.0 | 6.0.2 verified; released artifacts were built with 5.1.2 |
| 3.0.0 (unreleased) | 4.0.0 minimum; updated 4.0.0-SNAPSHOT for development | 6.0.2; Groovy 6 required |
