package se.alipsa.matrix.arff

/**
 * How DATE attribute values are parsed and formatted.
 */
enum ArffDateMode {

  /**
   * The default: proleptic Gregorian calendar, UTC, {@code Locale.ROOT}, and whole-value matching. Values do not depend on the
   * machine that reads or writes them. UTC writes of ISO years 0 and earlier require an unquoted {@code G} era field.
   */
  UTC,

  /**
   * What {@code weka.core.Attribute} does: the JVM's default time zone and locale, and text after the date is
   * ignored ({@code SimpleDateFormat.parse(String)}). Produces the same {@code Date} instants as Weka on the same
   * machine.
   */
  WEKA

}
