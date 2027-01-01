package export

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable

import se.alipsa.groovy.svg.Svg
import se.alipsa.matrix.chartexport.ChartToJfx

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import javafx.application.Platform

/** Opt-in real native-toolkit validation, run only where a graphical session is available. */
@EnabledIfEnvironmentVariable(named = 'RUN_JAVAFX_SMOKE', matches = 'true')
class JavafxSmokeTest {

  @Test
  void initializesNativeToolkitAndExportsSvg() {
    def failure = new AtomicReference<Throwable>()
    def image = new AtomicReference<Object>()
    def complete = new CountDownLatch(1)
    Runnable export = {
      try {
        def svg = new Svg(100, 100)
        svg.addCircle().cx(50).cy(50).r(20).fill('#336699')
        image.set(ChartToJfx.export(svg))
      } catch (Throwable problem) {
        failure.set(problem)
      } finally {
        complete.countDown()
      }
    }
    // The toolkit can be started once per JVM and never restarted, so it is reused and left running.
    try {
      Platform.startup(export)
    } catch (IllegalStateException ignored) {
      Platform.runLater(export)
    }
    assert complete.await(20, TimeUnit.SECONDS)
    assert failure.get() == null
    assert image.get() != null && !image.get().children.empty
  }
}
