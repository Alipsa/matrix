# Release history

## 0.4.0 (unreleased)

### Polish fixes and behavior changes
- Apply numeric formats to the actual updated sheet/start cell, including the first visible
  tab for unqualified ranges. Formatted row-only and column-only updates are now supported.
- Add opt-in `resetNumberFormats=true` on update/updateWithService (default false) to reset
  stale formats on integer/Double/other unscaled numeric updates. The default preserves
  date, currency and percent formats on those cells and makes no formatting/metadata calls.
  Scaled BigDecimal formats can still replace custom formats, as before. Metadata and bounded
  formatting calls follow the values write. Failures report partial success; missing target sheets now raise
  `SheetOperationException` rather than `IllegalArgumentException`.
- Encode skipped data cells as explicit JSON nulls so leading/interior nulls no longer
  shift subsequent values into earlier columns when convertNullsToEmptyString=false.
- Null headers always become empty strings, independently of the data-null flag. Actual
  null header updates clear previous cells; literal `"null"` names remain text.
- Resolve ADC paths lazily through Google's helper, including Windows APPDATA and
  CLOUDSDK_CONFIG. **Compatibility change:** deprecated public `ADC_FILE_PATH` is now a
  nullable compatibility snapshot, instead of always pointing to `~/.config/gcloud/...`.
  On Windows it follows `%APPDATA%/gcloud/...`; `CLOUDSDK_CONFIG` can relocate it on any
  platform. It is null if the upstream path is unavailable (for example missing Windows
  APPDATA). Callers must null-check it, e.g. `ADC_FILE_PATH?.exists()`. Production operations
  resolve the authoritative path lazily instead of using the snapshot.
- Preserve the quota project from the selected credentials instead of reading an unrelated
  default ADC file. This can change the billed project for GOOGLE_APPLICATION_CREDENTIALS
  users. Explicit interactive login warns that this variable overrides default ADC discovery.
- Scope explicitly provided credentials only when required, preserving configured credentials.
- Correct pre-epoch LocalDateTime/Date serial exports (1899-12-29 noon becomes -0.5).
- Reject non-finite numeric cells before API operations; snapshot AtomicInteger to Integer
  and nonstandard non-integral Number values to finite Double.
- Bound fixed decimal display to 15 places. Decimals without leading fractional zeros use the fixed
  cap and can round for display. Use scientific formatting when the cap would remove
  significant digits from values with leading fractional zeros, including `1.23456789E-12`
  and `0.0333333333333333`. Values such as `2.5E-14` and `3.4567E-10` that fit within the
  cap stay fixed. Apply the same rule on creation and update, for both signs.
  SQL-style scales 18/38 and ordinary decimals keep their outgoing BigDecimal values and scales.
  Reject original positive scales above 10,000 as a library resource safeguard.
- Replace the fixed BigDecimal digit-count guard with a finite-double/shortest-decimal
  round-trip check. Reject underflow (`1E-400`), rounded tiny decimals and other conversion
  changes before API calls; scientific formatting cannot repair lost stored values.
  SQL-style fractional values retain their original outgoing value and scale. Representable
  decimals with 16/17 significant digits may now pass; integral exactness checks are unchanged.
- Formatting runs span cleared blank cells, including sparse numeric updates, but still stop
  at skipped nulls and text. ADC resolver injection is per-call, with no mutable global hook.
- Test classpath files track absolute paths as well as contents/order, so relocation of an
  unchanged dependency regenerates the JSON. Test task dependencies are inferred from providers.
- Formatting batches use application budgets of 500 requests and 1 MiB of JSON.

- Built with Groovy 6.0.2. A Groovy 6 runtime is now required; on Groovy 5 it fails with `IllegalStateException` (when `Matrix` is loaded) or `NoSuchMethodError`.
- Upgrade dependencies:
  - com.google.api-client:google-api-client 2.9.1 -> 2.9.4
  - com.google.apis:google-api-services-drive v3-rev20260901-2.0.0 -> v3-rev20261211-2.9.4
  - com.google.apis:google-api-services-sheets v4-rev20260610-2.0.0 -> v4-rev20261202-2.9.4
  - com.google.auth:google-auth-library-bom 1.52.0 -> 1.61.0
  - com.google.http-client:google-http-client-gson 2.2.0 -> 2.2.1
  - com.google.oauth-client:google-oauth-client-jetty 1.39.0 -> 1.40.0
  - com.google.apis:google-api-services-oauth2 v2-rev20200213-2.0.0 -> v2-rev20200213-2.9.4

## 0.3.0, 2026-09-22
### Behavior Changes
- `GsAuthenticator.authenticate()` now throws `SheetOperationException` when authentication
  cannot be completed, instead of returning `null` (behaviour change).
- `GsAuthenticator.authenticate()` now uses existing Application Default Credentials (ADC) only;
  it no longer starts a browser login implicitly. When ADC are absent or lack a required scope,
  the exception gives the exact `gcloud auth application-default login --scopes=...` command.
  Local desktop applications can opt in with the new
  `GsAuthenticator.authenticateInteractively(...)` API.
- Authentication now requests only the scope needed for each operation: readers retain
  `spreadsheets.readonly`, writers use `spreadsheets`, and `GsUtil.deleteSheet(String)` uses
  `drive.file` rather than full Drive access. The latter can delete spreadsheets created or
  opened by this application; delete other Drive files with a caller-managed `Drive` service.
- Reject unsafe `Long`, `BigInteger`, and long-backed atomic integral values as well as
  `BigDecimal` values (behaviour change), avoiding silent IEEE-754 rounding.

### Bug Fixes
- Normalize and fully validate A1 ranges consistently, including lowercase columns, quoted sheet
  names containing `!`, and clear errors for row-only ranges whose column count is undefined.
- `GsheetsWriter.update()` again accepts row-only ranges such as `Sheet1!1:5` (regression fix);
  the stricter validation that requires column letters is reader-only.
- Fix serial date/time boundaries for negative dates and midnight rollover; Sheets serials do not
  include Excel's fictitious 1900 leap day.
- Validate `GsheetsWriter.update()` completely before writing and preserve the cause when
  spreadsheet creation fails (the error now includes the spreadsheet title).
- Avoid unnecessary OAuth refreshes and repeated tokeninfo requests by caching granted scopes,
  without holding a JVM-wide lock during the tokeninfo network call.
- Apply the configured quota project (`GOOGLE_CLOUD_QUOTA_PROJECT`, `GOOGLE_CLOUD_PROJECT`, or the
  ADC file's `quota_project_id`) to credentials reloaded right after a gcloud login.
- Report a clearer warning when OAuth scope verification rejects an invalid/revoked token, instead
  of describing it as an offline/connectivity failure.
- Reject malformed ranges with a trailing colon (e.g. `A1:`) in range validation.
- Write application-default credentials with owner-only file permissions, refusing to persist
  secrets when the filesystem cannot guarantee them; the ACL read-back check now tolerates
  providers that normalize entry flags (e.g. Windows/NTFS).
- Treat null sheet names as `Sheet1` and correctly parse quoted sheet names containing `!`.
- `testIntegration.sh` now verifies that local gcloud ADC grant cloud-platform, Sheets, and
  `drive.file` before running the external integration tests.

- Upgrade dependencies:
  - com.google.api-client:google-api-client 2.9.0 -> 2.9.1
  - com.google.apis:google-api-services-drive v3-rev20260624-2.0.0 -> v3-rev20260901-2.0.0
  - com.google.auth:google-auth-library-bom 1.48.0 -> 1.52.0
  - com.google.auth:google-auth-library-oauth2-http 1.48.0 -> 1.52.0
  - com.google.http-client:google-http-client-gson 2.1.1 -> 2.2.0

## 0.2.1, 2026-07-09

### Bug Fixes
- Fix `GsConverter.toSerials(List<Object>)` throwing for `java.util.Date` values by dispatching `Date` through `GsConverter.asSerial(Object)`
- Fix `GsUtil.columnCountForRange` rejecting single-cell A1 ranges such as `Sheet1!A1`
- Fix `GsheetsReader.readAsObject`/`readAsStrings` throwing `NullPointerException` on genuinely empty ranges; they now return an empty `Matrix` with generated headers
- Fix interactive login relying on gcloud's shared default OAuth client, which Google now blocks for sensitive scopes (spreadsheets, drive); `matrix-gsheets` now bundles its own OAuth client, injected at build time (see `docs/OAUTH-CLIENT.md`)
- Fix `GsAuthenticator.authenticate()` permanently disabling further login attempts after one failed/cancelled login, and concurrent callers failing instead of waiting for an in-flight login
- Fix `GsAuthenticator.authenticate()` returning credentials without verifying the granted token actually has the requested scopes
- Fix `GsheetsWriter.write()` building an unquoted A1 range for sheet names containing spaces or special characters (e.g. `Employee Data` needs `'Employee Data'!A1`)
- Fix `GsheetsWriter.write()` creating an empty spreadsheet before local cell validation could fail; values are now validated before the spreadsheet is created
- Fix `GsheetsWriter.write()`/`readAsStrings` round-trip losing trailing zeros on whole-number `BigDecimal` values (e.g. `729.0` read back as `729`) by forcing an explicit decimal-place number format on write; `update()` now applies the same fix
- `GsUtil.toCell` now rejects `BigDecimal` values outside matrix-gsheets' conservative safe-write guard for Google Sheets' IEEE-754 double storage, including oversized integers beyond the exact `2^53` range

### Dependency updates
- com.google.apis:google-api-services-drive v3-rev20260428-2.0.0 -> v3-rev20260624-2.0.0
- com.google.apis:google-api-services-sheets v4-rev20260213-2.0.0 -> v4-rev20260610-2.0.0
- com.google.auth:google-auth-library-bom 1.46.0 -> 1.48.0
- com.google.auth:google-auth-library-oauth2-http 1.46.0 -> 1.48.0
- com.google.http-client:google-http-client-gson 2.1.0 -> 2.1.1

## 0.2.0, 2026-05-03

### Breaking Changes
- **Renamed authentication classes**: `BqAuthenticator` → `GsAuthenticator`, `BqAuthUtils` → `GsAuthUtils`
  - See `docs/0.1-0.2-MIGRATION.md` for detailed migration guide with before/after examples

### New Features
- **`GsheetsWriter.update(String, String, Matrix, ...)`**: Write Matrix data to an existing spreadsheet and range
- **`GsheetsWriter.spreadsheetUrl(String)`**: Convenience helper that returns the Google Sheets edit URL for a spreadsheet ID

### Improvements
- **Eliminated duplicated service-setup code**: Extracted `buildSheetsService()` helpers in both `GsheetsReader` and `GsheetsWriter`
- **Eliminated duplicated utilities in `GsheetsWriter`**: Removed `sanitizeSheetName()`, `toCell()`, and `MAX_SHEET_NAME_LENGTH` — now delegates to `GsUtil`
- **Fixed sheet-name extraction**: When a range has no `!` prefix (e.g., `A1:D10`), the matrix name defaults to `''` instead of the raw range string
- **Narrowed exception handling**: `GsUtil.getSheetNames(String, Sheets)` now catches `IOException` specifically and declares `throws IOException`
- **Improved numeric precision**: `GsConverter.asLocalDate(Number)` uses `longValue()` instead of `intValue()` for day counts
- **Idiomatic Groovy cleanup**: Removed ~20 unnecessary `return` keywords from final expressions; replaced Java-style `new ArrayList<>()` + `.add()` with `[]` literals and `<<` / `collect`
- **Code quality**: Removed commented-out tokeninfo URL from `GsAuthUtils`; converted inline usage docs to proper GroovyDoc
- **Fixed `GsAuthenticator` log indentation**: `log.info` call is now correctly inside the `if (verbose)` block
- **Fixed static field ordering**: Moved `PROP_USER_HOME` above `ADC_FILE_PATH` to eliminate initialization-order hazard
- **Added missing return type declarations**: `GsConverter.asLocalTime(Object)` → `LocalTime`, `GsConverter.asSerial(Date)` → `BigDecimal`
- **Added historical-naming GroovyDoc notes** to `GsAuthenticator` and `GsAuthUtils` explaining the `Bq` prefix

### Test Changes
- **Added 5 positive-case tests** for `GsConverter.toSerials` (LocalDates, LocalDateTimes, LocalTimes, mixed types, empty list)
- **Added 5 validation tests** for `GsheetsWriter.update()` (null spreadsheetId, null range, null matrix, empty matrix, no rows)
- **Moved 16 tests** (`sanitizeSheetName` and `toCell` coverage) from `GsExporterTest` to `GsUtilTest` where they belong
- **Removed brittle reflection-based tests** from `GsheetsReaderTest` and `GsheetsWriterTest`

### Dependency Updates
- com.google.apis:google-api-services-drive v3-rev20260220-2.0.0 → v3-rev20260322-2.0.0
- com.google.apis:google-api-services-sheets v4-rev20251110-2.0.0 → v4-rev20260213-2.0.0
- org.mockito:mockito-core 5.22.0 → 5.23.0
- org.mockito:mockito-junit-jupiter 5.22.0 → 5.23.0
- se.alipsa.nexus-release-plugin:se.alipsa.nexus-release-plugin.gradle.plugin 2.1.1 → 2.1.2 

## 0.1.1, 2026-01-31
Move actual implementation for GsheetsReader and GsheetsWriter and utility methods to GsUtil so that GsImporter and GsExporter are just empty wrappers.
- com.google.apis:google-api-services-drive v3-rev20251210-2.0.0 -> v3-rev20260220-2.0.0
- com.google.api-client:google-api-client 2.8.1 -> 2.9.0

## 0.1.0, 2026-01-31

### Major Improvements
- **Production Readiness**: Comprehensive error handling, input validation, and 101 passing tests (up from 23)
- **Better Error Handling**: New `SheetOperationException` with detailed context; no more silent failures
- **Enhanced Documentation**: Complete Javadoc with usage examples, Google Sheets quirks documented
- **Test Coverage**: 439% increase (23 → 101 tests) covering error cases, utilities, and authentication

### Breaking Changes
- **deleteSheet() API**: Now returns `void` and throws `SheetOperationException` on failure (previously returned `boolean`)
- See `MIGRATION.md` for detailed migration guide with examples

### New Features
- Add method to get sheet names from spreadsheets
- Comprehensive input validation on all public methods with actionable error messages

### Bug Fixes
- Fix silent exception handling in `GsConverter` (now logs warnings and throws on unrecoverable failures)
- Fix import to handle Google's "incomplete rows" and adhere to the range that was defined
- Add proper null handling with documented behavior

### Dependency Updates
- com.google.api-client:google-api-client [2.6.0 -> 2.8.1]
- com.google.apis:google-api-services-drive [v3-rev20220815-2.0.0 -> v3-rev20251210-2.0.0]
- com.google.apis:google-api-services-sheets [v4-rev20220927-2.0.0 -> v4-rev20251110-2.0.0]
- com.google.auth:google-auth-library-oauth2-http [1.38.0 -> 1.41.0]
- com.google.http-client:google-http-client-gson [1.43.3 -> 2.0.3]
- com.google.oauth-client:google-oauth-client-jetty [1.36.0 -> 1.39.0]

## 0.0.1, 2025-09-06
- initial version
