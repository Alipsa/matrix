package se.alipsa.matrix.datasets

import groovy.transform.PackageScope

import org.jsoup.Jsoup

import se.alipsa.matrix.core.Matrix
import se.alipsa.matrix.core.Row
import se.alipsa.matrix.core.util.Logger

import java.time.Duration

/**
 * Convenience wrapper for accessing datasets from the [R datasets repository](https://vincentarelbundock.github.io/Rdatasets/).
 * Rdatasets is a collection of more than 3,600 datasets which were originally distributed alongside the
 * statistical software environment R and some of its add-on packages.
 * <p>
 * Only HTTP/HTTPS index and selected-resource URLs are permitted.
 * All remote access uses a 15 second connect timeout and a 120 second request timeout that bounds the entire
 * response, headers and body. CSV retrieval requires matrix-core 4.0.0 preservation
 * support; a failed value probe raises IllegalStateException before retrieval.
 * Sources use host-only diagnostics with package/item/field context for selected
 * resources. Unsafe retained causes are bounded diagnostic copies. Two kinds of remote failure
 * are reported, depending on which request failed:
 * <ul>
 *   <li>loading the dataset index — {@link UncheckedIOException} from {@link #overview()} and {@link #search}, and from
 *       {@link #fetchData} / {@link #fetchInfo} when they are the first call while the cache is cold;</li>
 *   <li>fetching the selected csv or documentation page ({@link #fetchData} / {@link #fetchInfo}) — {@link IOException}.</li>
 * </ul>
 */
class Rdatasets {

  private static final Logger log = Logger.getLogger(Rdatasets)

  private static final String COMMA = ','
  private static final String QUOTE = '"'
  private static final String ITEM = 'Item'
  private static final String OVERVIEW_URL = 'https://raw.githubusercontent.com/vincentarelbundock/Rdatasets/master/datasets.csv'
  private static final String OVERVIEW_NAME = 'datasets'
  private static final String NULL_OR_BLANK_MSG = 'Package name and item name cannot be null or blank'
  private static final int EXPECTED_PARTS = 2

  // Test-only source override; not supported runtime configuration.
  @PackageScope
  static volatile URI overviewSource = URI.create(OVERVIEW_URL)

  // Test-only deadline override; not supported runtime configuration.
  @PackageScope
  static volatile Duration requestTimeout = DatasetSources.REQUEST_TIMEOUT

  @PackageScope
  static volatile Matrix cachedOverview = null

  /**
   * Returns an overview of the datasets available in the R datasets repository.
   * The overview includes columns for Package, Item, Title, CSV URL, and html url.
   * The index is fetched on first call and cached; each call returns an independent copy so callers may
   * freely convert, filter or rename columns without affecting later calls. Use {@link #refresh()} to re-fetch.
   *
   * @return a Matrix containing the overview of datasets
   * @throws UncheckedIOException if the remote data cannot be fetched or parsed
   * @throws IllegalStateException if core lacks CSV whitespace preservation support
   */
  static Matrix overview() {
    cachedIndex().clone()
  }

  /**
   * Returns the cached overview matrix without copying.
   * Callers must not mutate the returned matrix; use {@link #overview()} for a mutable, independent copy.
   */
  private static Matrix cachedIndex() {
    CoreCsvCapability.requireSupport()
    Matrix result = cachedOverview
    if (result == null) {
      synchronized (Rdatasets) {
        result = cachedOverview
        if (result == null) {
          try {
            String context = 'Rdatasets index'
            URI source = upstreamSource(overviewSource?.toString(), context)
            String body = DatasetSources.text(source, null, context, requestTimeout)
            result = DatasetSources.csv(body, OVERVIEW_NAME, source, COMMA, QUOTE, context)
          } catch (IOException e) {
            throw new UncheckedIOException("Failed to fetch Rdatasets overview: ${e.message}", e)
          }
          cachedOverview = result
        }
      }
    }
    result
  }

  /** Clears the cached overview so the next call to {@link #overview()} re-fetches the data. */
  static void refresh() {
    cachedOverview = null
  }

  /**
   * Fetches the documentation for a specific dataset from the R datasets repository.
   *
   * @param packageName the name of the package containing the dataset
   * @param itemName the name of the dataset
   * @param toPlainText if true, converts HTML content to plain text (default is false)
   * @return the documentation for the specified dataset
   * @throws IllegalArgumentException if a name is null or blank, or the dataset does not exist
   * @throws UncheckedIOException if the dataset index cannot be fetched
   * @throws IllegalStateException if core lacks CSV whitespace preservation support
   * @throws IOException if the selected URL is missing/invalid or the documentation cannot be fetched
   */
  static String fetchInfo(String packageName, String itemName, boolean toPlainText = false) {
    requireNames(packageName, itemName)
    log.debug("Fetching info for $packageName/$itemName (plainText=$toPlainText)")
    String context = "Rdatasets ${packageName}/${itemName} field=Doc"
    URI source = selectedSource(packageName, itemName, 'Doc', context)
    String content = DatasetSources.text(source, null, context, requestTimeout)
    if (toPlainText) {
      content = Jsoup.parse(content).wholeText()
    }
    log.debug("Successfully fetched info for $packageName/$itemName")
    content
  }

  /**
   * Fetches the data for a specific dataset from the R datasets repository.
   *
   * @param packageName the name of the package containing the dataset
   * @param itemName the name of the dataset
   * @return a Matrix containing the data for the specified dataset
   * @throws IllegalArgumentException if a name is null or blank, or the dataset does not exist
   * @throws UncheckedIOException if the dataset index cannot be fetched
   * @throws IllegalStateException if core lacks CSV whitespace preservation support
   * @throws IOException if the selected URL is missing/invalid, CSV cannot be fetched, or parsing fails
   */
  static Matrix fetchData(String packageName, String itemName) {
    requireNames(packageName, itemName)
    log.debug("Fetching data for $packageName/$itemName")
    String context = "Rdatasets ${packageName}/${itemName} field=CSV"
    URI source = selectedSource(packageName, itemName, 'CSV', context)
    String body = DatasetSources.text(source, null, context, requestTimeout)
    Matrix result = DatasetSources.csv(body, itemName, source, COMMA, QUOTE, context)
    log.debug("Successfully fetched $packageName/$itemName: ${result.rowCount()} rows, ${result.columnCount()} columns")
    result
  }

  /**
   * Fetches the data for a specific dataset from the R datasets repository.
   * The package/item string must contain exactly one forward slash.
   *
   * @param packageSlashItem the package and item name separated by a slash (e.g. {@code "datasets/iris"})
   * @return a Matrix containing the data for the specified dataset
   * @throws IllegalArgumentException if the input is null, blank, missing a slash, has more than one slash, or has blank parts
   * @throws UncheckedIOException if the dataset index cannot be fetched or parsed
   * @throws IOException if the selected URL is invalid, retrieval fails, or the CSV cannot be parsed
   * @throws IllegalStateException if core lacks CSV whitespace preservation support
   */
  static Matrix fetchData(String packageSlashItem) {
    if (packageSlashItem == null || packageSlashItem.isBlank()) {
      throw new IllegalArgumentException('packageSlashItem cannot be null or blank')
    }
    def parts = packageSlashItem.split('/', -1)
    if (parts.length < EXPECTED_PARTS) {
      throw new IllegalArgumentException("packageSlashItem must contain a slash: '$packageSlashItem'")
    }
    if (parts.length > EXPECTED_PARTS) {
      throw new IllegalArgumentException("packageSlashItem must contain exactly one slash: '$packageSlashItem'")
    }
    String packageName = parts[0]
    String itemName = parts[1]
    if (packageName.isBlank() || itemName.isBlank()) {
      throw new IllegalArgumentException("package and item names cannot be blank: '$packageSlashItem'")
    }
    fetchData(packageName, itemName)
  }

  /**
   * Searches the Rdatasets overview for datasets whose Item or Title contains the given text (case-insensitive).
   *
   * @param text the text to search for
   * @return a Matrix containing matching rows, or an empty Matrix if no matches are found
   * @throws IllegalArgumentException if the search text is null or blank
   * @throws UncheckedIOException if the dataset index cannot be fetched or parsed
   * @throws IllegalStateException if core lacks CSV whitespace preservation support
   */
  static Matrix search(String text) {
    if (text == null || text.isBlank()) {
      throw new IllegalArgumentException('search text cannot be null or blank')
    }
    String searchText = text.toLowerCase(Locale.ROOT)
    cachedIndex().subset { Row row ->
      String item = row[ITEM] as String
      String title = row['Title'] as String
      (item != null && item.toLowerCase(Locale.ROOT).contains(searchText)) ||
          (title != null && title.toLowerCase(Locale.ROOT).contains(searchText))
    }
  }

  private static URI selectedSource(String packageName, String itemName, String field, String context) {
    // cachedIndex runs the capability probe outside its I/O/parse catch, even on a warm cache.
    Matrix matches = cachedIndex().subset { Row row ->
      row['Package'] == packageName && row[ITEM] == itemName
    }
    if (matches.rowCount() == 0) {
      throw new IllegalArgumentException("Dataset not found: ${packageName}/${itemName}")
    }
    upstreamSource(matches.column(field)[0] as String, context)
  }

  private static URI upstreamSource(String value, String context) {
    String message = "Invalid upstream URL (${context})"
    if (value == null || value.isBlank()) {
      throw new IOException(message)
    }
    try {
      return DatasetSources.httpUri(value)
    } catch (IllegalArgumentException failure) {
      throw DatasetErrors.io(message, failure, true)
    }
  }

  /** Validates that both names are present. */
  private static void requireNames(String packageName, String itemName) {
    if (packageName == null || packageName.isBlank() || itemName == null || itemName.isBlank()) {
      throw new IllegalArgumentException(NULL_OR_BLANK_MSG)
    }
  }

}
