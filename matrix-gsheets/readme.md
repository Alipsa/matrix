# Matrix-gsheets, Google Sheets support for Matrix


# Usage

## Authentication

Matrix-gsheets uses existing Application Default Credentials (ADC) and never starts a browser
from a reader, writer, or utility call. For local development, create user ADC once with the
minimum scopes needed for the examples and integration tests:

```bash
gcloud auth application-default login \
  --scopes=https://www.googleapis.com/auth/cloud-platform,https://www.googleapis.com/auth/spreadsheets,https://www.googleapis.com/auth/drive.file
```

`spreadsheets` permits reads and writes; `drive.file` permits this application to delete the
spreadsheets that it created or opened. Read-only applications can use
`https://www.googleapis.com/auth/spreadsheets.readonly` instead of `spreadsheets`.

For a local desktop application that deliberately wants the library to run the OAuth consent
flow, call it explicitly before using the API:

```groovy
import se.alipsa.matrix.gsheets.GsAuthenticator

GsAuthenticator.authenticateInteractively([
    GsAuthenticator.SCOPE_SHEETS,
    GsAuthenticator.SCOPE_DRIVE_FILE
])
```

Production workloads should provide ADC through their runtime environment (for example, an
attached service account or workload identity). Pass `GoogleCredentials` explicitly when the
application owns credential selection.

### Caller-managed credentials and ADC locations

`GoogleCredentials` supplied to a reader or writer are scoped only when
`createScopedRequired()` is true. Read operations and sheet-name discovery request
`spreadsheets.readonly`; writers request `spreadsheets`. Already configured credentials retain
their scopes, delegation, and quota project. A service account must have access to the
spreadsheet through its sharing settings; IAM project roles alone do not share a Sheet.

```groovy
import com.google.auth.oauth2.GoogleCredentials
import se.alipsa.matrix.core.Matrix
import se.alipsa.matrix.gsheets.GsheetsReader

// Set these to an application-controlled credentials file and a shared spreadsheet ID.
File credentialFile = new File(System.getenv('GOOGLE_APPLICATION_CREDENTIALS'))
String spreadsheetId = System.getenv('SHEETS_SPREADSHEET_ID')
GoogleCredentials credentials = credentialFile.withInputStream { input ->
  GoogleCredentials.fromStream(input)
}
Matrix data = GsheetsReader.read(spreadsheetId, 'Sheet1!A1:D10', true, credentials)
println data.content()
```

Default ADC persistence delegates to Google's path helper: `$HOME/.config/gcloud/` on
Linux/macOS and `%APPDATA%\gcloud\` on Windows, with upstream `CLOUDSDK_CONFIG` support.
The filename is `application_default_credentials.json`. Paths are resolved for each file
operation. The deprecated `GsAuthenticator.ADC_FILE_PATH` is only an initialization-time
snapshot and can be null if the default path is unavailable. Explicit credentials remain
usable in that case.

`GOOGLE_APPLICATION_CREDENTIALS` takes precedence over default user ADC. Explicit interactive
login warns if it is set: login writes the default ADC file, and a later process ignores
that file until the variable is unset or changed. It never overwrites the workload file.
The selected credentials supply their own quota project, overridden first by
`GOOGLE_CLOUD_QUOTA_PROJECT`, then `GOOGLE_CLOUD_PROJECT`; an unrelated default ADC file's
project is no longer applied to workload credentials.

### Updating numeric cells and missing values

`update(spreadsheetId, range, matrix, credentials = null,
convertNullsToEmptyString = true, convertDatesToSerial = false, resetNumberFormats = false)` writes the header followed
by data. `updateWithService` takes a caller-managed `Sheets` service in place of credentials
and has the same three boolean defaults. Row-only (`Sheet1!1:5`), column-only (`Sheet1!A:D`),
and cell ranges are supported; formatting follows the API's actual updated start cell and
sheet. Unqualified ranges target the first visible tab.

By default, updates apply fixed/scientific formats only to positive-scale BigDecimal cells,
matching the previous writer behavior. Integer, Long, Double and scale-zero/negative-scale
BigDecimal cells preserve existing number formats, including date serials, currency and percent.
An update containing only those values performs just the values write, without metadata or
formatting calls. As before, writing a scaled BigDecimal can replace a custom format.

Set `resetNumberFormats=true` to clear other numeric formats to automatic, for example when
replacing the writer's previous `0.00` display with an integer. This opt-in can also clear date,
currency and percentage formats, so use it when the application owns those formats.
Nonnumeric cells, headers and unrelated formatting (such as backgrounds) are preserved.
Runs can span nulls written as empty strings (`convertNullsToEmptyString=true`), which clears
those values and may also format the empty cells. Skipped nulls (`false`) and text break runs.
Creation applies only fixed/scientific decimal formats and needs no reset flag.

The library's display policy uses at most 15 fixed decimal places. Scientific formatting
(`0.##############E+00`, up to 15 significant digits) applies when the fixed cap would
remove significant digits from a nonzero value with leading fractional zeros. For example,
`1.23456789E-12`, `1.23456789E-15`, `1E-20` and `0.0333333333333333` use scientific display.
`2.5E-14` and `3.4567E-10` fit within the cap and retain fixed display with all their digits.
Trailing zeros alone do not trigger scientific formatting. Positive and negative values use
the same rule on creation and update.

Decimals without leading fractional zeros, including `0.3333333333333333` and
`1.2345678901234567`, use the fixed cap even with 16–17 fractional digits. In live `en_US` reads,
`0.3333333333333333` displays as `0.333333333333333`, and `1.2345678901234567` as
`1.234567890123460`. Sheets may round significant digits while rendering this pattern. Extra digits are rounded
**only for display**; SQL-style trailing zeros
at scales 18 or 38 may also be omitted. The outgoing BigDecimal is never rounded or rescaled
for formatting, and unformatted reads retain the stored numeric value.
This changes formatted-read scale preservation. Scientific formatting only controls display
for accepted stored numbers; it cannot recover a value lost during numeric conversion.
Fractional BigDecimals must round-trip numerically through a finite `double` and
`BigDecimal.valueOf(double)` (its shortest decimal representation). This rejects underflow
such as `1E-400`, rounded tiny values such as `1.23456789012345E-310`, and other decimals
changed by conversion. It replaces the fixed significant-digit limit: representable decimals
with 16 or 17 significant digits may pass. SQL-style values such as
`123.450000000000000000` and `0.5000000000000000` still pass without changing the outgoing
BigDecimal's value, type or original scale. Integral exactness checks still apply.
Original positive scales above 10,000 are rejected before any API call as a resource safeguard.
The 15-place fixed-display cap and input-scale ceiling are library policies, not Google limits.
See the polish plan for live boundary and scientific-display verification results.

```groovy
import se.alipsa.matrix.core.Matrix
import se.alipsa.matrix.gsheets.GsUtil
import se.alipsa.matrix.gsheets.GsheetsReader
import se.alipsa.matrix.gsheets.GsheetsWriter

String id = GsheetsWriter.write(Matrix.builder('Amounts').data(amount: [1.50]).build())
try {
  GsheetsWriter.update(id, 'Amounts!A:A', Matrix.builder().data(amount: [7]).build(), null, true, false, true)
  assert GsheetsReader.read(id, 'Amounts!A1:A2', true)[0, 'amount'] == '7'
} finally {
  GsUtil.deleteSheet(id) // Existing ADC must also grant drive.file for cleanup.
}
```

Updates that apply decimal formats or opt into resets add a metadata lookup and formatting
batch calls after writing values. A sparse 100,000-row numeric column separated by cleared
nulls uses a single run when the action is constant. Skipped nulls and text still split runs
and can require many batches; the per-batch budgets do not bound the total request count.
Batches contain at most 500 requests and 1 MiB of serialized JSON (application budgets).
A `SheetOperationException` during target resolution or formatting can follow a successful
values write; earlier formatting batches may also have succeeded. These calls are not
atomic together. Inspect the sheet and retry the same update after resolving the cause.
No rollback is promised.

Null headers are always written as empty strings, clearing previous header cells. Null data
is written as empty strings by default; with `convertNullsToEmptyString=false`, null data
is skipped by the Sheets API. The writer emits explicit JSON null sentinels to retain
column positions; leading/interior nulls no longer shift later values to the left. The Matrix builder converts a null column name to the literal
string `"null"`; that is text and is preserved. The empty-header rule applies to actual null
column names (for example, assigned directly to a column).

NaN and positive/negative infinity are rejected for Float, Double, concurrent numeric
accumulators, and custom Number types before spreadsheet creation or updates. Preserve them
as explicit text if needed, or replace missing numeric values with null deliberately:

```groovy
import se.alipsa.matrix.core.Matrix
import se.alipsa.matrix.gsheets.GsheetsWriter

List<Double> source = [1.0d, Double.NaN, Double.POSITIVE_INFINITY]
List<Double> cleaned = source.collect { value ->
  value == null || !Double.isFinite(value) ? null : value
}
Matrix data = Matrix.builder('Cleaned').data(value: cleaned).types(Double).build()
String spreadsheetId = GsheetsWriter.write(data)
println GsheetsWriter.spreadsheetUrl(spreadsheetId)
```

Standard integral, Float, Double, and BigDecimal values keep their types. AtomicInteger is
snapshotted to Integer; long-backed atomics to Long; nonstandard non-integral Number values
are checked and snapshotted to finite Double values.

Assuming a dataset like this:
```groovy
import se.alipsa.matrix.core.Matrix
def empData = Matrix.builder()
      .matrixName('empData')
      .data(
          emp_id: 1..5,
          emp_name: ["Rick", "Dan", "Michelle", "Ryan", "Gary"],
          salary: [623.3, 515.2, 611.0, 729.0, 843.25],
          start_date: toLocalDates("2012-01-01", "2013-09-23", "2014-11-15", "2014-05-11", "2015-03-27")
      )
      .types([Integer, String, BigDecimal, LocalDate])
      .build()
```
You can export it to a google sheet like this:
```groovy
import se.alipsa.matrix.gsheets.GsheetsWriter
String spreadsheetId = GsheetsWriter.write(empData)
println "Export completed: https://docs.google.com/spreadsheets/d/${spreadsheetId}/edit"
```

When you manage the authenticated `Sheets` service yourself (for example in an application or
test), update an existing range without constructing credentials again:

```groovy
GsheetsWriter.updateWithService(spreadsheetId, 'Sheet1!A1', empData, sheetsService)
```

and import it like this:
```groovy
import se.alipsa.matrix.core.Matrix
import se.alipsa.matrix.gsheets.GsheetsReader
Matrix m = GsheetsReader.read(spreadsheetId, "empData!A1:D6", true).withMatrixName(empData.matrixName)
// Formatted reads return String columns; convert them to the intended types.
m.convert('emp_id': Integer,
        'emp_name': String,
        'salary': BigDecimal,
        'start_date': LocalDate
)
```
and delete it like this:
```groovy
import se.alipsa.matrix.gsheets.GsUtil
GsUtil.deleteSheet(spreadsheetId)
```

### handling date types
The Google API is a bit primitive in terms of available meta data. One such thing is handling date types.
Although it is possible to convert a date to a serial number, when downloading the sheet, there is no
way to distinguish that from an ordinary number. Hence, the gsheets converts date, time, timestamp etc 
to strings when exporting it. This allows for simple conversion back to a date type after downloading the 
sheet as seen above. However, if you want to handle dates and times as "real" date types (serials), 
you need to convert them to a serial number. The Gsutil class can help you with this.
Here is an example:

```groovy
import se.alipsa.matrix.core.Matrix
import se.alipsa.matrix.gsheets.GsheetsReader
import se.alipsa.matrix.gsheets.GsheetsWriter
import se.alipsa.matrix.gsheets.GsUtil

// Upload it where the local dates are converted to serials
Matrix ed = empData.clone().convert('start_date', BigDecimal) {
  GsUtil.asSerial(it)
}
def spreadsheetId = GsheetsWriter.write(ed)

// Download it and covert the serials back to LocalDates 
Matrix m = GsheetsReader.read(spreadsheetId, "empData!A1:D6", true).withMatrixName(empData.matrixName)
m.convert('start_date', LocalDate) {
  GsUtil.asLocalDate(it)
}
// Convert the other columns from Object to their desired types
m.convert('emp_id': Integer,
    'emp_name': String,
    'salary': BigDecimal,
)
```

### Handling null values

The writer's `convertNullsToEmptyString` option defaults to `true`: null data cells
are written as empty strings, clearing any previous values. Set it to `false` to send
explicit JSON nulls, which Sheets skips while preserving subsequent column positions.
On an update, skipped cells retain their previous values. Null headers always become
empty strings, regardless of this option.

`readAsObject` preserves empty strings by default. Pass `convertEmptyToNull=true` (the
fifth parameter) to convert empty strings to null. The third parameter selects whether
the first row supplies column names, and the fourth accepts credentials (`null` uses
existing ADC). `readAsStrings` converts empty strings to null. Readers pad trailing
missing cells to the requested column width; no manual column shifting is needed.

This complete example uses existing ADC and deletes its disposable spreadsheet:

```groovy
import se.alipsa.matrix.core.Matrix
import se.alipsa.matrix.gsheets.GsUtil
import se.alipsa.matrix.gsheets.GsheetsReader
import se.alipsa.matrix.gsheets.GsheetsWriter

Matrix employees = Matrix.builder('Employees')
    .data(emp_id: [null, 2, 3],
          emp_name: ['', 'Dan', 'Michelle'],
          salary: [623.3, 515.2, null])
    .types([Integer, String, BigDecimal])
    .build()
String spreadsheetId = GsheetsWriter.write(employees, false)
try {
  // Empty cells remain in their original columns.
  Matrix preserved = GsheetsReader.readAsObject(spreadsheetId, 'Employees!A1:C4', true)
  assert preserved[2, 'emp_name'] == 'Michelle'
  assert preserved[0, 'emp_name'] == ''

  // Convert empty cells to null explicitly, including the empty name.
  Matrix nullable = GsheetsReader.readAsObject(spreadsheetId, 'Employees!A1:C4', true, null, true)
  assert nullable[0, 'emp_id'] == null
  assert nullable[0, 'emp_name'] == null
  assert nullable[2, 'salary'] == null
} finally {
  GsUtil.deleteSheet(spreadsheetId)
}
```

See the [Gsheets test](src/test/groovy/test/alipsa/matrix/gsheets/) for more examples.
