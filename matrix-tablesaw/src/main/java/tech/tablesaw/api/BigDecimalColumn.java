package tech.tablesaw.api;


import static com.google.common.base.Preconditions.checkArgument;
import static tech.tablesaw.column.numbers.BigDecimalComparator.compareBigDecimals;

import com.google.common.base.Preconditions;
import org.codehaus.groovy.runtime.DefaultGroovyMethods;
import it.unimi.dsi.fastutil.doubles.DoubleIterator;
import it.unimi.dsi.fastutil.ints.IntComparator;
import it.unimi.dsi.fastutil.objects.*;
import tech.tablesaw.column.numbers.BigDecimalColumnFormatter;
import tech.tablesaw.column.numbers.BigDecimalColumnType;
import tech.tablesaw.column.numbers.BigDecimalComparator;
import tech.tablesaw.column.numbers.BigDecimalParser;
import tech.tablesaw.columns.AbstractColumnParser;
import tech.tablesaw.columns.Column;
import tech.tablesaw.columns.numbers.NumberColumnFormatter;
import tech.tablesaw.columns.numbers.NumberFillers;
import tech.tablesaw.columns.numbers.fillers.DoubleRangeIterable;
import tech.tablesaw.selection.BitmapBackedSelection;
import tech.tablesaw.selection.Selection;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.MathContext;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.DoubleAccumulator;
import java.util.function.BinaryOperator;
import java.util.function.DoubleSupplier;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * A numeric column implementation backed by {@link BigDecimal} values.
 *
 * <p>Missing values are represented by the {@link BigDecimalColumnType#missingValueIndicator()},
 * which is {@code null}.
 *
 * <p><b>Numeric equality:</b> equality, hashing, and distinct-value operations are numeric rather
 * than scale-sensitive: values for which {@link BigDecimal#compareTo(BigDecimal)} returns zero
 * (such as {@code 1.0} and {@code 1.00}) are equal, hash identically, and appear once in
 * {@link #unique()} and {@link #countUnique()}. {@link #asSet()} uses numeric comparator equality
 * rather than {@link BigDecimal#equals(Object)}, so bulk operations with ordinary hash-based sets
 * can be asymmetric; see {@link #asSet()} for details.
 *
 * <p><b>Conversion:</b> {@code Double.NaN} and {@code Float.NaN} become missing values, while
 * infinities are rejected with {@link IllegalArgumentException}. Finite {@code float} values
 * convert via {@code new BigDecimal(Float.toString(value))} and finite {@code double} values via
 * {@link BigDecimal#valueOf(double)}.
 *
 * <p><b>Factories:</b> use {@link #createFromInts(String, int...)} to create a column from
 * {@code int} values; {@code create(String, int)} retains its Tablesaw-compatible meaning of
 * creating that many missing rows.
 *
 * <p><b>Division:</b> the no-context {@link #divide(BigDecimalColumn)} and
 * {@link #divideBy(BigDecimalColumn)} overloads use {@link MathContext#DECIMAL64}; overloads
 * accepting an explicit {@link MathContext} are available. {@code divide} returns a new column,
 * while {@code divideBy} mutates this column in place. {@link #setScale(int, RoundingMode...)}
 * also mutates this column in place and returns {@code this}, defaulting to
 * {@link RoundingMode#HALF_EVEN}.
 *
 * <p><b>Aggregates:</b> empty or all-missing columns return {@code null} from mean, median,
 * coefficient of variation, range, min, and max; sum retains its existing empty-input convention.
 *
 * <p><b>Parser-based string mutation:</b> {@link #set(int, String, AbstractColumnParser)} and
 * {@link #appendCell(String, AbstractColumnParser)} preserve the exact decimal text only when it
 * agrees with the supplied parser's numeric interpretation; otherwise the parser's custom format
 * semantics win. {@link BigDecimalParser} bypasses this agreement probe; heavier custom parsers
 * add one {@code parseDouble} invocation per applicable cell.
 */
public class BigDecimalColumn extends NumberColumn<BigDecimalColumn, BigDecimal>
    implements NumberFillers<BigDecimalColumn> {

  /** Backing storage for the column values. */
  protected final ObjectArrayList<BigDecimal> data;

  /**
   * Creates a column from {@code double} values.
   *
   * @param name the column name
   * @param arr the values to populate the column with
   * @return a new {@code BigDecimalColumn}
   */
  public static BigDecimalColumn create(String name, double... arr) {
    final BigDecimal[] values = new BigDecimal[arr.length];
    for (int i = 0; i < arr.length; i++) {
      values[i] = toBigDecimal(arr[i]);
    }
    return new BigDecimalColumn(name, new ObjectArrayList<>(values));
  }

  /**
   * Creates a column from {@code float} values.
   *
   * @param name the column name
   * @param arr the values to populate the column with
   * @return a new {@code BigDecimalColumn}
   */
  public static BigDecimalColumn create(String name, float... arr) {
    final BigDecimal[] values = new BigDecimal[arr.length];
    for (int i = 0; i < arr.length; i++) {
      values[i] = toBigDecimal(arr[i]);
    }
    return new BigDecimalColumn(name, new ObjectArrayList<>(values));
  }

  /**
   * Creates a column from {@code int} values.
   *
   * <p>Replaces the source-incompatible {@code create(String, int...)} from earlier versions;
   * {@code create(String, int)} retains its Tablesaw-compatible meaning of creating that many
   * missing rows.
   *
   * @param name the column name
   * @param arr the values to populate the column with
   * @return a new {@code BigDecimalColumn}
   */
  public static BigDecimalColumn createFromInts(String name, int... arr) {
    final BigDecimal[] values = new BigDecimal[arr.length];
    for (int i = 0; i < arr.length; i++) {
      values[i] = BigDecimal.valueOf(arr[i]);
    }
    return new BigDecimalColumn(name, new ObjectArrayList<>(values));
  }

  /**
   * Creates a column from {@code long} values.
   *
   * @param name the column name
   * @param arr the values to populate the column with
   * @return a new {@code BigDecimalColumn}
   */
  public static BigDecimalColumn create(String name, long... arr) {
    final BigDecimal[] values = new BigDecimal[arr.length];
    for (int i = 0; i < arr.length; i++) {
      values[i] = BigDecimal.valueOf(arr[i]);
    }
    return new BigDecimalColumn(name, new ObjectArrayList<>(values));
  }

  /**
   * Creates a column from a collection of numbers.
   *
   * @param name the column name
   * @param numberList the values to populate the column with
   * @return a new {@code BigDecimalColumn}
   */
  public static BigDecimalColumn create(String name, Collection<? extends Number> numberList) {
    BigDecimalColumn newColumn = new BigDecimalColumn(name, new ObjectArrayList<>(0));
    for (Number number : numberList) {
      newColumn.append(toBigDecimal(number));
    }
    return newColumn;
  }

  /**
   * Creates a column from an array of numbers.
   *
   * @param name the column name
   * @param numbers the values to populate the column with
   * @return a new {@code BigDecimalColumn}
   */
  public static BigDecimalColumn create(String name, Number[] numbers) {
    BigDecimalColumn newColumn = new BigDecimalColumn(name, new ObjectArrayList<>(0));
    for (Number number : numbers) {
      newColumn.append(toBigDecimal(number));
    }
    return newColumn;
  }

  /**
   * Creates a column with the given initial size filled with missing values.
   *
   * @param name the column name
   * @param initialSize the initial number of rows
   * @return a new {@code BigDecimalColumn}
   */
  public static BigDecimalColumn create(String name, int initialSize) {
    BigDecimalColumn column = new BigDecimalColumn(name);
    for (int i = 0; i < initialSize; i++) {
      column.appendMissing();
    }
    return column;
  }

  /**
   * Creates a column from a stream of {@link BigDecimal} values.
   *
   * @param name the column name
   * @param stream the values to populate the column with
   * @return a new {@code BigDecimalColumn}
   */
  public static BigDecimalColumn create(String name, Stream<BigDecimal>stream) {
    ObjectArrayList<BigDecimal> list = new ObjectArrayList<>();
    stream.forEach(list::add);
    return new BigDecimalColumn(name, list);
  }

  /**
   * Creates a new column backed by the provided data.
   *
   * @param name the column name
   * @param data the backing values
   */
  protected BigDecimalColumn(String name, ObjectArrayList<BigDecimal> data) {
    super(BigDecimalColumnType.instance(), name, BigDecimalColumnType.DEFAULT_PARSER);
    setPrintFormatter(BigDecimalColumnFormatter.floatingPointDefault());
    this.data = data;
  }

  /**
   * Creates an empty column with default capacity.
   *
   * @param name the column name
   */
  protected BigDecimalColumn(String name) {
    super(BigDecimalColumnType.instance(), name, BigDecimalColumnType.DEFAULT_PARSER);
    setPrintFormatter(BigDecimalColumnFormatter.floatingPointDefault());
    this.data = new ObjectArrayList<>(DEFAULT_ARRAY_SIZE);
  }

  /**
   * Creates a column from {@link BigDecimal} values.
   *
   * @param name the column name
   * @param arr the values to populate the column with
   * @return a new {@code BigDecimalColumn}
   */
  public static BigDecimalColumn create(String name, BigDecimal... arr) {
    return new BigDecimalColumn(name, new ObjectArrayList<>(arr));
  }

  /**
   * Creates an empty column.
   *
   * @param name the column name
   * @return a new empty {@code BigDecimalColumn}
   */
  public static BigDecimalColumn create(String name) {
    return new BigDecimalColumn(name);
  }

  /** {@inheritDoc} */
  @Override
  public BigDecimalColumn createCol(String name, int initialSize) {
    return create(name, initialSize);
  }

  /** {@inheritDoc} */
  @Override
  public BigDecimalColumn createCol(String name) {
    return create(name);
  }

  /** {@inheritDoc} */
  @Override
  public String getString(int row) {
    final BigDecimal value = getBigDecimal(row);
    return String.valueOf(getPrintFormatter().format(value));
  }

  /** {@inheritDoc} */
  @Override
  public int size() {
    return data.size();
  }

  /** {@inheritDoc} */
  @Override
  public void clear() {
    data.clear();
  }

  /** {@inheritDoc} */
  @Override
  public BigDecimalColumn setMissing(int index) {
    set(index, BigDecimalColumnType.missingValueIndicator());
    return this;
  }

  /** {@inheritDoc} */
  @Override
  public BigDecimal get(int index) {
    BigDecimal result = getBigDecimal(index);
    return isMissingValue(result) ? null : result;
  }

  /**
   * Returns the raw value at the given index, including missing value markers.
   *
   * @param index the row index
   * @return the stored value at {@code index}
   */
  protected BigDecimal getBigDecimal(int index) {
    return data.get(index);
  }

  /** {@inheritDoc} */
  @Override
  public BigDecimalColumn where(Selection selection) {
    return (BigDecimalColumn) super.where(selection);
  }

  /**
   * Returns row indices whose values are not contained in {@code values}.
   *
   * @param values values to exclude
   * @return a selection with all rows not in {@code values}
   */
  public Selection isNotIn(final BigDecimal... values) {
    final Selection results = new BitmapBackedSelection();
    results.addRange(0, size());
    results.andNot(isIn(values));
    return results;
  }

  /**
   * Returns row indices whose values are contained in {@code values}.
   *
   * @param values values to include
   * @return a selection with all rows in {@code values}
   */
  public Selection isIn(final BigDecimal... values) {
    final Selection results = new BitmapBackedSelection();
    final List<BigDecimal> valueList = Arrays.asList(values);
    final List<BigDecimal> filtered = valueList.stream().filter(Objects::nonNull).collect(Collectors.toList());
    final ObjectRBTreeSet<BigDecimal> doubleSet = new ObjectRBTreeSet<>(filtered);
    for (int i = 0; i < size(); i++) {
      BigDecimal val = getBigDecimal(i);
      if (val == null && valueList.contains(null)) {
        results.add(i);
      } else if (val != null && doubleSet.contains(val)) {
        results.add(i);
      }
    }
    return results;
  }

  /** {@inheritDoc} */
  @Override
  public BigDecimalColumn subset(int[] rows) {
    final BigDecimalColumn c = this.emptyCopy();
    for (final int row : rows) {
      c.append(getBigDecimal(row));
    }
    return c;
  }

  /**
   * Returns the numerically distinct values, preserving the first encountered representation of
   * each value in encounter order.
   *
   * <p>Values are deduplicated by their canonical (scale-normalized) form, so {@code 1.0} and
   * {@code 1.00} appear once, using whichever representation was encountered first; missing
   * ({@code null}) is retained as one distinct value.
   *
   * @return a new column containing the distinct values
   */
  @Override
  public BigDecimalColumn unique() {
    final Map<BigDecimal, BigDecimal> values = new LinkedHashMap<>();
    for (int i = 0; i < size(); i++) {
      BigDecimal value = getBigDecimal(i);
      values.putIfAbsent(canonicalValue(value), value);
    }
    final BigDecimalColumn column = BigDecimalColumn.create(name() + " Unique values");
    values.values().forEach(column::append);
    return column;
  }

  /** {@inheritDoc} */
  @Override
  @SuppressWarnings("unchecked")
  public BigDecimalColumn top(int n) {
    ObjectArrayList<BigDecimal> top = new ObjectArrayList<>();
    // parallelQuickSort cannot handle null values, but they make no sense to order anyway to we remove them
    List<BigDecimal> cleaned = data.stream().filter(Objects::nonNull).toList();
    BigDecimal[] values = cleaned.toArray(new BigDecimal[]{});
    ObjectArrays.parallelQuickSort(values, ObjectComparators.OPPOSITE_COMPARATOR);
    for (int i = 0; i < n && i < values.length; i++) {
      top.add(values[i]);
    }
    return new BigDecimalColumn(name() + "[Top " + n + "]", top);
  }

  /** {@inheritDoc} */
  @Override
  public BigDecimalColumn bottom(final int n) {
    ObjectArrayList<BigDecimal> bottom = new ObjectArrayList<>();
    // parallelQuickSort cannot handle null values, but they make no sense to order anyway to we remove them
    List<BigDecimal> cleaned = data.stream().filter(Objects::nonNull).collect(Collectors.toList());
    BigDecimal[] values = cleaned.toArray(new BigDecimal[]{});
    ObjectArrays.parallelQuickSort(values);
    for (int i = 0; i < n && i < values.length; i++) {
      bottom.add(values[i]);
    }
    return new BigDecimalColumn(name() + "[Bottoms " + n + "]", bottom);
  }

  /** {@inheritDoc} */
  @Override
  public BigDecimalColumn lag(int n) {
    final BigDecimal[] dest = new BigDecimal[size()];
    Arrays.fill(dest, BigDecimalColumnType.missingValueIndicator());
    // An offset of the column size or more leaves nothing to copy. Math.abs is avoided since
    // it overflows for Integer.MIN_VALUE.
    if (n < size() && n > -size()) {
      final int srcPos = n >= 0 ? 0 : -n;
      final int destPos = Math.max(n, 0);
      final int length = n >= 0 ? size() - n : size() + n;
      System.arraycopy(data.toArray(new BigDecimal[]{}), srcPos, dest, destPos, length);
    }
    return new BigDecimalColumn(name() + " lag(" + n + ")", new ObjectArrayList<>(dest));
  }

  @Override
  public double getDouble(int index) {
    BigDecimal bd = get(index);
    return bd == null ? Double.NaN : bd.doubleValue();
  }

  /** {@inheritDoc} */
  @Override
  public BigDecimalColumn removeMissing() {
    BigDecimalColumn result = copy();
    result.clear();
    for (BigDecimal v : data) {
      if (!isMissingValue(v)) {
        result.append(v);
      }
    }
    return result;
  }

  /** Adds the given BigDecimal to this column */
  public BigDecimalColumn append(final BigDecimal f) {
    data.add(f);
    return this;
  }

  /**
   * Adds the given float to this column.
   *
   * @param f the float to add
   * @return this column
   */
  public BigDecimalColumn append(final float f) {
    return append(toBigDecimal(f));
  }

  /**
   * Adds the given double to this column.
   *
   * @param d the double to add
   * @return this column
   */
  public BigDecimalColumn append(double d) {
    return append(toBigDecimal(d));
  }

  /**
   * Adds the given int to this column.
   *
   * @param i the int to add
   * @return this column
   */
  public BigDecimalColumn append(int i) {
    data.add(BigDecimal.valueOf(i));
    return this;
  }

  /**
   * Adds the given long to this column.
   *
   * @param l the long to add
   * @return this column
   */
  public BigDecimalColumn append(long l) {
    data.add(BigDecimal.valueOf(l));
    return this;
  }

  /**
   * Converts the given Number to a BigDecimal and adds it to this column.
   *
   * @param val the Number to add
   * @return this column
   */
  public BigDecimalColumn append(Number val) {
    if (val == null) {
      appendMissing();
    } else {
      append(toBigDecimal(val));
    }
    return this;
  }

  /**
   * Converts the given numeric String to a BigDecimal and adds it to this column.
   *
   * @param val the numeric string to add
   * @return this column
   */
  public BigDecimalColumn append(String val) {
    if (val == null) {
      appendMissing();
    } else {
      append(parse(val));
    }
    return this;
  }

  /** {@inheritDoc} */
  @Override
  public BigDecimalColumn append(final Column<BigDecimal> column) {
    Preconditions.checkArgument(
        column.type() == this.type(),
        "Column '%s' has type %s, but column '%s' has type %s.",
        name(),
        type(),
        column.name(),
        column.type());
    final BigDecimalColumn numberColumn = (BigDecimalColumn) column;
    final int size = numberColumn.size();
    for (int i = 0; i < size; i++) {
      append(numberColumn.getBigDecimal(i));
    }
    return this;
  }

  /** {@inheritDoc} */
  @Override
  public BigDecimalColumn append(Column<BigDecimal> column, int row) {
    checkArgument(
        column.type() == this.type(),
        "Column '%s' has type %s, but column '%s' has type %s.",
        name(),
        type(),
        column.name(),
        column.type());
    BigDecimalColumn bdColumn = (BigDecimalColumn) column;
    return append(bdColumn.getBigDecimal(row));
  }

  /** {@inheritDoc} */
  @Override
  public BigDecimalColumn appendMissing() {
    return append(BigDecimalColumnType.missingValueIndicator());
  }

  /** {@inheritDoc} */
  @Override
  public BigDecimalColumn appendObj(Object obj) {
    if (obj == null) {
      return appendMissing();
    }
    if (obj instanceof BigDecimal) {
      return append(((BigDecimal) obj));
    }

    if (obj instanceof Number) {
      return append((Number) obj);
    }

    if (obj instanceof String) {
      return append((String) obj);
    }

    throw new IllegalArgumentException("Could not append " + obj.getClass());
  }

  /** {@inheritDoc} */
  @Override
  public BigDecimalColumn appendCell(final String value) {
    try {
      return append(parse(value));
    } catch (final NumberFormatException e) {
      throw new NumberFormatException(
          "Error adding value to column " + name() + ": " + e.getMessage());
    }
  }

  /** {@inheritDoc} */
  @Override
  public BigDecimalColumn appendCell(final String value, AbstractColumnParser<?> parser) {
    try {
      return append(parseOrMissing(value, parser));
    } catch (final NumberFormatException e) {
      throw new NumberFormatException(
          "Error adding value to column " + name() + ": " + e.getMessage());
    }
  }

  /** {@inheritDoc} */
  @Override
  public String getUnformattedString(final int row) {
    final BigDecimal value = getBigDecimal(row);
    if (BigDecimalColumnType.valueIsMissing(value)) {
      return "";
    }
    return String.valueOf(value);
  }

  /** {@inheritDoc} */
  @Override
  public int valueHash(int rowNumber) {
    BigDecimal value = getBigDecimal(rowNumber);
    BigDecimal canonical = canonicalValue(value);
    return canonical == null ? Integer.MIN_VALUE : canonical.hashCode();
  }

  /** {@inheritDoc} */
  @Override
  public boolean equals(int rowNumber1, int rowNumber2) {
    BigDecimal val1 = getBigDecimal(rowNumber1);
    BigDecimal val2 = getBigDecimal(rowNumber2);
    if (val1 == null && val2 == null) return true;
    return val1 != null && val2 != null && val1.compareTo(val2) == 0;
  }

  /** {@inheritDoc} */
  @Override
  public BigDecimalColumn copy() {
    BigDecimalColumn copy = new BigDecimalColumn(name(), data.clone());
    copy.setPrintFormatter(getPrintFormatter());
    copy.locale = locale;
    return copy;
  }

  /** {@inheritDoc} */
  @Override
  public Iterator<BigDecimal> iterator() {
    return data.iterator();
  }

  /**
   * Returns the values in this column as an array.
   *
   * @return an array containing all values in this column
   */
  public BigDecimal[] asBigDecimalArray() {
    return data.toArray(new BigDecimal[]{});
  }

  /** {@inheritDoc} */
  @Override
  public BigDecimal[] asObjectArray() {
    final BigDecimal[] output = new BigDecimal[size()];
    for (int i = 0; i < size(); i++) {
      if (!isMissing(i)) {
        output[i] = getBigDecimal(i);
      } else {
        output[i] = null;
      }
    }
    return output;
  }

  /** {@inheritDoc} */
  @Override
  public int compare(BigDecimal o1, BigDecimal o2) {
    return compareBigDecimals(o1, o2);
  }

  /** {@inheritDoc} */
  @Override
  public BigDecimalColumn set(int i, BigDecimal val) {
    data.set(i, val);
    return this;
  }

  /**
   * Updates this column where values matching the selection are replaced with the corresponding
   * value from the given column.
   *
   * @param condition predicate to decide which rows to update
   * @param other source column for replacement values
   * @return this column
   */
  public BigDecimalColumn set(Predicate<BigDecimal> condition, NumericColumn<?> other) {
    for (int row = 0; row < size(); row++) {
      if (condition.test(getBigDecimal(row))) {
        set(row, toBigDecimal(other.get(row)));
      }
    }
    return this;
  }

  /** {@inheritDoc} */
  @Override
  public Column<BigDecimal> set(int row, String stringValue, AbstractColumnParser<?> parser) {
    return set(row, parseOrMissing(stringValue, parser));
  }

  /** {@inheritDoc} */
  @Override
  public BigDecimalColumn set(int row, Column<BigDecimal> column, int sourceRow) {
    Preconditions.checkArgument(column.type() == this.type());
    BigDecimalColumn bdColumn = (BigDecimalColumn) column;
    return set(row, bdColumn.getBigDecimal(sourceRow));
  }

  /**
   * Returns a new NumberColumn with only those rows satisfying the predicate
   *
   * @param test the predicate
   * @return a new NumberColumn with only those rows satisfying the predicate
   */
  public BigDecimalColumn filter(Predicate<? super BigDecimal> test) {
    BigDecimalColumn result = BigDecimalColumn.create(name());
    for (int i = 0; i < size(); i++) {
      BigDecimal d = getBigDecimal(i);
      if (d != null && test.test(d)) {
        result.append(d);
      }
    }
    return result;
  }

  /**
   * {@inheritDoc}
   * <p>
   * Returns a byte array representation of the BigDecimal value at the specified row.
   * The byte array is generated from the UTF-8 encoded string representation of the BigDecimal,
   * allowing for variable-length encoding that preserves precision. UTF-8 encoding ensures
   * consistent byte representation across different platforms.
   * </p>
   *
   * @param rowNumber the row number
   * @return UTF-8 encoded byte array representation of the value, or null if the value is null
   */
  @Override
  public byte[] asBytes(int rowNumber) {
    BigDecimal val = getBigDecimal(rowNumber);
    return val == null ? null : val.toString().getBytes(StandardCharsets.UTF_8);
  }

  /**
   * Returns the numerically distinct values as a comparator-backed set.
   *
   * <p>The set uses {@link BigDecimalComparator#compareBigDecimals(BigDecimal, BigDecimal)} rather
   * than {@link BigDecimal#equals(Object)}. Consequently, equality and bulk operations with
   * hash-based sets can be asymmetric, while {@code contains} treats differently scaled numeric
   * equivalents as the same member.
   *
   * @return a null-safe, numerically ordered set retaining the first inserted representation
   */
  @Override
  public Set<BigDecimal> asSet() {
    Set<BigDecimal> values = new TreeSet<>(BigDecimalComparator::compareBigDecimals);
    values.addAll(data);
    return values;
  }

  /** {@inheritDoc} */
  @Override
  public int countUnique() {
    Set<BigDecimal> uniqueElements = new HashSet<>();
    for (int i = 0; i < size(); i++) {
      uniqueElements.add(canonicalValue(getBigDecimal(i)));
    }
    return uniqueElements.size();
  }

  /**
   * Returns whether the supplied value is considered missing.
   *
   * @param value the value to check
   * @return {@code true} if the value is missing, otherwise {@code false}
   */
  public boolean isMissingValue(BigDecimal value) {
    return BigDecimalColumnType.valueIsMissing(value);
  }

  /** {@inheritDoc} */
  @Override
  public boolean isMissing(int rowNumber) {
    return isMissingValue(getBigDecimal(rowNumber));
  }

  /**
   * Compares rows by their exact values. Table sorts use this, placing missing values last in
   * ascending order and first in descending order. Note that {@link #sortAscending()} on the column
   * itself places missing values first.
   *
   * @return a comparator of row indices
   */
  @Override
  public IntComparator rowComparator() {
    return (r1, r2) -> {
      BigDecimal first = getBigDecimal(r1);
      BigDecimal second = getBigDecimal(r2);
      if (first == null || second == null) {
        return Boolean.compare(first == null, second == null);
      }
      return first.compareTo(second);
    };
  }

  /** {@inheritDoc} */
  @Override
  public void sortAscending() {
    data.sort(new BigDecimalComparator());
  }

  /** {@inheritDoc} */
  @Override
  public void sortDescending() {
    data.sort(new BigDecimalComparator().reversed());
  }

  /**
   * Fills this column from an iterator until the iterator is exhausted or the column is full.
   *
   * @param iterator source of values
   * @return this column
   */
  public BigDecimalColumn fillWith(final Iterator<BigDecimal> iterator) {
    for (int r = 0; r < size(); r++) {
      if (!iterator.hasNext()) {
        break;
      }
      set(r, iterator.next());
    }
    return this;
  }

  /**
   * {@inheritDoc}
   *
   * <p>NaN produces a missing value; infinities are rejected with {@link IllegalArgumentException}.
   */
  @Override
  public BigDecimalColumn fillWith(final DoubleIterator iterator) {
    for (int r = 0; r < size(); r++) {
      if (!iterator.hasNext()) {
        break;
      }
      set(r, toBigDecimal(iterator.nextDouble()));
    }
    return this;
  }

  /**
   * {@inheritDoc}
   *
   * <p>NaN produces a missing value; infinities are rejected with {@link IllegalArgumentException}.
   */
  @Override
  public BigDecimalColumn fillWith(final DoubleRangeIterable iterable) {
    DoubleIterator iterator = iterable.iterator();
    for (int r = 0; r < size(); r++) {
      if (!iterator.hasNext()) {
        iterator = iterable.iterator();
        if (!iterator.hasNext()) {
          break;
        }
      }
      set(r, toBigDecimal(iterator.nextDouble()));
    }
    return this;
  }

  /**
   * {@inheritDoc}
   *
   * <p>NaN produces a missing value; infinities are rejected with {@link IllegalArgumentException}.
   * An exception thrown by the supplier ends the fill; an infinite value is rejected.
   */
  @Override
  public BigDecimalColumn fillWith(final DoubleSupplier supplier) {
    for (int r = 0; r < size(); r++) {
      double d;
      try {
        d = supplier.getAsDouble();
      } catch (final Exception e) {
        break;
      }
      set(r, toBigDecimal(d));
    }
    return this;
  }

  /**
   * {@inheritDoc}
   *
   * <p>NaN produces a missing value; infinities are rejected with {@link IllegalArgumentException}.
   */
  @Override
  public BigDecimalColumn fillWith(double d) {
    for (int r = 0; r < size(); r++) {
      set(r, toBigDecimal(d));
    }
    return this;
  }

  /**
   * Fills all rows in this column with the same value.
   *
   * @param d value to write to every row
   * @return this column
   */
  public BigDecimalColumn fillWith(BigDecimal d) {
    for (int r = 0; r < size(); r++) {
      set(r, d);
    }
    return this;
  }

  /**
   * Returns a new LongColumn containing a value for each value in this column, truncating if
   * necessary
   *
   * <p>A narrowing primitive conversion such as this one may lose information about the overall
   * magnitude of a numeric value and may also lose precision and range. Specifically, if the value
   * is too small (a negative value of large magnitude or negative infinity), the result is the
   * smallest representable value of type long.
   *
   * <p>Similarly, if the value is too large (a positive value of large magnitude or positive
   * infinity), the result is the largest representable value of type long.
   *
   * <p>Despite the fact that overflow, underflow, or other loss of information may occur, a
   * narrowing primitive conversion never results in a run-time exception.
   *
   * <p>A missing value in the receiver is converted to a missing value in the result
   */
  @Override
  public LongColumn asLongColumn() {
    LongColumn result = LongColumn.create(name());
    for (BigDecimal d : data) {
      if (BigDecimalColumnType.valueIsMissing(d)) {
        result.appendMissing();
      } else {
        result.append(d.longValue());
      }
    }
    return result;
  }

  /**
   * Returns a new IntColumn containing a value for each value in this column, truncating if
   * necessary.
   *
   * <p>A narrowing primitive conversion such as this one may lose information about the overall
   * magnitude of a numeric value and may also lose precision and range. Specifically, if the value
   * is too small (a negative value of large magnitude or negative infinity), the result is the
   * smallest representable value of type int.
   *
   * <p>Similarly, if the value is too large (a positive value of large magnitude or positive
   * infinity), the result is the largest representable value of type int.
   *
   * <p>Despite the fact that overflow, underflow, or other loss of information may occur, a
   * narrowing primitive conversion never results in a run-time exception.
   *
   * <p>A missing value in the receiver is converted to a missing value in the result
   */
  @Override
  public IntColumn asIntColumn() {
    IntColumn result = IntColumn.create(name());
    for (BigDecimal d : data) {
      if (BigDecimalColumnType.valueIsMissing(d)) {
        result.appendMissing();
      } else {
        result.append(d.intValue());
      }
    }
    return result;
  }

  /**
   * Returns a new ShortColumn containing a value for each value in this column, truncating if
   * necessary.
   *
   * <p>A narrowing primitive conversion such as this one may lose information about the overall
   * magnitude of a numeric value and may also lose precision and range. Specifically, if the value
   * is too small (a negative value of large magnitude or negative infinity), the result is the
   * smallest representable value of type int.
   *
   * <p>Similarly, if the value is too large (a positive value of large magnitude or positive
   * infinity), the result is the largest representable value of type short.
   *
   * <p>Despite the fact that overflow, underflow, or other loss of information may occur, a
   * narrowing primitive conversion never results in a run-time exception.
   *
   * <p>A missing value in the receiver is converted to a missing value in the result
   */
  @Override
  public ShortColumn asShortColumn() {
    ShortColumn result = ShortColumn.create(name());
    for (BigDecimal d : data) {
      if (BigDecimalColumnType.valueIsMissing(d)) {
        result.appendMissing();
      } else {
        result.append(d.shortValue());
      }
    }
    return result;
  }

  /**
   * Returns a new FloatColumn containing a value for each value in this column, truncating if
   * necessary.
   *
   * <p>A narrowing primitive conversion such as this one may lose information about the overall
   * magnitude of a numeric value and may also lose precision and range. Specifically, if the value
   * is too small (a negative value of large magnitude or negative infinity), the result is the
   * smallest representable value of type float.
   *
   * <p>Similarly, if the value is too large (a positive value of large magnitude or positive
   * infinity), the result is the largest representable value of type float.
   *
   * <p>Despite the fact that overflow, underflow, or other loss of information may occur, a
   * narrowing primitive conversion never results in a run-time exception.
   *
   * <p>A missing value in the receiver is converted to a missing value in the result
   */
  @Override
  public FloatColumn asFloatColumn() {
    FloatColumn result = FloatColumn.create(name());
    for (BigDecimal d : data) {
      if (BigDecimalColumnType.valueIsMissing(d)) {
        result.appendMissing();
      } else {
        result.append(d.floatValue());
      }
    }
    return result;
  }

  /**
   * Returns a DoubleColumn with missing positions preserved.
   *
   * @return a new double column
   */
  @Override
  public DoubleColumn asDoubleColumn() {
    DoubleColumn result = DoubleColumn.create(name());
    for (BigDecimal value : data) {
      if (value == null) {
        result.appendMissing();
      } else {
        result.append(value.doubleValue());
      }
    }
    return result;
  }

  /**
   * Converts a Number to BigDecimal with appropriate precision handling.
   * <p>
   * Handles various Number subtypes including:
   * </p>
   * <ul>
   *   <li>BigDecimal - returned as-is (no conversion needed)</li>
   *   <li>Integer, Long, Short, Byte - converted via longValue() for precision</li>
   *   <li>AtomicInteger, AtomicLong - converted via their int/long values</li>
   *   <li>BigInteger - converted directly to BigDecimal</li>
   *   <li>Float - converted from its shortest decimal string</li>
   *   <li>Double and DoubleAccumulator - converted via doubleValue()</li>
   *   <li>Other Number types - converted via doubleValue()</li>
   * </ul>
   *
   * @param number the number to convert
   * @return a BigDecimal corresponding to the number, or null if the input is null
   */
  public static BigDecimal toBigDecimal(Number number) {
    if (number == null) return null;

    // If already a BigDecimal, return it directly without conversion
    if (number instanceof BigDecimal) {
      return (BigDecimal) number;
    }

    // Handle integer types using longValue() for precision
    if (number instanceof Integer
        || number instanceof Long
        || number instanceof Short
        || number instanceof Byte) {
      return BigDecimal.valueOf(number.longValue());
    }

    // Handle atomic integer types
    if (number instanceof AtomicInteger) {
      return BigDecimal.valueOf(((AtomicInteger) number).get());
    }
    if (number instanceof AtomicLong) {
      return BigDecimal.valueOf(((AtomicLong) number).get());
    }

    // Handle BigInteger directly
    if (number instanceof BigInteger) {
      return new BigDecimal((BigInteger) number);
    }

    if (number instanceof Float) {
      float value = number.floatValue();
      if (Float.isNaN(value)) return null;
      if (Float.isInfinite(value)) {
        throw new IllegalArgumentException("Cannot convert infinite value to BigDecimal: " + value);
      }
      return new BigDecimal(Float.toString(value));
    }

    double value = number.doubleValue();
    if (Double.isNaN(value)) return null;
    if (Double.isInfinite(value)) {
      throw new IllegalArgumentException("Cannot convert infinite value to BigDecimal: " + value);
    }
    return BigDecimal.valueOf(value);
  }

  private static BigDecimal canonicalValue(BigDecimal value) {
    if (value == null) return null;
    if (value.compareTo(BigDecimal.ZERO) == 0) return BigDecimal.ZERO;
    return value.stripTrailingZeros();
  }

  private static BigDecimal parseOrMissing(String value, AbstractColumnParser<?> parser) {
    if (parser.isMissing(value)) return null;
    if (parser instanceof BigDecimalParser) {
      return ((BigDecimalParser) parser).parse(value);
    }

    BigDecimal candidate = null;
    try {
      candidate = new BigDecimal(value);
      if (candidate.doubleValue() == parser.parseDouble(value)) {
        return candidate;
      }
    } catch (RuntimeException ignored) {
      // The parser's primary parse method remains authoritative when the optional probe fails.
    }

    Object parsed = parser.parse(value);
    if (parsed == null) return null;
    if (parsed instanceof BigDecimal) return (BigDecimal) parsed;
    if (parsed instanceof Number) return toBigDecimal((Number) parsed);
    throw new IllegalArgumentException(
        "Parser " + parser.getClass().getName() + " returned non-numeric value: " + parsed);
  }

  /**
   * Add all the big decimals in the list to this column
   *
   * @param values a list of values
   * @return this mutated column
   */
  public BigDecimalColumn addAll(List<BigDecimal> values) {
    for (BigDecimal value : values) {
      append(value);
    }
    return this;
  }

  /**
   * Parses a string value into a {@link BigDecimal}.
   *
   * @param val string value to parse
   * @return parsed value
   */
  protected BigDecimal parse(String val) {
    return parser().parse(val);
  }

  protected BigDecimalColumnFormatter getPrintFormatter() {
    return (BigDecimalColumnFormatter)super.getPrintFormatter();
  }

  public void setPrintFormatter(NumberColumnFormatter formatter) {
    if (formatter instanceof BigDecimalColumnFormatter) {
      super.setPrintFormatter(formatter);
    } else {
      throw new IllegalArgumentException("Formatter must be an instance of BigDecimalColumnFormatter");
    }
  }

  /**
   * Sets a formatter specialized for BigDecimal values.
   *
   * @param formatter formatter to use when printing values
   */
  protected void setPrintFormatter(BigDecimalColumnFormatter formatter) {
    super.setPrintFormatter(formatter);
  }

  /**
   * Sets the scale for all non-missing values in this column.
   *
   * @param numDecimals number of decimal places
   * @param roundingMode optional rounding mode; defaults to {@link RoundingMode#HALF_EVEN}
   * @return this column
   */
  public BigDecimalColumn setScale(int numDecimals, RoundingMode... roundingMode) {
    RoundingMode mode = roundingMode.length > 0 ? roundingMode[0] : RoundingMode.HALF_EVEN;
    for (int i = 0; i < size(); i++) {
      BigDecimal val = getBigDecimal(i);
      if (val != null) {
        set(i, val.setScale(numDecimals, mode));
      }
    }
    return this;
  }

  private void assertSameSize(BigDecimalColumn column) {
    checkArgument(size() == column.size(),
        "Columns must have the same size: %s has %s rows, %s has %s rows",
        name(), size(), column.name(), column.size());
  }

  /**
   * Returns a new column with the element-wise sum of this column and the given column.
   * <p>This is an alias for {@link #plus(BigDecimalColumn)} and overloads the {@code +}
   * operator in Groovy.
   * <p>Returns a <strong>new column</strong> and does not modify this column.
   *
   * @param column the column to add
   * @return a new column containing the sum
   * @throws IllegalArgumentException if the columns have different sizes
   */
  public BigDecimalColumn add(BigDecimalColumn column) {
    return plus(column);
  }

  /**
   * Returns a new column with the element-wise sum of this column and the given column.
   * <p>This overloads the {@code +} operator in Groovy ({@code column1 + column2}).
   * <p>Returns a <strong>new column</strong> and does not modify this column.
   * Use {@link #addTo(BigDecimalColumn)} for in-place addition.
   *
   * @param column the column to add
   * @return a new column containing the sum
   * @throws IllegalArgumentException if the columns have different sizes
   */
  public BigDecimalColumn plus(BigDecimalColumn column) {
    assertSameSize(column);
    BigDecimalColumn result = emptyCopy();
    for (int i = 0; i < size(); i++) {
      var orgVal = getBigDecimal(i);
      var addVal = column.getBigDecimal(i);
      if (orgVal == null || addVal == null) {
        result.appendMissing();
      } else {
        result.append(orgVal.add(addVal));
      }
    }
    return result;
  }

  /**
   * Adds the given column to this column in place, mutating this column.
   *
   * @param column the column to add
   * @return this column
   * @throws IllegalArgumentException if the columns have different sizes
   */
  public BigDecimalColumn addTo(BigDecimalColumn column) {
    assertSameSize(column);
    for (int i = 0; i < size(); i++) {
      var orgVal = getBigDecimal(i);
      var addVal = column.getBigDecimal(i);
      if (orgVal == null || addVal == null) {
        setMissing(i);
      } else {
        set(i, orgVal.add(addVal));
      }
    }
    return this;
  }

  /**
   * Returns a new column with the element-wise difference of this column and the given column.
   * <p>Returns a <strong>new column</strong> and does not modify this column.
   * Use {@link #subtractBy(BigDecimalColumn)} for in-place subtraction.
   *
   * @param column the column to subtract
   * @return a new column containing the difference
   * @throws IllegalArgumentException if the columns have different sizes
   */
  public BigDecimalColumn subtract(BigDecimalColumn column) {
    assertSameSize(column);
    BigDecimalColumn result = emptyCopy();
    for (int i = 0; i < size(); i++) {
      var orgVal = getBigDecimal(i);
      var subVal = column.getBigDecimal(i);
      if (orgVal == null || subVal == null) {
        result.appendMissing();
      } else {
        result.append(orgVal.subtract(subVal));
      }
    }
    return result;
  }

  /**
   * Subtracts the given column from this column in place, mutating this column.
   *
   * @param column the column to subtract
   * @return this column
   * @throws IllegalArgumentException if the columns have different sizes
   */
  public BigDecimalColumn subtractBy(BigDecimalColumn column) {
    assertSameSize(column);
    for (int i = 0; i < size(); i++) {
      var orgVal = getBigDecimal(i);
      var subVal = column.getBigDecimal(i);
      if (orgVal == null || subVal == null) {
        setMissing(i);
      } else {
        set(i, orgVal.subtract(subVal));
      }
    }
    return this;
  }

  /**
   * Returns a new column with the element-wise product of this column and the given column.
   * <p>Returns a <strong>new column</strong> and does not modify this column.
   * Use {@link #multiplyBy(BigDecimalColumn)} for in-place multiplication.
   *
   * @param column the column to multiply by
   * @return a new column containing the product
   * @throws IllegalArgumentException if the columns have different sizes
   */
  public BigDecimalColumn multiply(BigDecimalColumn column) {
    assertSameSize(column);
    BigDecimalColumn result = emptyCopy();
    for (int i = 0; i < size(); i++) {
      var orgVal = getBigDecimal(i);
      var mulVal = column.getBigDecimal(i);
      if (orgVal == null || mulVal == null) {
        result.appendMissing();
      } else {
        result.append(orgVal.multiply(mulVal));
      }
    }
    return result;
  }

  /**
   * Multiplies this column by the given column in place, mutating this column.
   *
   * @param column the column to multiply by
   * @return this column
   * @throws IllegalArgumentException if the columns have different sizes
   */
  public BigDecimalColumn multiplyBy(BigDecimalColumn column) {
    assertSameSize(column);
    for (int i = 0; i < size(); i++) {
      var orgVal = getBigDecimal(i);
      var mulVal = column.getBigDecimal(i);
      if (orgVal == null || mulVal == null) {
        setMissing(i);
      } else {
        set(i, orgVal.multiply(mulVal));
      }
    }
    return this;
  }

  /**
   * Returns a new column with the element-wise quotient of this column and the given column.
   * <p>Division uses {@link MathContext#DECIMAL64}. Returns a <strong>new column</strong> and does not
   * modify this column. Use {@link #divideBy(BigDecimalColumn)} for in-place division.
   *
   * @param column the column to divide by
   * @return a new column containing the quotient
   * @throws IllegalArgumentException if the columns have different sizes
   */
  public BigDecimalColumn divide(BigDecimalColumn column) {
    return divide(column, MathContext.DECIMAL64);
  }

  /**
   * Returns a new column containing element-wise quotients using the supplied context.
   *
   * @param column the column to divide by
   * @param context precision and rounding context
   * @return a new quotient column
   * @throws IllegalArgumentException if the columns have different sizes or context is null
   * @throws ArithmeticException if a divisor is zero
   */
  public BigDecimalColumn divide(BigDecimalColumn column, MathContext context) {
    assertSameSize(column);
    checkArgument(context != null, "MathContext is required");
    BigDecimalColumn result = emptyCopy();
    for (int i = 0; i < size(); i++) {
      var orgVal = getBigDecimal(i);
      var divVal = column.getBigDecimal(i);
      if (orgVal == null || divVal == null) {
        result.appendMissing();
      } else {
        result.append(orgVal.divide(divVal, context));
      }
    }
    return result;
  }

  /**
   * Divides this column by the given column in place, mutating this column.
   * <p>Division uses {@link MathContext#DECIMAL64}.
   *
   * @param column the column to divide by
   * @return this column
   * @throws IllegalArgumentException if the columns have different sizes
   */
  public BigDecimalColumn divideBy(BigDecimalColumn column) {
    return divideBy(column, MathContext.DECIMAL64);
  }

  /**
   * Divides this column in place using the supplied context.
   *
   * @param column the column to divide by
   * @param context precision and rounding context
   * @return this mutated column
   * @throws IllegalArgumentException if the columns have different sizes or context is null
   * @throws ArithmeticException if a divisor is zero
   */
  public BigDecimalColumn divideBy(BigDecimalColumn column, MathContext context) {
    assertSameSize(column);
    checkArgument(context != null, "MathContext is required");
    for (int i = 0; i < size(); i++) {
      var orgVal = getBigDecimal(i);
      var divVal = column.getBigDecimal(i);
      if (orgVal == null || divVal == null) {
        setMissing(i);
      } else {
        set(i, orgVal.divide(divVal, context));
      }
    }
    return this;
  }

  /**
   * Returns a new column with the element-wise difference of this column and the given column.
   * <p>This overloads the {@code -} operator in Groovy.
   *
   * @param column the column to subtract
   * @return a new column containing the difference
   * @throws IllegalArgumentException if the columns have different sizes
   */
  public BigDecimalColumn minus(BigDecimalColumn column) {
    return subtract(column);
  }

  /**
   * Returns a new column with the element-wise quotient of this column and the given column,
   * using {@link MathContext#DECIMAL64}. This overloads the {@code /} operator in Groovy.
   *
   * @param column the column to divide by
   * @return a new column containing the quotient
   * @throws IllegalArgumentException if the columns have different sizes
   * @throws ArithmeticException if a divisor is zero
   */
  public BigDecimalColumn div(BigDecimalColumn column) {
    return divide(column);
  }

  /**
   * Returns a new column with every value negated. This overloads unary {@code -} in Groovy.
   *
   * @return a new column; missing values stay missing
   */
  public BigDecimalColumn negative() {
    return combine(BigDecimal.ZERO, (value, zero) -> value.negate(), "-" + name());
  }

  /**
   * Returns a new column with the number added to every value. This overloads {@code +} in Groovy.
   *
   * @param number the number to add; {@code null} and NaN give an all-missing column
   * @return a new column; missing values stay missing
   * @throws IllegalArgumentException if the number is infinite
   */
  public BigDecimalColumn plus(Number number) {
    return combine(toBigDecimal(number), BigDecimal::add, name() + " + " + number);
  }

  /**
   * Returns a new column with the number subtracted from every value. This overloads {@code -} in
   * Groovy.
   *
   * @param number the number to subtract; {@code null} and NaN give an all-missing column
   * @return a new column; missing values stay missing
   * @throws IllegalArgumentException if the number is infinite
   */
  public BigDecimalColumn minus(Number number) {
    return combine(toBigDecimal(number), BigDecimal::subtract, name() + " - " + number);
  }

  /**
   * Returns a new column with every value divided by the number, using
   * {@link MathContext#DECIMAL64}. This overloads {@code /} in Groovy.
   *
   * @param number the divisor; {@code null} and NaN give an all-missing column
   * @return a new column; missing values stay missing
   * @throws IllegalArgumentException if the number is infinite
   * @throws ArithmeticException if the divisor is zero and a value is present
   */
  public BigDecimalColumn div(Number number) {
    return combine(toBigDecimal(number),
        (value, divisor) -> value.divide(divisor, MathContext.DECIMAL64), name() + " / " + number);
  }

  /**
   * Applies {@code +} element-wise with a column whose static type is {@code NumericColumn}. A
   * {@code BigDecimalColumn} gets BigDecimal arithmetic and a {@code BigDecimalColumn} result; other types
   * use Tablesaw's {@code double} arithmetic. Without this overload Groovy would treat the columns as
   * collections.
   *
   * @param column the right-hand column; dynamic Groovy also sends an uncast {@code null} here
   * @return a new {@code BigDecimalColumn} for a {@code BigDecimalColumn} or {@code null} argument,
   *     otherwise a {@code DoubleColumn}
   * @throws IllegalArgumentException if the columns have different sizes
   */
  public NumericColumn<?> plus(NumericColumn<?> column) {
    if (column == null) {
      return plus((Number) null);
    }
    if (column instanceof BigDecimalColumn exact) {
      return plus(exact);
    }
    return add(column);
  }

  /**
   * Applies {@code -} element-wise with a column whose static type is {@code NumericColumn}. A
   * {@code BigDecimalColumn} gets BigDecimal arithmetic and a {@code BigDecimalColumn} result; other types
   * use Tablesaw's {@code double} arithmetic. Without this overload Groovy would treat the columns as
   * collections.
   *
   * @param column the right-hand column; dynamic Groovy also sends an uncast {@code null} here
   * @return a new {@code BigDecimalColumn} for a {@code BigDecimalColumn} or {@code null} argument,
   *     otherwise a {@code DoubleColumn}
   * @throws IllegalArgumentException if the columns have different sizes
   */
  public NumericColumn<?> minus(NumericColumn<?> column) {
    if (column == null) {
      return minus((Number) null);
    }
    if (column instanceof BigDecimalColumn exact) {
      return minus(exact);
    }
    return subtract(column);
  }

  /**
   * Applies {@code /} element-wise with a column whose static type is {@code NumericColumn}. A
   * {@code BigDecimalColumn} gets BigDecimal arithmetic and a {@code BigDecimalColumn} result; other types
   * use Tablesaw's {@code double} arithmetic. Without this overload Groovy would treat the columns as
   * collections.
   *
   * @param column the right-hand column; dynamic Groovy also sends an uncast {@code null} here
   * @return a new {@code BigDecimalColumn} for a {@code BigDecimalColumn} or {@code null} argument,
   *     otherwise a {@code DoubleColumn}
   * @throws IllegalArgumentException if the columns have different sizes
   * @throws ArithmeticException if the argument is a {@code BigDecimalColumn} holding a zero divisor
   */
  public NumericColumn<?> div(NumericColumn<?> column) {
    if (column == null) {
      return div((Number) null);
    }
    if (column instanceof BigDecimalColumn exact) {
      return div(exact);
    }
    return divide(column);
  }

  /**
   * Exists only for Groovy's {@code +} operator, which would otherwise send {@code column + null}
   * to its collection methods. A Java caller passing an {@code Object}-typed value gets the same
   * result. A non-null value needs Groovy on the runtime classpath.
   *
   * @param other {@code null}, or a value to append to a list of this column's values
   * @return an all-missing {@code BigDecimalColumn} for {@code null}, otherwise the collection that
   *     Groovy's {@code plus} returns
   */
  // The cast is safe because Groovy copies the elements into a new collection.
  @SuppressWarnings("unchecked")
  public Object plus(Object other) {
    if (other == null) {
      return plus((Number) null);
    }
    return DefaultGroovyMethods.<Object>plus((Iterable<Object>) (Iterable<?>) this, other);
  }

  /**
   * Exists only for Groovy's {@code -} operator, which would otherwise send {@code column - null}
   * to its collection methods. A Java caller passing an {@code Object}-typed value gets the same
   * result. A non-null value needs Groovy on the runtime classpath.
   *
   * @param other {@code null}, or a value to remove from a list of this column's values
   * @return an all-missing {@code BigDecimalColumn} for {@code null}, otherwise the collection that
   *     Groovy's {@code minus} returns
   */
  public Object minus(Object other) {
    if (other == null) {
      return minus((Number) null);
    }
    return DefaultGroovyMethods.minus(this, other);
  }

  /**
   * Returns a new column with every value multiplied by a {@code Byte}.
   *
   * @param number the factor; {@code null} gives an all-missing column
   * @return a new column; missing values stay missing
   */
  public BigDecimalColumn multiply(Byte number) {
    return combine(toBigDecimal(number), BigDecimal::multiply, name() + " * " + number);
  }

  /**
   * Returns a new column with every value multiplied by a {@code Short}.
   *
   * @param number the factor; {@code null} gives an all-missing column
   * @return a new column; missing values stay missing
   */
  public BigDecimalColumn multiply(Short number) {
    return combine(toBigDecimal(number), BigDecimal::multiply, name() + " * " + number);
  }

  /**
   * Returns a new column with every value multiplied by an {@code Integer}.
   *
   * @param number the factor; {@code null} gives an all-missing column
   * @return a new column; missing values stay missing
   */
  public BigDecimalColumn multiply(Integer number) {
    return combine(toBigDecimal(number), BigDecimal::multiply, name() + " * " + number);
  }

  /**
   * Returns a new column with every value multiplied by a {@code Long}.
   *
   * @param number the factor; {@code null} gives an all-missing column
   * @return a new column; missing values stay missing
   */
  public BigDecimalColumn multiply(Long number) {
    return combine(toBigDecimal(number), BigDecimal::multiply, name() + " * " + number);
  }

  /**
   * Returns a new column with every value multiplied by a {@code Float}.
   *
   * @param number the factor; {@code null} and NaN give an all-missing column
   * @return a new column; missing values stay missing
   * @throws IllegalArgumentException if the number is infinite
   */
  public BigDecimalColumn multiply(Float number) {
    return combine(toBigDecimal(number), BigDecimal::multiply, name() + " * " + number);
  }

  /**
   * Returns a new column with every value multiplied by a {@code Double}.
   *
   * @param number the factor; {@code null} and NaN give an all-missing column
   * @return a new column; missing values stay missing
   * @throws IllegalArgumentException if the number is infinite
   */
  public BigDecimalColumn multiply(Double number) {
    return combine(toBigDecimal(number), BigDecimal::multiply, name() + " * " + number);
  }

  /**
   * Returns a new column with every value multiplied by a {@code BigInteger}.
   *
   * @param number the factor; {@code null} gives an all-missing column
   * @return a new column; missing values stay missing
   */
  public BigDecimalColumn multiply(BigInteger number) {
    return combine(toBigDecimal(number), BigDecimal::multiply, name() + " * " + number);
  }

  /**
   * Returns a new column with every value multiplied by a {@code BigDecimal}.
   *
   * @param number the factor; {@code null} gives an all-missing column
   * @return a new column; missing values stay missing
   */
  public BigDecimalColumn multiply(BigDecimal number) {
    return combine(toBigDecimal(number), BigDecimal::multiply, name() + " * " + number);
  }

  /**
   * Multiplies by a value whose static type is {@code Number}. Unlike the overloads for concrete
   * number types this keeps Tablesaw's {@code double} arithmetic and returns a
   * {@link DoubleColumn}.
   *
   * @param number the factor; {@code null} gives an all-missing column
   * @return a new double column
   */
  @Override
  public DoubleColumn multiply(Number number) {
    if (number == null) {
      return DoubleColumn.create(name() + " * null", size());
    }
    return super.multiply(number);
  }

  /**
   * Multiplies by a column whose static type is {@code NumericColumn}, using Tablesaw's
   * {@code double} arithmetic even when it is a {@code BigDecimalColumn}, since the inherited
   * return type is {@code DoubleColumn}. Use {@link #multiply(BigDecimalColumn)} for an exact
   * product. Dynamic Groovy also sends an uncast {@code column * null} here.
   *
   * @param column the column to multiply by
   * @return a new double column
   * @throws IllegalArgumentException if the column is {@code null} or has a different size
   */
  @Override
  public DoubleColumn multiply(NumericColumn<?> column) {
    checkArgument(column != null,
        "Cannot multiply column %s by null; use multiply((Number) null) for an all-missing column", name());
    return super.multiply(column);
  }

  /** Applies the operation to every present value; a null operand makes every result missing. */
  private BigDecimalColumn combine(BigDecimal operand, BinaryOperator<BigDecimal> operation, String resultName) {
    BigDecimalColumn result = emptyCopy();
    result.setName(resultName);
    for (int i = 0; i < size(); i++) {
      BigDecimal value = getBigDecimal(i);
      if (value == null || operand == null) {
        result.appendMissing();
      } else {
        result.append(operation.apply(value, operand));
      }
    }
    return result;
  }

  /**
   * Applies a transformation function to each non-missing value.
   *
   * @param function the transformation function
   * @return this column
   */
  public BigDecimalColumn apply(Function<BigDecimal, BigDecimal> function) {
    for (int i = 0; i < size(); i++) {
      var val = getBigDecimal(i);
      if (val != null) {
        set(i, function.apply(val));
      }
    }
    return this;
  }


}
