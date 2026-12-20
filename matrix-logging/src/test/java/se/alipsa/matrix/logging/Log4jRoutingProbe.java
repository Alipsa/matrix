package se.alipsa.matrix.logging;

import org.apache.logging.log4j.LogManager;

/** Fresh-JVM probe: deliver the marker before checking the bridge context. */
public final class Log4jRoutingProbe {
  static final String MARKER = "matrix-logging-isolated-routing-marker";

  private Log4jRoutingProbe() { }

  /** Emits a marker, then requires actual SLF4J routing. */
  public static void main(String[] args) {
    LogManager.getLogger(Log4jRoutingProbe.class).error(MARKER);
    Log4jRouting.assertBridge();
  }
}
