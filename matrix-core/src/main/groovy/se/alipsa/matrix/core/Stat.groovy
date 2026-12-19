package se.alipsa.matrix.core

import static ValueConverter.asBigDecimal

import se.alipsa.matrix.core.util.ClassUtils
import se.alipsa.matrix.core.util.Grouping
import se.alipsa.matrix.core.util.Logger
import se.alipsa.matrix.core.util.ValueComparison

import java.math.MathContext
import java.math.RoundingMode

/**
 * Basic functions for simple statistical calculations such as sum, mean, median, variance, standard deviation etc.
 * as well as some basic "overview" functions such as structure (str), summary, frequency.
 *
 * For statistical test functions, see the matrix-stat-tests library
 *
 */
@SuppressWarnings(['JavadocEmptyLastLine', 'MissingBlankLineBeforeAnnotatedField', 'UnnecessaryGString', 'UnnecessaryNullCheckBeforeInstanceOf'])
class Stat {

    private static final Logger log = Logger.getLogger(Stat)
    private static final List<String> PRIMITIVES = ['double', 'float', 'int', 'long', 'short', 'byte']
    private static final BigDecimal DECIMAL_ZERO = 0.0g
    @SuppressWarnings('UnusedPrivateField') // CodeNarc false positive: used as a map key
    private static final String SUMMARY_TYPE = 'Type'
    private static final String LEGACY_GROUP_KEY_SEPARATOR = '_'
    private static final int PERCENT_SCALE = 2
    private static final int PERCENT_BASE = 100
    static final String FREQUENCY_VALUE = 'Value'
    static final String FREQUENCY_FREQUENCY = 'Frequency'
    static final String FREQUENCY_PERCENT = 'Percent'

    static Structure str(Matrix table) {
        Structure map = new Structure()
        def name = table.matrixName == null ? '' : table.matrixName + ', '
        map['Matrix'] = ["${name}${table.rowCount()} observations of ${table.columnCount()} variables".toString()]
        for (colName in table.columnNames()) {
            Class type = table.type(colName)
            if (type == null) {
                type = scanForType(table[colName])
            }
            def vals = [type?.getSimpleName()]
            def endRowIndex = Math.min(3, table.lastRowIndex())
            if (endRowIndex >= 0) {
                def samples = ListConverter.convert(table[colName][0..endRowIndex], String)
                vals.addAll(samples)
            }
            map[colName] = vals
        }
        return map
    }

    static Summary summary(Matrix table) {
        def map = new Summary()
        for (colName in table.columnNames()) {
            def column = table.column(colName)
            def type = table.type(colName)
            if (Number.isAssignableFrom(type) || PRIMITIVES.contains(type.getTypeName())) {
                def summary = addNumericSummary(column, type)
                if (summary != null) {
                    map[colName] = summary
                }
            } else {
                map[colName] = addCategorySummary(column, type)
            }
        }
        return map
    }

    static Summary summary(Column column) {
        def sum = new Summary()
        def colName = column.name
        def type = column.type
        if (Number.isAssignableFrom(type) || PRIMITIVES.contains(type.getTypeName())) {
            def summary = addNumericSummary(column, type)
            if (summary != null) {
                sum[colName] = summary
            }
        } else {
            sum[colName] = addCategorySummary(column, type)
        }
        sum
    }

    // Summary methods return null for null input to preserve the existing API contract.
    @SuppressWarnings('ReturnsNullInsteadOfEmptyCollection')
    static Map<String, Object> addNumericSummary(List<Object> objects, Class<?> type) {
        if (objects == null) {
            log.error("The list of objects for addNumericSummary is null")
            return null
        }
        List<Number> numbers = objects.findAll { it instanceof Number } as List<Number>
        def quarts = quartiles(numbers)
        Map<String, Object> result = [
            SUMMARY_TYPE: type.getSimpleName(),
            'Min': min(numbers),
            '1st Q': quarts[0],
            'Median': median(numbers),
            'Mean': mean(numbers),
            '3rd Q': quarts[1],
            'Max': max(numbers)
        ]
        result
    }

    @SuppressWarnings('DuplicateNumberLiteral')
    static Map<String, Object> addCategorySummary(List<Object> objects, Class<?> type) {
        def freq = frequency(objects)
        if (freq.rowCount() == 0) {
            return [
                SUMMARY_TYPE: type.getSimpleName(),
                'Number of unique values': 0,
                'Most frequent': 'no values'
            ]
        }
        def mostFrequent = freq.subset(FREQUENCY_FREQUENCY) { it == max(freq[FREQUENCY_FREQUENCY]) }

        return [
            SUMMARY_TYPE: type.getSimpleName(),
            'Number of unique values': freq.rowCount(),
            'Most frequent': "${mostFrequent[0, 0]} occurs ${mostFrequent[0, 1]} times (${mostFrequent[0, 2]}%)"
        ]
    }

    /**
     * Sums finite numeric values, ignoring nulls, NaN, and infinities.
     *
     * @param list values to sum
     * @return the sum as a BigDecimal
     */
    static Number sum(List<?> list) {
        def s = 0 as BigDecimal
        for (value in list) {
            if (value instanceof Number) {
                BigDecimal decimal = ValueConverter.asBigDecimal(value)
                if (decimal != null) {
                    s += decimal
                }
            }
        }
        return s
    }

    /**
     * Sums finite numeric values in the requested result type, ignoring nulls, NaN, and infinities.
     *
     * @param list values to sum
     * @param type requested result type
     * @return the sum converted to type
     * @throws IllegalArgumentException if the sum exceeds the requested integer type range
     */
    static <T> T sum(List<?> list, Class<T> type) {
        BigDecimal s = DECIMAL_ZERO
        for (value in list) {
            if (value instanceof Number) {
                BigDecimal decimal = ValueConverter.asBigDecimal(value)
                if (decimal != null) {
                    s += decimal
                }
            }
        }
        return ValueConverter.convert(s, type)
    }

    /**
     * Sums finite numeric cells without narrowing to the declared column type.
     * @param matrix source data
     * @param columnNames selected columns; defaults to all columns
     * @return BigDecimal sums, or null for nonnumeric columns
     */
    static List<Number> sum(Matrix matrix, String... columnNames) {
        List<Number> sums = []
        List<String> columns
        if (columnNames.length == 0) {
            columns = matrix.columnNames()
        } else {
            columns = columnNames as List<String>
        }
        for (columnName in columns) {
            Column column = matrix.column(columnName)
            Class type = ClassUtils.primitiveWrapper(matrix.type(columnName))
            if (Number.isAssignableFrom(type)) {
                sums.add(sum(column))
            } else {
                log.info("${matrix.matrixName}: $columnName is not a Numeric column but of type ${type.simpleName}")
                sums.add(null)
            }
        }
        return sums
    }

    /**
     * Sums selected numeric columns without integer overflow.
     * @param matrix source data
     * @param columnIndices selected column range
     * @return BigDecimal sums, or null for nonnumeric columns
     */
    static List<Number> sum(Matrix matrix, IntRange columnIndices) {
        return sum(matrix, columnIndices as List)
    }

    /**
     * Sums selected numeric columns without integer overflow.
     * @param matrix source data
     * @param columnIndices selected column positions
     * @return BigDecimal sums, or null for nonnumeric columns
     */
    static List<Number> sum(Matrix matrix, List<Integer> columnIndices) {
        List<Number> sums = []
        columnIndices.each { colIdx ->
            def column = matrix.column(colIdx)
            Class type = ClassUtils.primitiveWrapper(matrix.type(colIdx))
            if (Number.isAssignableFrom(type)) {
                sums.add(sum(column))
            } else {
                sums << null
            }
        }
        return sums
    }

    static <T extends Number> T sum(List<List<T>> grid, Integer colNum) {
        return sum(grid, [colNum])[0]
    }

    static <T extends Number> T sum(Grid<T> grid, Integer colNum) {
        return sum(grid.data, colNum)
    }

    static <T extends Number> List<T> sum(Grid<T> grid, List<Integer> colNums) {
        return sum(grid.data, colNums)
    }

    static <T extends Number> List<T> sum(List<List<?>> grid, List<Integer> colNums) {
        List<T> s = [0 as T] * colNums.size()
        def value
        int idx
        for (row in grid) {
            idx = 0
            for (colNum in colNums) {
                value = row[colNum]
                if (value instanceof Number) {
                    s[idx] = s[idx] + value as T
                }
                idx++
            }
        }
        return s
    }

    /**
     * summarises each row and return a list of the result.
     *
     * @param m the matrix to summarise
     * @param colNums either a List of numbers or an IntRange
     * @return a list (a column) with the sum of the rows for the columns specified
     */
    static <T extends Number> List<T> sumRows(Matrix m, List<Integer> colNums) {
        List<T> sums = []
        m.each { Row row ->
            sums << (sum(row[colNums]) as T)
        }
        sums
    }

    static <T extends Number> List<T> sumRows(Matrix m, String... colNames) {
        List<T> sums = []
        String[] cols = resolveColumns(m, colNames) as String[]
        m.each { row ->
            sums << (sum(row.subList(cols)) as T)
        }
        sums
    }

    /**
     * Enable expressions such as <code>table.addColumn('total', sumRows(table[1..23]))</code>
     * @param columns a list of columns to summarize by row
     * @return a list of numbers with sums for each row
     */
    static <T extends Number> List<T> sumRows(List<List<?>> columns) {
        def sums = []
        columns.transpose().each {
            sums << sum(it as List<?>)
        }
        sums
    }

    static Matrix countBy(Matrix table, String groupBy) {
        Map<?, Matrix> groups = table.split(groupBy)
        List<List<?>> counts = []
        groups.each {
            counts.add([it.key, it.value.rowCount()])
        }
        Matrix.builder()
            .matrixName("${table.matrixName} - counts by $groupBy")
            .columnNames([groupBy, "${groupBy}_count".toString()])
            .rows(counts)
            .types([table.type(groupBy), Integer])
            .build()
    }

    static Matrix sumBy(Matrix table, String sumColumn, String groupBy) {
        Matrix sums = funBy(table, sumColumn, groupBy, Stat.&sum, BigDecimal)
        sums.setMatrixName("${table.matrixName}-sums by $groupBy")
        return sums
    }

    static Matrix meanBy(Matrix table, String meanColumn, String groupBy, int scale = 9) {
        Matrix means = funBy(table, meanColumn, groupBy, Stat.&mean, BigDecimal)
        means = means.apply(meanColumn) { BigDecimal it ->
            it?.setScale(scale, RoundingMode.HALF_UP)
        }
        means.setMatrixName("${table.matrixName}-means by $groupBy")
        return means
    }

    static Matrix medianBy(Matrix table, String medianColumn, String groupBy) {
        def sorted = table.clone().orderBy(medianColumn)
        Matrix medians = funBy(sorted, medianColumn, groupBy, Stat.&median, BigDecimal)
        medians.setMatrixName("${table.matrixName ?: ''}-medians by $groupBy")
        return medians
    }

    /**
     * Splits the table into separate sub-matrices, one for each unique combination
     * of values in the named columns. Returns a {@link GroupedMatrix} with structured
     * {@code List<?>} compound keys for type-safe access.
     *
     * <p>Use {@link GroupedMatrix#toStringKeyMap()} to obtain the legacy
     * underscore-joined string keys if needed for backward compatibility.</p>
     *
     * Example usage:
     * <pre><code>
     * def ab = Matrix.builder().data(
     *   a: [1, 1, 2, 2, 2, 2, 2],
     *   b: ['A', 'B', 'A', 'B', 'B', 'A', 'B']
     *   )
     *   .types(int, String)
     *   .build()
     * def groups = Stat.groupBy(ab, 'a', 'b')
     * assert 1 == groups.get(1, 'A').rowCount()
     * assert 1 == groups.get(1, 'B').rowCount()
     * assert 2 == groups.get(2, 'A').rowCount()
     * assert 3 == groups.get(2, 'B').rowCount()
     * </code></pre>
     *
     * @param table the Matrix to operate on
     * @param columnNames the name(s) of the column(s) containing the values
     * @return a GroupedMatrix providing structured access to groups
     */
    static GroupedMatrix groupBy(Matrix table, String... columnNames) {
        if (columnNames.length == 0) {
            throw new IllegalArgumentException("At least one column name must be specified to groupBy")
        }
        List<String> groupCols = columnNames as List<String>
        int nRows = table.rowCount()
        int nLevels = groupCols.size()
        int[] colIndices = new int[nLevels]
        for (int i = 0; i < nLevels; i++) {
            colIndices[i] = table.columnIndex(groupCols[i])
            if (colIndices[i] < 0) {
                throw new IllegalArgumentException("Column '${groupCols[i]}' does not exist in the matrix")
            }
        }
        // Cache column references for the hot loop
        List[] cachedColumns = new List[nLevels]
        for (int i = 0; i < nLevels; i++) {
            cachedColumns[i] = table.column(colIndices[i])
        }
        // Build groups by compound key (keys are immutable to protect map integrity)
        Map<List<?>, List<Integer>> keyToRows = Grouping.rowBuckets(
            cachedColumns.toList() as List<List<?>>, nRows)
        // Build sub-matrices
        Map<List<?>, Matrix> groups = [:]
        List<String> cachedColumnNames = table.columnNames()
        List<Class> cachedTypes = table.types()
        for (Map.Entry<List<?>, List<Integer>> entry : keyToRows.entrySet()) {
            groups[entry.key] = Matrix.builder()
                .matrixName(entry.key.collect { String.valueOf(it) }.join(LEGACY_GROUP_KEY_SEPARATOR))
                .columnNames(cachedColumnNames)
                .rows(table.rows(entry.value) as List<List>)
                .types(cachedTypes)
                .build()
        }
        new GroupedMatrix(table, groupCols, groups)
    }

    /**
     * Group a matrix by the specified column names.
     *
     * @param table the Matrix to operate on
     * @param columnNames the column names to group by
     * @return a GroupedMatrix providing structured access to groups
     */
    static GroupedMatrix groupBy(Matrix table, List<String> columnNames) {
        groupBy(table, columnNames as String[])
    }
    /**
     * Splits the table into separate tables, one for each value in groupBy column,
     * then apply the closure to the columnName column.
     *
     * Here is an example of sumBy using funBy:
     * Matrix sums = funBy(table, sumColumn, groupBy, Stat.&sum, BigDecimal)
     *
     * @param table the Matrix to operate on
     * @param columnName the name of the column containing the values
     * @param groupBy the name of the column to split on
     * @param fun the closure to apply to the column values (List<?>)
     * @param columnType the type of list (class) that the closure function returns (e.g. if the closure returns a
     * List<Double> then the columnType should be Double
     * @return a matrix with grouped rows and calculated values
     */
    static Matrix funBy(Matrix table, String columnName, String groupBy, Closure fun, Class<?> columnType) {
        Map<?, Matrix> groups = table.split(groupBy)
        List<List<?>> calculations = []
        groups.each {
            def val = fun(it.value[columnName])
            calculations.add([ it.key,  val])
        }
        Matrix.builder()
            .matrixName("${table.matrixName} - by $groupBy")
            .columnNames([groupBy, columnName])
            .rows(calculations)
            .types([table.type(groupBy), columnType])
            .build()
    }

    static List<BigDecimal> means(Grid grid, int scale = 9) {
        return means(grid.getRowList() as List<List<?>>, scale)
    }

    static List<BigDecimal> means(List<List<?>> rowList, int scale = 9) {
        List<List<?>> columns = Grid.transpose(rowList)
        List<BigDecimal> results = []
        columns.each {
            results << mean(it, scale)
        }
        return results
    }

    static List<BigDecimal> means(List<List<?>> matrix, IntRange colNums) {
        means(matrix, colNums as List<Integer>)
    }

    static List<BigDecimal> means(List<List<?>> matrix, List<Integer> colNums) {
        List<BigDecimal> sums = [DECIMAL_ZERO] * colNums.size()
        List<Integer> ncols = [0] * colNums.size()
        def value
        def idx
        for (row in matrix) {
            idx = 0
            for (colNum in colNums) {
                value = row[colNum]
                if (value != null && value instanceof Number) {
                    BigDecimal decimal = ValueConverter.asBigDecimal(value as Number)
                    if (decimal != null) {
                        sums[idx] = sums[idx] + decimal
                        ncols[idx] = ncols[idx] + 1
                    }
                }
                idx++
            }
        }
        List<BigDecimal> means = []
        for (int i = 0; i < colNums.size(); i++) {
            means << (ncols[i] == 0 ? null : sums[i].divide(ncols[i] as BigDecimal, MathContext.DECIMAL128))
        }
        return means
    }

    @SuppressWarnings('DuplicateNumberLiteral')
    static List<BigDecimal> means(Matrix table, List<String> colNames) {
        // Optimized: use columnar access instead of row iteration
        List<BigDecimal> results = []
        colNames.each { colName ->
            List<?> columnData = table.column(colName)
            BigDecimal sum = DECIMAL_ZERO
            int count = 0
            columnData.each { value ->
                if (value != null && value instanceof Number) {
                    BigDecimal decimal = ValueConverter.asBigDecimal(value)
                    if (decimal != null) {
                        sum += decimal
                        count += 1
                    }
                }
            }
            // Handle division by zero for empty columns or columns with no numeric values
            results << (count == 0 ? null : sum.divide(count as BigDecimal, MathContext.DECIMAL128))
        }
        return results
    }

    /**
     * calculates the mean for each row and return a list of the result.
     *
     * @param m the matrix to use
     * @param colNums either a List of numbers or an IntRange to include
     * @return a list (a column) with the mean of the rows for the columns specified
     */
    static List<BigDecimal> meanRows(Matrix table, List<Integer> columns) {
        List<BigDecimal> means = []
        table.each { row ->
            means << mean(row[columns] as List<?>)
        }
        means
    }
    /**
     * @param m the matrix containing the data
     * @param colNames the names of the columns to include, if omitted, all columns will be included
     * @return a list of the row sums
     */
    static List<BigDecimal> meanRows(Matrix m, String... colNames) {
        List<BigDecimal> means = []
        String[] cols = resolveColumns(m, colNames) as String[]
        m.each { row ->
            means << mean(row.subList(cols))
        }
        means
    }

    /**
     * Enable expressions such as <code>table.addColumn('means', meanRows(table[1..23]))</code>
     * @param columns a list of columns to summarize by row
     * @return a list of numbers with sums for each row
     */
    static <T extends Number> List<T> meanRows(List<List<?>> columns) {
        def means = []
        columns.transpose().each {
            means << mean(it as List<?>)
        }
        means
    }

    /**
     * Computes a mean rounded to fixed decimal places with HALF_UP.
     * @param values array values to average; null entries are skipped
     * @param scale requested decimal places
     * @return rounded mean or null if no eligible values exist
     */
    static BigDecimal mean(BigDecimal[] values, int scale) {
        return mean(values as List<BigDecimal>, scale)
    }

    /**
     * Computes a finite-numeric mean with 34 significant digits (DECIMAL128).
     * @param values numeric array, null and non-numeric/missing values are skipped
     * @return the mean or null if no finite numeric value exists
     */
    static BigDecimal mean(BigDecimal[] values) {
        mean(values as List<BigDecimal>)
    }

    /**
     * Computes a finite-numeric mean with 34 significant digits (DECIMAL128).
     * @param list input values; nonnumeric and non-finite values are skipped
     * @return the mean or null when no finite numeric values exist
     */
    static BigDecimal mean(List<?> list) {
        meanOf(list, null)
    }

    /**
     * Computes a mean rounded to a fixed number of decimal places with HALF_UP.
     * @param list values to average; nonnumeric and non-finite values are skipped
     * @param scale requested decimal places (small values may round to zero)
     * @return rounded mean or null if no eligible values exist
     */
    static BigDecimal mean(List<?> list, int scale) {
        meanOf(list, scale)
    }

    private static BigDecimal meanOf(List<?> list, Integer scale) {
        if (list == null || list.isEmpty()) {
            return null
        }
        BigDecimal sum = BigDecimal.ZERO
        int nVals = 0
        for (value in list) {
            if (value instanceof Number) {
                BigDecimal decimal = ValueConverter.asBigDecimal(value as Number)
                if (decimal != null) {
                    sum += decimal
                    nVals++
                }
            }
        }
        if (nVals == 0) {
            return null
        }
        scale == null
            ? sum.divide(nVals as BigDecimal, MathContext.DECIMAL128)
            : sum.divide(nVals as BigDecimal, scale, RoundingMode.HALF_UP)
    }

    static BigDecimal mean(Matrix table, String colName) {
        return mean(table.column(colName))
    }

    static List<BigDecimal> medians(List<List<?>> matrix, Integer... colNum) {
        return medians(matrix, colNum as List<Integer>)
    }

    static List<BigDecimal> medians(Matrix table, String... colName) {
        return medians(table, colName as List<String>)
    }

    static List<BigDecimal> medians(List<List<?>> matrix, List<Integer> colNums) {
        Map<String, List<Number>> valueList = [:]
        for (List<?> row in matrix) {
            for (Integer colNum in colNums) {
                Object value = row[colNum]
                if (value != null && value instanceof Number) {
                    Number numberValue = value as Number
                    valueList.computeIfAbsent(String.valueOf(colNum), k -> []).add(numberValue)
                }
            }
        }
        List<BigDecimal> medians = new ArrayList<BigDecimal>(colNums.size())
        for (Integer colNum in colNums) {
            List<Number> list = valueList[String.valueOf(colNum)]
            list = list == null ? [] : list.sort() as List<Number>
            BigDecimal m = median(list)
            medians.add(m)
        }

        return medians
    }

    static List<BigDecimal> medians(Matrix table, List<String> colNames) {
        colNames.collect { colName ->
            List<Number> numericValues = table.column(colName).findAll { it instanceof Number } as List<Number>
            median(numericValues)
        }
    }

    /**
     * calculates the mean for each row and return a list of the result.
     *
     * @param m the matrix to use
     * @param colNums either a List of numbers or an IntRange to include
     * @return a list (a column) with the mean of the rows for the columns specified
     */
    static List<BigDecimal> medianRows(Matrix table, List<Integer> columns) {
        List<BigDecimal> medians = []
        table.each { row ->
            medians << median(row.subList(columns) as List<? extends Number>)
        }
        medians
    }

    /**
     * @param m the matrix containing the data
     * @param colNames the names of the columns to include, if omitted, all columns will be included
     * @return a list of the row medians
     */
    static List<BigDecimal> medianRows(Matrix m, String... colNames) {
        List<BigDecimal> medians = []
        String[] cols = resolveColumns(m, colNames) as String[]
        m.each { row ->
            medians << median(row.subList(cols) as List<? extends Number>)
        }
        medians
    }

    /**
     * Enable expressions such as <code>table.addColumn('medians', medianRows(table[1..23]))</code>
     * @param columns a list of columns to summarize by row
     * @return a list of numbers with sums for each row
     */
    static List<BigDecimal> medianRows(List<List<?>> columns) {
        List<BigDecimal> medians = []
        columns.transpose().each {
            medians << median(it as List<?>)
        }
        medians
    }

    @SuppressWarnings('DuplicateNumberLiteral')
    static BigDecimal median(List<?> valueList) {
        if (valueList == null) {
            return null
        }
        List<BigDecimal> vals = []
        valueList.each {
            if (it instanceof Number) {
                BigDecimal decimal = ValueConverter.asBigDecimal(it as Number)
                if (decimal != null) {
                    vals << decimal
                }
            }
        }
        if (vals.isEmpty()) {
            return null
        }
        if (vals.size() == 1) {
            return vals[0]
        }
        vals.sort()
        if (vals.size() % 2 == 0) {
            def index = vals.size() / 2 as int
            BigDecimal val1 = vals[index - 1]
            BigDecimal val2 = vals[index]
            BigDecimal median = (val1 + val2) / 2
            return median
        }
        return vals[vals.size() / 2 as int]
    }

    /**
     * The quartiles of a ranked set of data values are three points which divide the data into exactly four equal parts,
     * each part comprising of quarter data. As Q2 is the median only Q1 and Q3 is returned here
     * @param values a list of numbers to use
     * Uses sorted finite numeric values at indices round((n-1)*p), p=0.25/0.75,
     * with HALF_UP rounding. This is neither nearest-rank nor type-7 interpolation.
     * @return Q1 and Q3, or [null, null] when no finite numeric values exist
     */
    @SuppressWarnings('DuplicateNumberLiteral')
    static  List<Number> quartiles(List<?> values) {
        if (values == null) {
            throw new IllegalArgumentException("The list of values is null.")
        }

        // Rank order the numeric, non-null values
        List<Number> v = values.findAll { it instanceof Number && !ValueComparison.isNonFiniteFloatingPoint(it) } as List<Number>
        v.sort()

        if (v.isEmpty()) {
            return [null, null]
        }

        int q1 = ((v.size() - 1) * 25 / 100).round(0).intValue()
        int q3 = ((v.size() - 1) * 75 / 100).round(0).intValue()

        return [v[q1], v[q3]]
    }

    /**
     * IQR (inter quartile range) is a measure of the spread of the data
     * (3rd quartile - 1st quartile).
     *
     * @param values a list of numbers to use
     * @return the difference between the 3rd and 1st quartile (always positive)
     */
    static Number iqr(List<?> values) {
        def q = quartiles(values)
        if (q[0] == null || q[1] == null) {
            return null
        }
        q[1] - q[0]
    }

    private static void validateComparablePair(Comparable value, Comparable current) {
        if (current != null && (value instanceof Number) != (current instanceof Number)) {
            throw new IllegalArgumentException(
                "Cannot compare ${value.getClass().simpleName} with ${current.getClass().simpleName}; extrema cannot mix Numbers with nonnumeric values")
        }
    }

    /**
     * Finds the minimum among comparable non-null values.
     * @param list input values; non-Comparable and non-finite floating values are skipped
     * @param ignoreNonNumerics false by default; true keeps only Numbers
     * @return extremum or null when no eligible values exist
     * @throws IllegalArgumentException when exactly one value in a compared pair is a Number
     */
    static <T> T min(List<T> list, boolean ignoreNonNumerics = false) {
        def minVal = null
        for (value in list) {
            boolean skip = ValueComparison.isNonFiniteFloatingPoint(value)
            if (ignoreNonNumerics && !(value instanceof Number)) {
                skip = true
            }
            if (value instanceof Comparable && !skip) {
                validateComparablePair(value, minVal as Comparable)
                if (minVal == null || value < minVal) {
                    minVal = value
                }
            }
        }
        return minVal
    }

    static <T extends Comparable> List<T> min(List<List<T>> matrix, Integer colNum, boolean ignoreNonNumerics = false) {
        return min(matrix, [colNum], ignoreNonNumerics)
    }

    /**
     * Finds the minimum in each selected grid column.
     * @param matrix row-oriented input values
     * @param colNums column indices in result order
     * @param ignoreNonNumerics false by default; true keeps only Numbers
     * @return one extremum per column, null for columns with no eligible values
     * @throws IllegalArgumentException when exactly one value in a compared pair is a Number
     */
    static <T extends Comparable> List<T> min(List<List<T>> matrix, List<Integer> colNums, boolean ignoreNonNumerics = false) {
        def value
        def minVal
        List<T> minVals = [null] * colNums.size()
        def idx
        for (row in matrix) {
            idx = 0
            for (colNum in colNums) {
                value = row[colNum]
                boolean skip = ValueComparison.isNonFiniteFloatingPoint(value)
                if (ignoreNonNumerics && !(value instanceof Number)) {
                    skip = true
                }
                if (value instanceof Comparable && !skip) {
                    minVal = minVals[idx]
                    validateComparablePair(value, minVal as Comparable)
                    if (minVal == null || value < minVal) {
                        minVals[idx] = value
                    }
                }
                idx++
            }
        }
        return minVals
    }

    static <T extends Comparable> List<T> min(Matrix table, List<String> colNames, boolean ignoreNonNumerics = false) {
        colNames.collect { colName -> min(table.column(colName) as List<T>, ignoreNonNumerics) }
    }

    /**
     * Finds the maximum among comparable non-null values.
     * @param list input values; non-Comparable and non-finite floating values are skipped
     * @param ignoreNonNumerics false by default; true keeps only Numbers
     * @return extremum or null when no eligible values exist
     * @throws IllegalArgumentException when exactly one value in a compared pair is a Number
     */
    static <T> T max(List<T> list, boolean ignoreNonNumerics = false) {
        def maxVal = null
        for (value in list) {
            boolean skip = ValueComparison.isNonFiniteFloatingPoint(value)
            if (ignoreNonNumerics && !(value instanceof Number)) {
                skip = true
            }
            if (value instanceof Comparable && !skip) {
                validateComparablePair(value, maxVal as Comparable)
                if (maxVal == null || value > maxVal) {
                    maxVal = value
                }
            }
        }
        return maxVal
    }

    static <T extends Comparable> T max(List<List<T>> matrix, Integer colNum, boolean ignoreNonNumerics = false) {
        return max(matrix, [colNum], ignoreNonNumerics)[0]
    }

    /**
     * Finds the maximum in each selected grid column.
     * @param matrix row-oriented input values
     * @param colNums column indices in result order
     * @param ignoreNonNumerics false by default; true keeps only Numbers
     * @return one extremum per column, null for columns with no eligible values
     * @throws IllegalArgumentException when exactly one value in a compared pair is a Number
     */
    static <T extends Comparable> List<T> max(List<List<T>> matrix, List<Integer> colNums, boolean ignoreNonNumerics = false) {
        def value
        def maxVal
        List<T> maxVals = new ArrayList<>(Collections.nCopies(colNums.size(), null))
        def idx
        for (row in matrix) {
            idx = 0
            for (colNum in colNums) {
                value = row[colNum]
                boolean skip = ValueComparison.isNonFiniteFloatingPoint(value)
                if (ignoreNonNumerics && !(value instanceof Number)) {
                    skip = true
                }
                if (value instanceof Comparable && !skip) {
                    maxVal = maxVals[idx]
                    validateComparablePair(value, maxVal as Comparable)
                    if (maxVal == null || value > maxVal) {
                        maxVals[idx] = value
                    }
                }
                idx++
            }
        }
        return maxVals
    }

    static <T extends Comparable> List<T> max(Matrix table, List<String> colNames, boolean ignoreNonNumerics = false) {
        colNames.collect { colName -> max(table.column(colName) as List<T>, ignoreNonNumerics) }
    }

    static <T extends Comparable> T max(Matrix table, String colName) {
        max(table.column(colName) as List<T>)
    }
    static List<BigDecimal> sd(List<List<?>> matrix, boolean isBiasCorrected = true, Integer colNum) {
        return sd(matrix, isBiasCorrected, [colNum])
    }

    /**
     * @param matrix the matrix containing the column to compute
     * @param colNum the column index for the column
     * @param isBiasCorrected - whether or not the variance computation will use the bias-corrected formula
     * @return the standard deviation
     */
    static List<BigDecimal> sd(List<List<?>> matrix, boolean isBiasCorrected = true, List<Integer> colNums) {
        def value
        Map<String, List> numberMap = [:].withDefault { key -> return [] }
        for (row in matrix) {
            for (colNum in colNums) {
                value = row[colNum]
                if (value instanceof Number) {
                    numberMap[String.valueOf(colNum)].add(value)
                }
            }
        }
        def list
        def std
        List<BigDecimal> stds = []
        for (colNum in colNums) {
            list = numberMap[String.valueOf(colNum)]
            std = sd(list, isBiasCorrected)
            stds.add(std)
        }
        return stds
    }

    static List<BigDecimal> sd(Matrix table, List<String> columnNames, boolean isBiasCorrected = true) {
        columnNames.collect { colName -> sd(table.column(colName), isBiasCorrected) }
    }

    static BigDecimal variance(BigDecimal[] values, BigDecimal mean) {
        if (values == null || values.length <= 1) {
            return null
        }
        BigDecimal sum = BigDecimal.ZERO
        for (BigDecimal v : values) {
            BigDecimal diff = v - mean
            sum += diff * diff
        }
        return sum.divide((values.length - 1) as BigDecimal, MathContext.DECIMAL128)
    }

    static BigDecimal variance(BigDecimal[] values, boolean isBiasCorrected = true) {
        return variance(values as List<BigDecimal>, isBiasCorrected)
    }

    static BigDecimal variance(List<?> values, boolean isBiasCorrected = true) {
        if (values == null || values.isEmpty()) {
            return null
        }
        List<BigDecimal> nullFreeNumbers = []
        values.each {
            if (it instanceof Number) {
                BigDecimal decimal = ValueConverter.asBigDecimal(it as Number)
                if (decimal != null) {
                    nullFreeNumbers.add(decimal)
                }
            }
        }
        BigDecimal m = mean(nullFreeNumbers)
        List<BigDecimal> squaredDeviations = []
        nullFreeNumbers.each {
            BigDecimal deviation = it - m
            squaredDeviations.add(deviation * deviation)
        }
        Number sumOfSquares = sum(squaredDeviations)
        Integer size = isBiasCorrected ? nullFreeNumbers.size() - 1 : nullFreeNumbers.size()
        if (size <= 0) {
            return null
        }
        return (sumOfSquares as BigDecimal).divide(size as BigDecimal, MathContext.DECIMAL128)
    }

    static BigDecimal sd(Matrix table, String columnName, boolean isBiasCorrected = true) {
        return sd(table.column(columnName), isBiasCorrected)
    }

    static BigDecimal sd(List<?> values, boolean isBiasCorrected = true) {
        if (values == null || values.isEmpty()) {
            return null
        }
        BigDecimal variance = variance(values, isBiasCorrected)
        if (variance == null) {
            return null
        }
        return variance.sqrt()
    }

    static BigDecimal sdSample(List<?> population) {
        return sd(population, true)
    }

    static BigDecimal sdPopulation(List<?> population) {
        return sd(population, false)
    }

    private static String frequencyLabel(Object key) {
        key instanceof BigDecimal ? (key as BigDecimal).toPlainString() : String.valueOf(key)
    }

    /**
     * Counts values, merging finite numbers by mathematical value.
     * Ambiguous display labels use Number for numeric keys and the runtime type otherwise; remaining collisions
     * receive a numeric suffix so every returned label is distinct.
     * @param column values to count, including null
     * @return value labels, frequencies and percentages in descending frequency order
     */
    static Matrix frequency(List<?> column) {
        Map<Object, Integer> freq = [:]
        column.each { v ->
            Object key = ValueComparison.normalizeKey(v)
            freq[key] = (freq[key] ?: 0) + 1
        }
        int size = column.size()
        List<List<?>> matrix = []
        def percent
        Map<String, Integer> labelCounts = freq.keySet().countBy { Object key -> frequencyLabel(key) }
        Set<String> usedLabels = [] as LinkedHashSet
        for (Map.Entry<Object, Integer> entry : freq.entrySet()) {
            int numOccurrence = entry.getValue()
            percent = (numOccurrence * PERCENT_BASE / size).setScale(PERCENT_SCALE, RoundingMode.HALF_EVEN)
            Object key = entry.key
            String label = frequencyLabel(key)
            if (labelCounts[label] > 1) {
                label = "$label [${key == null ? 'null' : key instanceof Number ? 'Number' : key.getClass().simpleName}]"
            }
            String baseLabel = label
            int suffix = 1
            while (!usedLabels.add(label)) {
                suffix++
                label = "$baseLabel ($suffix)"
            }
            matrix.add([label, numOccurrence, percent])
        }
        Matrix.builder()
            .columnNames([FREQUENCY_VALUE, FREQUENCY_FREQUENCY, FREQUENCY_PERCENT])
            .rows(matrix)
            .types([String, int, BigDecimal])
            .build()
        .orderBy((FREQUENCY_FREQUENCY): true, (FREQUENCY_VALUE): false)
    }

    static Matrix frequency(Matrix table, String columnName) {
        return frequency(table.column(columnName))
    }

    static Matrix frequency(Matrix table, int columnIndex) {
        return frequency(table.column(columnIndex))
    }

    /**
     * This is similar to the table function in R:
     * table(mtcars$vs, mtcars$gear)
     * would be expressed here as
     * table(mtcars, "gear", "vs")
     * i.e. yield:
     * <table>
     *   <thead><tr>
     *      <th align="right">vs</th> <th align="right">3</th>	<th align="right">4</th>	<th align="right">5</th>
     *   </tr></thead>
     *   <tbody align="right">
     *     <tr><td align="right">0</td><td align="right">12</td><td align="right">2</td><td align="right">4</td></tr>
     *     <tr><td align="right">1</td><td align="right">3</td><td align="right">10</td><td align="right">1</td></tr>
     *   </tbody>
     * </table>
     *
     * @param table the Matrix to use
     * @param groupName the name to group (split) the matrix on
     * @param columnName the column name of the column to do a frequency count on
     * @param includeColumnNameCategory add the values for the columnName in a separate column
     * @return a table with one column for the frequency value and each group value as a column
     * with the frequency counts as rows
     */
    static Matrix frequency(Matrix table, String groupName, String columnName, boolean includeColumnNameCategory = true) {
        def groups = table.split(groupName)
        Map<String, List<?>> tbl = [:]
        List<String> categories = frequency(table, columnName).column(FREQUENCY_VALUE) as List<String>
        if (includeColumnNameCategory) {
            tbl[columnName] = categories
        }
        groups.each { groupValue, Matrix group ->
            Map<String, Integer> counts = [:]
            group.column(columnName).each { value ->
                String category = String.valueOf(value)
                counts[category] = (counts[category] ?: 0) + 1
            }
            tbl[String.valueOf(groupValue)] = categories.collect { String category -> counts[category] ?: 0 }
        }
        def nam = (table.getMatrixName() == null || table.getMatrixName().isBlank()) ? groupName : table.getMatrixName() + LEGACY_GROUP_KEY_SEPARATOR + groupName
        return Matrix.builder().data(tbl).matrixName(nam).build()
    }

    /**
     * Allows for various column operations such as multiplying, adding values together etc.
     * Example:
     * <code><pre>
     * List a = [0,1,2,3]
     * List b = [1,2,3,4]
     * def result = Stat.apply(a, b) { x, y ->
     *  x * y
     * }
     * assertIterableEquals([0, 2, 6, 12], result)
     * </pre></code>
     *
     * @param x the first list of values
     * @param y the second list of values
     * @param operation what each element should to with the corresponding element in the other list
     * @return a list containing the result of the operation
     */
    static List apply(List x, List y, Closure operation) {
        int i = 0
        x.collect {
            operation.call(it, y[i++])
        }
    }

    static Class scanForType(Column column) {
        for (def val in column) {
            if (val != null) {
                return val.getClass()
            }
        }
        return null
    }

    private static List<String> resolveColumns(Matrix m, String[] colNames) {
        colNames.length == 0 ? m.columnNames() : colNames as List<String>
    }

}
