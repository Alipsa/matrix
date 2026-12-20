package se.alipsa.matrix.logging;

import org.apache.logging.log4j.LogManager;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Routing assertion shared by the smoke test and isolated JVM probe. */
final class Log4jRouting {

  private Log4jRouting() { }

  static void assertBridge() {
    assertEquals("org.apache.logging.slf4j.SLF4JLoggerContext",
        LogManager.getContext(false).getClass().getName(), "Expected Log4j SLF4J bridge context");
  }
}
