# Release history

## v3.0.0 (unreleased)
- Distinguish invalid HTTP hosts/ports from underscore hostnames, ignoring userinfo when detecting host underscores. Redact meaningful path/query fragments and localized or overridden exception text without treating exception class names as private source fragments, including cause-only wrapper messages.
- Keep Rdatasets index/CSV/Doc retrieval HTTP/HTTPS-only; reject file, jar, FTP and other upstream schemes before opening a source. Caller-selected Dataset.fromUrl file URLs remain supported.
- Reject HTTP hostnames containing underscores (including Docker service names such as `csv_server`), which HttpClient cannot use. Report missing/invalid hosts with specific safe messages rather than the generic encoded-URI message.
- Preserve safe transport causes and their useful messages, while still sanitizing URL/source-bearing paths and bounded unsafe cause trees.
- Make local-build compatibility consumers follow the Groovy catalog version; retain the fixed runtime for released-artifact verification. Mark package-scoped test overrides volatile and explicitly test-only.
- Require matrix-core 4.0.0 CSV preservation support for URL/Rdatasets downloads. An actual local probe rejects older cores before retrieval; probe exceptions/errors retain their original diagnostics.
- Parse downloaded CSV as logical records, preserving padded headers/values, doubled quotes and quoted CRLF. Hash-prefixed rows remain data. A lone CR at EOF remains data; automatic CR-only detection is not added. UTF-8 BOM removal remains unsupported.
- Honor HTTP Content-Type charset (UTF-8 fallback), with UTF-8 for other URLs and a new explicit Charset overload declaring `throws IOException`. Keep null quote equivalent to empty/disabled quoting. Reject raw spaces/control characters in URLs and invalid/overlapping field/quote tokens before I/O.
- **Behavior change:** Dataset.fromUrl empty/whitespace-only sources and actual CSV parse failures now throw IOException instead of IllegalArgumentException. Retain safe parse causes; index retrieval failures wrap I/O errors in UncheckedIOException, selected-resource failures remain IOException, and absent datasets remain IllegalArgumentException.
- Preserve empty search schemas and make Item/Title matching null-safe. Search/overview results do not expose the cached index.
- Treat null/blank/malformed index CSV/Doc URLs as invalid upstream data, with package/item/field context. Include that context on all selected-resource transport, timeout, blank-body and parse errors.
- **Diagnostic change:** omit URL userinfo, path, query and fragment from module messages/logs. Callers matching full-URL messages must update. Bound and sanitize unsafe cause/suppressed chains while retaining diagnostic types/stack context; safe parse causes retain identity.
- Update jsoup 1.23.2 → 1.24.1 and verify local HTML conversion. Add opt-in isolated published/local consumers and a forced non-UTF-8 JVM check. Align released/snapshot installation examples and compatibility requirements.
- Built with Groovy 6.0.2. A Groovy 6 runtime is now required; on Groovy 5 it fails with `IllegalStateException` (when `Matrix` is loaded) or `NoSuchMethodError`.

## v2.2.1, 2026-09-22
- Fix `FileUtil.checkFilePath()` and `FileUtil.getResourceFile()` for resources packaged inside a jar: they now throw the
  documented `FileNotFoundException` (with a message pointing to `getResourceUrl()`) instead of leaking
  `FileSystemNotFoundException` or returning a `File` that does not exist
- Fix `FileUtil.getResourcePath()` corrupting paths that contain `+` (was decoded as a space);
  `getResourcePath()` is now documented to return the jar url's file part (not a file-system path) for resources inside a jar
- Fix `FileUtil.getResourceFile()` resolving the file through `java.net.URI` instead of `new File(url.file)`, so Windows
  paths (`/C:/…`) and paths containing `+` resolve correctly; the `encodingOpt` parameter is retained but no longer needed
- Fix POM project/license/scm URLs (previously pointed at non-existent GitHub paths)
- `Dataset.describe(Matrix)`, `Dataset.describe(String)` and `Dataset.load(String)` throw `IllegalArgumentException`
  instead of `NullPointerException` for null input (matching `mapData(null)`)
- `Dataset.mapDataSet()` throws `FileNotFoundException` instead of `NullPointerException` when the resource does not exist
- `Dataset.mapData()`/`mapDataSet()` trim the region argument, so R-style region names with trailing spaces (e.g. nz `'North.Island '`) match
- `Rdatasets` remote access now has a 15 s connect timeout and a 120 s request timeout covering the full response
  (headers and body) instead of hanging indefinitely on a stalled connection. A timeout, network failure, non-200 response,
  empty response body or unparsable index is reported as `UncheckedIOException` when the dataset index cannot be loaded
  (`overview()`, `search()`, and the first `fetchData`/`fetchInfo` call on a cold cache) and as `IOException` when the
  selected csv or documentation page cannot be fetched
- `Rdatasets.overview()` returns an independent copy of the cached index, so callers can convert/drop columns without corrupting the cache
- `Rdatasets.fetchInfo()` decodes the documentation page using the response charset (UTF-8) instead of the JVM default
- `Rdatasets.fetchData()` / `fetchInfo()` reject blank (not only empty) names up front; the message is now "… cannot be null or blank"
- Fix dataset descriptions: airquality lists Month/Day, mtcars lists model, PlantGrowth/ToothGrowth name the id column correctly
- Dependency updates:
  - org.jsoup:jsoup 1.22.2 -> 1.23.2

## v2.2.0, 2026-05-10
- `Rdatasets.overview()` is now lazy — no network I/O on class loading; added `Rdatasets.refresh()` to clear the cache
- Add `Rdatasets.fetchData(String packageSlashItem)` single-argument overload (e.g. `fetchData('datasets/iris')`)
- Add `Rdatasets.search(String text)` to filter the overview by Item or Title (case-insensitive)
- Add `Dataset.names()`, `Dataset.mapNames()`, and `Dataset.load(String)` discoverability helpers
- Add `Dataset.mapRegions(String)` to list distinct region values for a map dataset
- Fix: `Dataset.iris()` no longer applies a phantom `Id: Integer` conversion (the column does not exist in the CSV)
- Fix: `FileUtil.getResourcePath()` now throws `FileNotFoundException` instead of `NullPointerException` when a resource is not found
- `Dataset.mapData()` now trims whitespace from the dataset name and includes valid names in the error message
- Upgrade dependencies: Groovy 5.0.5 → 5.0.6, jsoup 1.22.1 → 1.22.2

## v2.1.2, 2026-01-31
- fix critical bug: Rdatasets methods now handle missing datasets correctly (no more IndexOutOfBoundsException)
- fix null parameter validation in Rdatasets (now checks both packageName and itemName for null)
- add null safety to mapDataSet() method
- use consistent Matrix naming approach (standardized on matrixName() builder method)
- replace generic Exception with FileNotFoundException in FileUtil
- use string interpolation instead of concatenation for error messages
- add comprehensive test coverage for error cases and edge cases
- add Logger implementation for better diagnostics
- refactor mapData() to use Map lookup for improved performance
- upgrade dependencies
  - org.jsoup:jsoup [1.21.1 -> 1.22.1]

## v2.1.1, 2025-07-19
- Upgrade dependencies
  - org.jsoup:jsoup [1.20.1 -> 1.21.1]

Jar available at https://repo1.maven.org/maven2/se/alipsa/matrix/matrix-datasets/2.1.1/matrix-datasets-2.1.1.jar

## v2.1.0, 2025-05-28
- Add easy access to the 2536 datasets from the R datasets project through the RDatasets class
Jar available at https://repo1.maven.org/maven2/se/alipsa/matrix/matrix-datasets/2.1.0/matrix-datasets-2.1.0.jar

## v2.0.1, 2025-03-26
- set FileUtil to CompileStatic
Jar available at https://repo1.maven.org/maven2/se/alipsa/matrix/matrix-datasets/2.0.1/matrix-datasets-2.0.1.jar

## v2.0.0, 2025-03-12
- Require JDK 21
Jar available at https://repo1.maven.org/maven2/se/alipsa/matrix/matrix-datasets/2.0.0/matrix-datasets-2.0.0.jar

## v1.1.0, 2025-01-06
- adopt to matrix core 2.2.0

## v1.0.4, 2024-10-31
- adapt to new matrix 2x style creation using builders

## v1.0.3, 2024-07-04
- add cars dataset
- change datatype for month and day of airquality to Short

## v 1.0.2, 2023-08-06
- replace iris dataset with a better version
- upgrade matrix to ver 1.1.2

## v1.0.1, 2023-05-18
- renamed to matrix-datasets
- add map data

## v1.0.0, 2023-04-21
- initial release
