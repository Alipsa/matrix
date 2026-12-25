package se.alipsa.matrix.stats.formula

import se.alipsa.matrix.core.Matrix

/** Frozen formula, factor levels and contrasts used to encode prediction batches without refitting. */
final class FittedDesign {

  final NormalizedFormula formula
  private final Map<String, List<String>> factorLevels
  private final Map<String, ContrastType> contrasts
  private final ContrastType defaultContrast
  final Map<String, SmoothBasis> smooths
  final List<String> predictorNames

  /**
   * Captures a fitted design's encoding configuration.
   * @param formula resolved training formula, with dot expansion already completed
   * @param factorLevels training categorical levels, in contrast order
   * @param contrasts explicitly selected training contrasts
   * @param defaultContrast default training contrast
   * @param predictorNames expanded training columns in coefficient order, excluding intercept
   * @param smooths frozen smooth bases keyed by canonical term label, default empty
   */
  FittedDesign(NormalizedFormula formula, Map<String, List<String>> factorLevels,
               Map<String, ContrastType> contrasts, ContrastType defaultContrast, List<String> predictorNames,
               Map<String, SmoothBasis> smooths = [:]) {
    this.smooths = Map.copyOf(smooths)
    this.formula = formula
    this.factorLevels = Collections.unmodifiableMap(factorLevels.collectEntries { String name, List<String> levels ->
      [(name): List.copyOf(levels)]
    })
    this.contrasts = Map.copyOf(contrasts)
    this.defaultContrast = defaultContrast
    this.predictorNames = List.copyOf(predictorNames)
  }

  /**
   * Encodes new predictor rows using the training column configuration.
   * @param newData predictor data; the response column is not required
   * @return expanded predictor matrix in the training column order
   */
  Matrix transform(Matrix newData) {
    if (newData == null) {
      throw new IllegalArgumentException('Prediction data cannot be null')
    }
    validatePredictionValues(newData)
    DesignMatrixBuilder builder = new DesignMatrixBuilder(newData, [:], contrasts, defaultContrast, factorLevels, smooths)
    DesignMatrixBuilder.DesignMatrix encoded = builder.build(formula)
    if (encoded.predictorNames != predictorNames) {
      throw new IllegalArgumentException(
        "Prediction columns do not match the fitted design: expected ${predictorNames} but new data produced ${encoded.predictorNames}")
    }
    encoded.data
  }

  /**
   * Rejects non-finite numbers and non-numeric strings in the formula's numeric predictor
   * columns before encoding, so prediction fails with the offending column and row instead of
   * an opaque conversion error deep in the design builder. Columns the formula does not use
   * (identifiers, a response column, unused measurements) are not validated.
   * @param newData prediction rows
   */
  private void validatePredictionValues(Matrix newData) {
    for (String name : FormulaSupport.collectPredictorVariables(formula)) {
      if (!newData.columnNames().contains(name)) {
        continue
      }
      List<?> values = newData.column(name)
      boolean factorColumn = factorLevels.containsKey(name)
      for (int row = 0; row < values.size(); row++) {
        Object value = values.get(row)
        if (value == null) {
          continue
        }
        if (value instanceof Number) {
          if (!Double.isFinite(((Number) value).doubleValue())) {
            throw new IllegalArgumentException(
              "Prediction column '${name}' has non-finite value '${value}' at row ${row}")
          }
        } else if (!factorColumn && value instanceof CharSequence) {
          try {
            new BigDecimal(value.toString().trim())
          } catch (NumberFormatException nfe) {
            throw new IllegalArgumentException(
              "Prediction column '${name}' has non-numeric value '${value}' at row ${row}; the fitted column is numeric", nfe)
          }
        }
      }
    }
  }
}
