package se.alipsa.matrix.arff

import groovy.transform.PackageScope

/**
 * Quote-aware scanning helpers shared by the ARFF reader: decoding a quoted token and locating characters that sit
 * outside single- or double-quoted tokens. All lookups run the same private scan so there is exactly one quote/escape
 * state machine for these operations.
 */
@PackageScope
final class ArffScanner {

  private static final char BACKSLASH_CHAR = '\\'
  private static final char SINGLE_QUOTE_CHAR = '\''
  private static final char DOUBLE_QUOTE_CHAR = '"'

  private ArffScanner() {
    // Utility class
  }

  /** A decoded quoted token plus the index just past its closing quote. */
  @PackageScope
  static final class QuotedToken {
    final String value
    final int end

    QuotedToken(String value, int end) {
      this.value = value
      this.end = end
    }
  }

  @PackageScope
  static boolean isQuoteChar(char c) {
    c == SINGLE_QUOTE_CHAR || c == DOUBLE_QUOTE_CHAR
  }

  /**
   * Read a quoted token starting at {@code start} (which must hold the opening quote), decoding the escape set emitted
   * by Weka's writer. Returns null when the closing quote is missing.
   */
  @PackageScope
  static QuotedToken readQuotedToken(String text, int start) {
    char quoteChar = text.charAt(start)
    StringBuilder sb = new StringBuilder()
    boolean escape = false
    for (int i = start + 1; i < text.length(); i++) {
      char c = text.charAt(i)
      if (escape) {
        sb.append(ArffEscapes.unescape(c))
        escape = false
        continue
      }
      if (c == BACKSLASH_CHAR) {
        escape = true
        continue
      }
      if (c == quoteChar) {
        return new QuotedToken(sb.toString(), i + 1)
      }
      sb.append(c)
    }
    null
  }

  /**
   * Index of the first {@code target} at or after {@code from} that is outside a quoted token, or -1. Quote state is
   * tracked from the start of {@code text}, so {@code from} is only a lower bound for the returned index.
   */
  @PackageScope
  static int indexOfOutsideQuotes(String text, char target, int from) {
    scan(text, target, from, true, null, false)
  }

  /** Index of the first whitespace outside quotes, or -1. */
  @PackageScope
  static int indexOfWhitespaceOutsideQuotes(String text) {
    scan(text, (char) 0, 0, true, null, false, true)
  }

  /** Indexes of every {@code target} outside quoted tokens, in encounter order. */
  @PackageScope
  static List<Integer> indexesOutsideQuotes(String text, char target) {
    List<Integer> matches = []
    scan(text, target, 0, false, matches, false)
    matches
  }

  /** Index of the last {@code target} outside a quoted token, or -1. */
  @PackageScope
  static int lastIndexOfOutsideQuotes(String text, char target) {
    scan(text, target, 0, false, null, false)
  }

  /** Whether {@code text} opens a quoted token that is never closed. */
  @PackageScope
  static boolean hasUnterminatedQuote(String text) {
    scan(text, SINGLE_QUOTE_CHAR, 0, false, null, true) == 1
  }

  private static int scan(String text, char target, int from, boolean firstOnly,
                          List<Integer> matches, boolean checkQuote, boolean whitespace = false) {
    int last = -1
    boolean inQuote = false
    boolean escape = false
    char quoteChar = 0
    for (int i = 0; i < text.length(); i++) {
      char c = text.charAt(i)
      if (inQuote) {
        if (escape) {
          escape = false
        } else if (c == BACKSLASH_CHAR) {
          escape = true
        } else if (c == quoteChar) {
          inQuote = false
        }
        continue
      }
      if (isQuoteChar(c)) {
        inQuote = true
        quoteChar = c
        continue
      }
      if ((whitespace ? Character.isWhitespace(c) : c == target) && i >= from) {
        if (firstOnly) {
          return i
        }
        last = i
        if (matches != null) {
          matches.add(i)
        }
      }
    }
    checkQuote ? (inQuote ? 1 : 0) : last
  }

}
