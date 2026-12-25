package se.alipsa.matrix.stats.formula

import groovy.transform.PackageScope

/** Shared immutable smooth specification and normalization rules for formulas and the DSL. */
final class SmoothSpecification {

  private static final String K_OPTION = 'k'
  private static final String BASIS_OPTION = 'bs'
  private static final String TP_BASIS = 'tp'
  private static final String SMOOTH_NAME = 's'
  private static final int MIN_K = 3

  /** Predictor plus k and bs: the maximum number of s()/smooth() arguments. */
  private static final int MAX_SMOOTH_ARGUMENTS = 3

  final FormulaExpression predictor
  final int k
  final String basis

  private SmoothSpecification(FormulaExpression predictor, int k, String basis) {
    this.predictor = predictor
    this.k = k
    this.basis = basis
  }

  /**
   * Recognizes supported smooth function aliases without case sensitivity.
   * @param name function name
   * @return whether the name denotes a smooth
   */
  static boolean isSmooth(String name) {
    name.equalsIgnoreCase(SMOOTH_NAME) || name.equalsIgnoreCase('smooth')
  }

  /**
   * Detects smooth calls recursively in a formula expression.
   * @param expression formula expression to inspect
   * @return whether the expression includes a smooth
   */
  static boolean containsSmooth(FormulaExpression expression) {
    if (expression instanceof FormulaExpression.FunctionCall) {
      return isSmooth(expression.name) || expression.arguments.any { containsSmooth(it) }
    }
    if (expression instanceof FormulaExpression.Binary) {
      return containsSmooth(expression.left) || containsSmooth(expression.right)
    }
    if (expression instanceof FormulaExpression.Unary) {
      return containsSmooth(expression.expression)
    }
    if (expression instanceof FormulaExpression.Grouping) {
      return containsSmooth(expression.expression)
    }
    if (expression instanceof FormulaExpression.NamedArgument) {
      return containsSmooth(expression.expression)
    }
    false
  }

  /**
   * Normalizes all smooths without constructing a basis.
   * @param expression formula expression
   * @param adjustments dimension adjustments collected for a single normalization warning
   * @return expression with canonical smooth function names and explicit k/bs options
   */
  static FormulaExpression normalizeTree(FormulaExpression expression, List<String> adjustments) {
    if (expression instanceof FormulaExpression.FunctionCall) {
      if (isSmooth(expression.name)) {
        return parse(expression, adjustments).asExpression(expression.start, expression.end)
      }
      if (expression.arguments.any { it instanceof FormulaExpression.NamedArgument }) {
        throw new IllegalArgumentException('Named formula arguments are supported only by s()/smooth()')
      }
      return new FormulaExpression.FunctionCall(expression.name,
        expression.arguments.collect { FormulaExpression argument -> normalizeTree(argument, adjustments) },
        expression.start, expression.end)
    }
    if (expression instanceof FormulaExpression.Binary) {
      return new FormulaExpression.Binary(expression.operator, normalizeTree(expression.left, adjustments),
        normalizeTree(expression.right, adjustments), expression.start, expression.end)
    }
    if (expression instanceof FormulaExpression.Unary) {
      return new FormulaExpression.Unary(expression.operator, normalizeTree(expression.expression, adjustments),
        expression.start, expression.end)
    }
    if (expression instanceof FormulaExpression.Grouping) {
      return new FormulaExpression.Grouping(normalizeTree(expression.expression, adjustments), expression.start, expression.end)
    }
    if (expression instanceof FormulaExpression.StringLiteral) {
      throw new IllegalArgumentException(
        "String literal '${expression.value}' at position ${expression.start} is supported only as an s()/smooth() option value")
    }
    expression
  }

  /**
   * Reads a normalized smooth without logging or changing dimensions.
   * @param call canonical smooth call
   * @return its validated specification
   */
  static SmoothSpecification fromCanonical(FormulaExpression.FunctionCall call) {
    parse(call, [])
  }

  private static SmoothSpecification parse(FormulaExpression.FunctionCall call, List<String> adjustments) {
    if (call.arguments.isEmpty() || call.arguments.size() > MAX_SMOOTH_ARGUMENTS) {
      throw new IllegalArgumentException('s() requires a predictor and optional df or k/bs arguments')
    }
    FormulaExpression predictor = call.arguments[0]
    if (predictor instanceof FormulaExpression.NamedArgument || predictor instanceof FormulaExpression.StringLiteral) {
      throw new IllegalArgumentException('s() first argument must be a numeric predictor expression')
    }
    Map<String, FormulaExpression> named = [:]
    BigDecimal df = null
    call.arguments.drop(1).each { FormulaExpression argument ->
      if (argument instanceof FormulaExpression.NamedArgument) {
        if (!(argument.name in [K_OPTION, BASIS_OPTION]) || named.containsKey(argument.name)) {
          throw new IllegalArgumentException("Unknown or duplicate smooth option '${argument.name}'")
        }
        named[argument.name] = argument.expression
      } else if (argument instanceof FormulaExpression.NumberLiteral && df == null) {
        df = positiveDimension(argument.value, 'df')
      } else {
        throw new IllegalArgumentException('s() dimensions must be positive integer literals; use bs="cr" or bs="tp"')
      }
    }
    if (df != null && named.containsKey(K_OPTION)) {
      throw new IllegalArgumentException('s() cannot combine positional df and named k')
    }
    int requested = dimension(df, named[K_OPTION])
    String basis = TP_BASIS
    if (named.containsKey(BASIS_OPTION)) {
      FormulaExpression bs = named[BASIS_OPTION]
      if (!(bs instanceof FormulaExpression.StringLiteral) || !((bs as FormulaExpression.StringLiteral).value in ['cr', TP_BASIS])) {
        throw new IllegalArgumentException('s() bs must be "cr" or "tp"')
      }
      basis = (bs as FormulaExpression.StringLiteral).value
    }
    int k = Math.max(MIN_K, requested)
    if (k != requested) {
      String adjustment = "${call.asFormulaString()} uses k=${k}"
      adjustments << adjustment
    }
    new SmoothSpecification(predictor, k, basis)
  }

  private static int dimension(BigDecimal df, FormulaExpression k) {
    if (df != null) {
      if (df >= Integer.MAX_VALUE) {
        throw new IllegalArgumentException('s() df must be less than 2147483647')
      }
      return df.intValueExact() + 1
    }
    if (k == null) {
      return 10
    }
    if (!(k instanceof FormulaExpression.NumberLiteral)) {
      throw new IllegalArgumentException('s() k must be a positive integer literal')
    }
    BigDecimal value = positiveDimension(k.value, K_OPTION)
    if (value > Integer.MAX_VALUE) {
      throw new IllegalArgumentException('s() k must be at most 2147483647')
    }
    value.intValueExact()
  }

  private static BigDecimal positiveDimension(BigDecimal value, String name) {
    if (value <= 0 || value.stripTrailingZeros().scale() > 0) {
      throw new IllegalArgumentException("s() ${name} must be a positive integer")
    }
    value
  }

  @PackageScope
  FormulaExpression.FunctionCall asExpression(int start, int end) {
    new FormulaExpression.FunctionCall(SMOOTH_NAME, [predictor,
      new FormulaExpression.NamedArgument(K_OPTION, new FormulaExpression.NumberLiteral(k as BigDecimal, "${k}", start, end), start, end),
      new FormulaExpression.NamedArgument(BASIS_OPTION, new FormulaExpression.StringLiteral(basis, start, end), start, end)], start, end)
  }
}
