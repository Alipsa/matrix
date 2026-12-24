package se.alipsa.matrix.stats.formula

/**
 * Base type for parsed formula expressions.
 */
abstract class FormulaExpression {
  private static final char DOT_CHAR = '.' as char
  private static final char UNDERSCORE_CHAR = '_' as char
  private static final String DOT_IDENTIFIER = '.'

  final int start
  final int end

  protected FormulaExpression(int start, int end) {
    this.start = start
    this.end = end
  }

  /**
   * Returns the expression using canonical formula syntax.
   *
   * @return a canonical formula representation
   */
  abstract String asFormulaString()

  @Override
  String toString() {
    asFormulaString()
  }

  /**
   * Variable reference, including optional backtick-quoted names.
   */
  static final class Variable extends FormulaExpression {
    final String name
    final boolean quoted

    Variable(String name, boolean quoted, int start, int end) {
      super(start, end)
      this.name = requireNonBlank(name, 'name')
      this.quoted = quoted
    }

    @Override
    String asFormulaString() {
      if (quoted || !isSimpleIdentifier(name)) {
        return "`${name}`"
      }
      name
    }
  }

  /**
   * Dot placeholder used for later model-frame expansion.
   */
  static final class Dot extends FormulaExpression {
    Dot(int start, int end) {
      super(start, end)
    }

    @Override
    String asFormulaString() {
      '.'
    }
  }

  /**
   * Numeric literal used inside formula expressions.
   */
  static final class NumberLiteral extends FormulaExpression {
    final BigDecimal value
    final String sourceText

    NumberLiteral(BigDecimal value, String sourceText, int start, int end) {
      super(start, end)
      this.value = requireNonNullValue(value, 'value')
      this.sourceText = requireNonBlank(sourceText, 'sourceText')
    }

    @Override
    String asFormulaString() {
      sourceText
    }
  }

  /** String literal in named smooth options; serialized with escaped double quotes. */
  static final class StringLiteral extends FormulaExpression {
    final String value

    /**
     * Creates a string literal.
     * @param value decoded literal value
     * @param start source start position
     * @param end source end position
     */
    StringLiteral(String value, int start, int end) {
      super(start, end)
      this.value = requireNonNullValue(value, 'value')
    }

    @Override
    String asFormulaString() {
      String slash = Character.toString(92)
      String quote = Character.toString(34)
      quote + value.replace(slash, slash + slash).replace(quote, slash + quote)
        .replace(Character.toString(10), slash + 'n').replace(Character.toString(13), slash + 'r')
        .replace(Character.toString(9), slash + 't') + quote
    }
  }

  /** Named function argument, restricted by normalization to supported smooth options. */
  static final class NamedArgument extends FormulaExpression {
    final String name
    final FormulaExpression expression

    /**
     * Creates a named argument.
     * @param name argument name
     * @param expression argument value
     * @param start source start position
     * @param end source end position
     */
    NamedArgument(String name, FormulaExpression expression, int start, int end) {
      super(start, end)
      this.name = requireNonBlank(name, 'name')
      this.expression = requireNonNullValue(expression, 'expression')
    }

    @Override
    String asFormulaString() {
      "${name}=${expression.asFormulaString()}"
    }
  }

  /**
   * Function or transform call such as {@code log(x)} or {@code I(x + y)}.
   */
  static final class FunctionCall extends FormulaExpression {
    final String name
    final List<FormulaExpression> arguments

    FunctionCall(String name, List<FormulaExpression> arguments, int start, int end) {
      super(start, end)
      this.name = requireNonBlank(name, 'name')
      this.arguments = copyExpressions(arguments, 'arguments')
    }

    @Override
    String asFormulaString() {
      "${name}(${arguments*.asFormulaString().join(', ')})"
    }
  }

  /**
   * Unary expression such as {@code -1} or {@code +x}.
   */
  static final class Unary extends FormulaExpression {
    final String operator
    final FormulaExpression expression

    Unary(String operator, FormulaExpression expression, int start, int end) {
      super(start, end)
      this.operator = requireNonBlank(operator, 'operator')
      this.expression = requireNonNullValue(expression, 'expression')
    }

    @Override
    String asFormulaString() {
      String inner = expression instanceof Binary ? "(${expression.asFormulaString()})" : expression.asFormulaString()
      "${operator}${inner}"
    }
  }

  /**
   * Binary operator expression such as addition, interaction, or nesting.
   */
  static final class Binary extends FormulaExpression {
    final String operator
    final FormulaExpression left
    final FormulaExpression right

    Binary(String operator, FormulaExpression left, FormulaExpression right, int start, int end) {
      super(start, end)
      this.operator = requireNonBlank(operator, 'operator')
      this.left = requireNonNullValue(left, 'left')
      this.right = requireNonNullValue(right, 'right')
    }

    @Override
    String asFormulaString() {
      "${formatOperand(left, true)} ${operator} ${formatOperand(right, false)}"
    }

    private String formatOperand(FormulaExpression expression, boolean leftSide) {
      if (expression instanceof Binary) {
        Binary binary = expression as Binary
        int currentPrecedence = FormulaSupport.operatorPrecedence(operator)
        int childPrecedence = FormulaSupport.operatorPrecedence(binary.operator)
        boolean needsParentheses = childPrecedence < currentPrecedence ||
          (!leftSide && operator == '^' && childPrecedence == currentPrecedence)
        if (needsParentheses) {
          return "(${binary.asFormulaString()})"
        }
      }
      expression.asFormulaString()
    }
  }

  /**
   * Parenthesized subexpression that preserves grouping during parsing.
   */
  static final class Grouping extends FormulaExpression {
    final FormulaExpression expression

    Grouping(FormulaExpression expression, int start, int end) {
      super(start, end)
      this.expression = requireNonNullValue(expression, 'expression')
    }

    @Override
    String asFormulaString() {
      "(${expression.asFormulaString()})"
    }
  }

  private static String requireNonBlank(String value, String label) {
    if (value == null || value.isBlank()) {
      throw new IllegalArgumentException("${label} cannot be null or blank")
    }
    value
  }

  private static boolean isSimpleIdentifier(String name) {
    if (name == DOT_IDENTIFIER) {
      return false
    }
    char first = name.charAt(0)
    if (!(Character.isLetter(first) || first == UNDERSCORE_CHAR || first == DOT_CHAR)) {
      return false
    }
    if (first == DOT_CHAR && name.length() > 1 && Character.isDigit(name.charAt(1))) {
      return false
    }
    for (int i = 1; i < name.length(); i++) {
      char value = name.charAt(i)
      if (!(Character.isLetterOrDigit(value) || value == UNDERSCORE_CHAR || value == DOT_CHAR)) {
        return false
      }
    }
    true
  }

  private static <T> T requireNonNullValue(T value, String label) {
    if (value == null) {
      throw new IllegalArgumentException("${label} cannot be null")
    }
    value
  }

  private static List<FormulaExpression> copyExpressions(List<FormulaExpression> expressions, String label) {
    if (expressions == null) {
      throw new IllegalArgumentException("${label} cannot be null")
    }
    if (expressions.any { FormulaExpression expression -> expression == null }) {
      throw new IllegalArgumentException("${label} cannot contain null values")
    }
    List.copyOf(expressions)
  }
}
