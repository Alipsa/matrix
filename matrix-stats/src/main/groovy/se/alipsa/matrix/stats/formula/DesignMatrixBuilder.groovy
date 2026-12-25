package se.alipsa.matrix.stats.formula

import se.alipsa.matrix.core.Matrix
import se.alipsa.matrix.stats.util.LeastSquaresKernel

/**
 * Builds the predictor-side design matrix for a normalized formula.
 * <p>
 * The builder is responsible for turning normalized {@link FormulaTerm} instances into
 * concrete matrix columns, including arithmetic expressions, categorical contrasts,
 * interaction expansion, and special formula helpers such as {@code poly(...)} and
 * {@code s(...)}. It also records the emitted term metadata used by downstream fit
 * methods to understand which columns came from each logical term.
 * <p>
 * When a term expands to no columns, for example because a categorical predictor has
 * only a reference level after filtering, the returned {@link Terms} metadata preserves
 * that dropped-term state even though no predictor column is emitted.
 */
@SuppressWarnings('DuplicateNumberLiteral')
final class DesignMatrixBuilder {

  private final Matrix data
  private final Map<String, List<?>> env
  private final CategoricalEncoder encoder
  private final ExpressionEvaluator evaluator
  private final Map<String, ContrastType> contrastConfig
  private final ContrastType defaultContrast
  private final Map<String, List<String>> trainingLevels = [:]
  private final Map<String, SmoothBasis> smooths = [:]
  private final List<double[]> unpenalizedColumns = []
  private final Map<String, Integer> smoothNameCounts = [:]
  private final Map<String, SmoothBasis> fittedSmooths

  DesignMatrixBuilder(
    Matrix data,
    Map<String, List<?>> env,
    Map<String, ContrastType> contrastConfig,
    ContrastType defaultContrast,
    Map<String, List<String>> fittedLevels = [:],
    Map<String, SmoothBasis> fittedSmooths = null
  ) {
    this.data = data
    this.fittedSmooths = fittedSmooths
    this.env = env
    this.encoder = new CategoricalEncoder(data, fittedLevels)
    this.evaluator = new ExpressionEvaluator(data, env)
    this.contrastConfig = contrastConfig ?: [:]
    this.defaultContrast = defaultContrast ?: ContrastType.TREATMENT
  }

  /**
   * Builds the design matrix and term metadata from a normalized formula.
   *
   * @param formula the normalized formula whose predictor terms should be encoded
   * @return a {@link DesignMatrix} containing the predictor matrix, emitted column names,
   *   and aligned {@link Terms} metadata
   */
  DesignMatrix build(NormalizedFormula formula) {
    unpenalizedColumns.clear()
    smoothNameCounts.clear()
    trainingLevels.clear()
    smooths.clear()
    if (formula.includeIntercept) {
      unpenalizedColumns.add(([1.0d] * data.rowCount()) as double[])
    }
    List<String> predictorNames = []
    List<List<BigDecimal>> predictorColumns = []
    List<Terms.TermInfo> termInfos = []

    List<FormulaTerm> orderedTerms = formula.predictorTerms.toList().sort { FormulaTerm a, FormulaTerm b ->
      a.factors.size() <=> b.factors.size()
    }
    Map<FormulaTerm, Map<String, Boolean>> codings = termCoding(orderedTerms, formula.includeIntercept)
    Map<FormulaTerm, List<ColumnInfo>> prepared = prepareParametricTerms(orderedTerms, codings)
    Set<String> usedNames = []
    prepared.values().each { List<ColumnInfo> columns -> usedNames.addAll(columns*.name) }
    for (FormulaTerm term : orderedTerms) {
      List<ColumnInfo> columns = prepared.containsKey(term) ? prepared[term] : encodeTerm(term, codings[term])
      columns = columns.collect { ColumnInfo column ->
        if (!column.isSmooth) {
          return column
        }
        String name = column.name
        int suffix = 2
        while (!usedNames.add(name)) {
          name = "${column.name}_${suffix++}"
        }
        new ColumnInfo(name, column.values, column.isCategorical, column.factorLevels, true)
      }
      if (columns.isEmpty()) {
        termInfos << new Terms.TermInfo(
          term,
          term.asFormulaString(),
          [],
          false,
          [],
          false,
          true,
          'Term produced no columns'
        )
      } else {
        boolean termIsCategorical = columns.any { ColumnInfo col -> col.isCategorical }
        List<String> allLevels = columns.collectMany { ColumnInfo col -> col.factorLevels }.unique()
        List<String> colNames = columns*.name
        boolean termIsSmooth = columns.any { ColumnInfo col -> col.isSmooth }
        termInfos << new Terms.TermInfo(
          term,
          term.asFormulaString(),
          colNames,
          termIsCategorical,
          allLevels,
          termIsSmooth,
          false,
          null
        )
        for (ColumnInfo col : columns) {
          predictorNames << col.name
          predictorColumns << col.values
        }
      }
    }

    Terms terms = new Terms(formula.response, formula.includeIntercept, termInfos)
    Matrix designMatrix = buildMatrix(predictorNames, predictorColumns)

    new DesignMatrix(designMatrix, predictorNames, terms,
      new FittedDesign(formula, trainingLevels, contrastConfig, defaultContrast, predictorNames, smooths))
  }

  private Map<FormulaTerm, Map<String, Boolean>> termCoding(List<FormulaTerm> orderedTerms, boolean intercept) {
    Set<Set<String>> earlier = new LinkedHashSet<>()
    earlier.add(new LinkedHashSet<String>())
    String fullFactor = null
    if (!intercept) {
      fullFactor = orderedTerms.collectMany { FormulaTerm term -> term.factors }.find { FormulaExpression factor ->
        factor instanceof FormulaExpression.Variable && encoder.isCategorical((factor as FormulaExpression.Variable).name)
      }?.asFormulaString()
    }
    Map<FormulaTerm, Map<String, Boolean>> result = [:]
    for (FormulaTerm term : orderedTerms) {
      Map<String, Boolean> coding = [:]
      Set<String> factors = term.factors*.asFormulaString() as Set<String>
      term.factors.each { FormulaExpression factor ->
        String key = factor.asFormulaString()
        Set<String> margin = new LinkedHashSet<>(factors)
        margin.remove(key)
        coding[key] = key == fullFactor && term == orderedTerms.find { it.factors*.asFormulaString().contains(fullFactor) } ||
          !earlier.any { Set<String> preceding -> preceding.containsAll(margin) }
      }
      result[term] = coding
      earlier.add(factors)
    }
    result
  }

  private Map<FormulaTerm, List<ColumnInfo>> prepareParametricTerms(List<FormulaTerm> terms,
      Map<FormulaTerm, Map<String, Boolean>> codings) {
    Map<FormulaTerm, List<ColumnInfo>> result = [:]
    terms.findAll { FormulaTerm term -> !term.factors.any { SmoothSpecification.containsSmooth(it) } }.each { FormulaTerm term ->
      List<ColumnInfo> columns = encodeTerm(term, codings[term])
      result[term] = columns
      columns.each { ColumnInfo column -> unpenalizedColumns.add(column.values*.doubleValue() as double[]) }
    }
    result
  }

  private List<ColumnInfo> encodeTerm(FormulaTerm term, Map<String, Boolean> coding) {
    if (term.isInteraction()) {
      encodeInteraction(term, coding)
    } else {
      encodeFactor(term.factors[0], coding[term.factors[0].asFormulaString()])
    }
  }

  private List<ColumnInfo> encodeFactor(FormulaExpression factor, boolean indicators) {
    // Special handling for poly(x, n) and s(x) / s(x, df)
    if (factor instanceof FormulaExpression.FunctionCall) {
      FormulaExpression.FunctionCall call = factor as FormulaExpression.FunctionCall
      if (call.name.equalsIgnoreCase('poly')) {
        return encodePoly(call)
      }
      if (SmoothSpecification.isSmooth(call.name)) {
        return encodeSmooth(call)
      }
    }

    String baseName = generateColumnName(factor)

    // Check if this is a simple variable reference to a categorical column
    if (factor instanceof FormulaExpression.Variable) {
      String varName = (factor as FormulaExpression.Variable).name
      if (encoder.isCategorical(varName)) {
        ContrastType contrast = contrastConfig.getOrDefault(varName, defaultContrast)
        Map<String, List<BigDecimal>> encoded = indicators ? encoder.encodeIndicators(varName) : encoder.encode(varName, contrast)
        List<String> levels = encoder.levels(varName)
        trainingLevels[varName] = levels
        if (encoded.isEmpty()) {
          return []
        }
        return encoded.collect { String colName, List<BigDecimal> values ->
          new ColumnInfo(colName, values, true, levels)
        }
      }
    }

    // Numeric expression evaluation
    List<BigDecimal> values = evaluator.evaluate(factor)
    [new ColumnInfo(baseName, values, false, [])]
  }

  private List<ColumnInfo> encodePoly(FormulaExpression.FunctionCall call) {
    if (call.arguments.size() != POLY_ARGUMENTS) {
      throw new IllegalArgumentException("poly() requires exactly 2 arguments, got ${call.arguments.size()}")
    }

    FormulaExpression varExpr = call.arguments[0]
    FormulaExpression degreeExpr = call.arguments[1]

    if (!(degreeExpr instanceof FormulaExpression.NumberLiteral)) {
      throw new IllegalArgumentException('poly() degree must be a numeric literal')
    }

    BigDecimal degreeValue = (degreeExpr as FormulaExpression.NumberLiteral).value
    if (degreeValue.scale() > 0 || degreeValue <= 0) {
      throw new IllegalArgumentException("poly() degree must be a positive integer, got ${degreeValue}")
    }
    int degree = degreeValue.intValue()

    List<BigDecimal> baseValues = evaluator.evaluate(varExpr)
    String baseName = generateColumnName(varExpr)

    List<ColumnInfo> result = []
    for (int d = 1; d <= degree; d++) {
      String colName = "${baseName}_poly${d}"
      List<BigDecimal> values = baseValues*.pow(d)
      result << new ColumnInfo(colName, values, false, [])
    }
    result
  }

  private static final int POLY_ARGUMENTS = 2

  private List<ColumnInfo> encodeSmooth(FormulaExpression.FunctionCall call) {
    SmoothSpecification specification = SmoothSpecification.fromCanonical(call)
    List<BigDecimal> values = evaluator.evaluate(specification.predictor)
    double[] x = values*.doubleValue() as double[]
    String label = call.asFormulaString()
    SmoothBasis fitted = fittedSmooths == null ? SmoothBasis.fit(x, specification.k, specification.basis, linearAlreadyRepresented(x)) : fittedSmooths[label]
    if (fitted == null) {
      throw new IllegalStateException("No frozen smooth basis for '${label}'")
    }
    smooths[label] = fitted
    double[][] basis = fitted.evaluate(x)
    String baseName = generateColumnName(specification.predictor)
    int occurrence = smoothNameCounts.getOrDefault(baseName, 0) + 1
    smoothNameCounts[baseName] = occurrence
    if (occurrence > 1) {
      baseName = "${baseName}_${occurrence}"
    }
    if (fitted.dimension > fitted.rank) {
      double center = (x.sum() as double) / x.length
      unpenalizedColumns.add(x.collect { double value -> value - center } as double[])
    }
    (0..<fitted.dimension).collect { int column ->
      new ColumnInfo("s_${baseName}_${column + 1}", (0..<x.length).collect { int row ->
        BigDecimal.valueOf(basis[row][column])
      }, false, [], true)
    }
  }

  private boolean linearAlreadyRepresented(double[] x) {
    if (unpenalizedColumns.isEmpty()) {
      return false
    }
    double mean = (x.sum() as double) / x.length
    double[] centered = x.collect { double value -> value - mean } as double[]
    double[][] parametric = (0..<x.length).collect { int row ->
      unpenalizedColumns.collect { double[] column -> column[row] } as double[]
    } as double[][]
    def qr = LeastSquaresKernel.factorize(parametric)
    double[] transformed = qr.applyQt(centered)
    double remainder = 0.0d
    for (int i = qr.rank; i < transformed.length; i++) {
      remainder = Math.hypot(remainder, transformed[i])
    }
    double norm = Math.sqrt(centered.sum { double value -> value * value } as double)
    remainder <= 1e-10d * norm
  }

  private List<ColumnInfo> encodeInteraction(FormulaTerm term, Map<String, Boolean> coding) {
    if (term.factors.any { SmoothSpecification.containsSmooth(it) }) {
      throw new IllegalArgumentException("Smooth terms cannot be used in interactions: ${term.asFormulaString()}")
    }
    List<List<ColumnInfo>> factorColumns = []
    for (FormulaExpression factor : term.factors) {
      List<ColumnInfo> cols = encodeFactor(factor, coding[factor.asFormulaString()])
      if (cols.isEmpty()) {
        return []
      }
      if (cols.any { ColumnInfo col -> col.isSmooth }) {
        throw new IllegalArgumentException(
          "Smooth terms cannot be used in interactions: ${term.asFormulaString()}"
        )
      }
      factorColumns << cols
    }

    List<List<Integer>> indexCombos = cartesianProductIndices(factorColumns*.size())

    List<ColumnInfo> result = []
    for (List<Integer> combo : indexCombos) {
      List<String> nameParts = []
      boolean isCategorical = false
      List<String> allLevels = []
      for (int f = 0; f < combo.size(); f++) {
        ColumnInfo col = factorColumns[f][combo[f]]
        nameParts << col.name
        if (col.isCategorical) {
          isCategorical = true
          allLevels.addAll(col.factorLevels)
        }
      }
      String interactionName = nameParts.join(':')

      List<BigDecimal> product = (0..<data.rowCount()).collect { int row ->
        BigDecimal prod = 1.0
        for (int f = 0; f < combo.size(); f++) {
          prod = prod * factorColumns[f][combo[f]].values[row]
        }
        prod
      }
      result << new ColumnInfo(interactionName, product, isCategorical, allLevels.unique())
    }
    result
  }

  private static List<List<Integer>> cartesianProductIndices(List<Integer> sizes) {
    List<List<Integer>> result = [[]]
    for (int size : sizes) {
      List<List<Integer>> newResult = []
      for (int i = 0; i < size; i++) {
        for (List<Integer> existing : result) {
          newResult << [*existing, i]
        }
      }
      result = newResult
    }
    result
  }

  private String generateColumnName(FormulaExpression expression) {
    switch (expression) {
      case FormulaExpression.Variable -> (expression as FormulaExpression.Variable).name
      case FormulaExpression.NumberLiteral -> (expression as FormulaExpression.NumberLiteral).sourceText
      case FormulaExpression.FunctionCall -> generateFunctionName(expression as FormulaExpression.FunctionCall)
      case FormulaExpression.Unary -> {
        FormulaExpression.Unary unary = expression as FormulaExpression.Unary
        String inner = generateColumnName(unary.expression)
        "${unary.operator}${inner}"
      }
      case FormulaExpression.Binary -> generateBinaryName(expression as FormulaExpression.Binary)
      case FormulaExpression.Grouping -> generateColumnName((expression as FormulaExpression.Grouping).expression)
      default -> "expr_${expression.hashCode()}"
    }
  }

  private String generateFunctionName(FormulaExpression.FunctionCall call) {
    String name = call.name.toLowerCase()
    String defaultName = "${name}_${call.arguments.collect { FormulaExpression arg -> generateColumnName(arg) }.join('_')}"
    switch (name) {
      case 'log', 'sqrt', 'exp' -> call.arguments.size() == 1
          ? "${name}_${generateColumnName(call.arguments[0])}"
          : defaultName
      case 'i' -> call.arguments.size() == 1
          ? "I_${generateStructuralName(call.arguments[0])}"
          : defaultName
      default -> defaultName
    }
  }

  private String generateBinaryName(FormulaExpression.Binary binary) {
    String left = generateColumnName(binary.left)
    String right = generateColumnName(binary.right)
    String opName = switch (binary.operator) {
      case '+' -> 'plus'
      case '-' -> 'minus'
      case '*' -> 'times'
      case '/' -> 'div'
      case '^' -> 'pow'
      default -> binary.operator
    }
    "${left}_${opName}_${right}"
  }

  private String generateStructuralName(FormulaExpression expression) {
    String binaryName = generateColumnName(expression)
    // If the binary name is very long, use a hash-based fallback for stability
    if (binaryName.length() > 50) {
      return Integer.toHexString(expression.asFormulaString().hashCode())
    }
    binaryName
  }

  private Matrix buildMatrix(List<String> names, List<List<BigDecimal>> columns) {
    if (names.isEmpty()) {
      List<List> emptyRows = (0..<data.rowCount()).collect { [] }
      return Matrix.builder()
        .rows(emptyRows)
        .build()
    }
    Map<String, List> columnMap = [:]
    for (int i = 0; i < names.size(); i++) {
      columnMap[names[i]] = columns[i]
    }
    Matrix.builder()
      .columnNames(names)
      .columns(columnMap)
      .types(names.collect { BigDecimal } as List<Class>)
      .build()
  }

  static final class DesignMatrix {
    final Matrix data
    final List<String> predictorNames
    final Terms terms
    final FittedDesign fittedDesign

    DesignMatrix(Matrix data, List<String> predictorNames, Terms terms, FittedDesign fittedDesign) {
      this.data = data
      this.predictorNames = List.copyOf(predictorNames)
      this.terms = terms
      this.fittedDesign = fittedDesign
    }
  }

  private static final class ColumnInfo {
    final String name
    final List<BigDecimal> values
    final boolean isCategorical
    final List<String> factorLevels
    final boolean isSmooth

    ColumnInfo(String name, List<BigDecimal> values, boolean isCategorical,
               List<String> factorLevels, boolean isSmooth = false) {
      this.name = name
      this.values = List.copyOf(values)
      this.isCategorical = isCategorical
      this.factorLevels = List.copyOf(factorLevels)
      this.isSmooth = isSmooth
    }
  }
}
