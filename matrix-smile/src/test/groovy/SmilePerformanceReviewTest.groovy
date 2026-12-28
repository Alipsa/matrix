import static org.junit.jupiter.api.Assertions.*

import groovy.transform.CompileStatic

import org.codehaus.groovy.control.CompilerConfiguration
import org.codehaus.groovy.control.customizers.ASTTransformationCustomizer
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test

import se.alipsa.matrix.core.Matrix
import se.alipsa.matrix.smile.data.SmileFeatures

import java.lang.reflect.Method

/** Opt-in comparison with the actual statically compiled pre-review implementations. */
@Tag('slow')
class SmilePerformanceReviewTest {

  @Test
  void testMillionRowBinningBenchmark() {
    List<Double> values = new ArrayList<>(1000000)
    for (int i = 0; i < 1000000; i++) { values.add((double) i) }
    Matrix data = Matrix.builder().data(x: values).types(Double).build()
    withBaseline('data/SmileFeatures', 'SmileFeatures') { Class<?> previous ->
      Method binning = previous.getMethod('binning', Matrix, String, Integer.TYPE)
      compare('Binning n=1000000 bins=10',
          { binning.invoke(null, data, 'x', 10) as Matrix },
          { SmileFeatures.binning(data, 'x', 10) }) { Matrix before, Matrix after ->
        assertEquals(before.column('x'), after.column('x'))
      }
    }
  }

  @Test
  void testSilhouetteBenchmark() {
    int size = 2000
    double[][] data = new double[size][3]
    int[] labels = new int[size]
    for (int i = 0; i < size; i++) {
      labels[i] = i % 8
      data[i][0] = labels[i] * 10d + (i % 13) * 0.01d
      data[i][1] = (i % 7) * 0.01d
      data[i][2] = (i % 11) * 0.01d
    }
    Class<?> current = SmilePerformanceReviewTest.classLoader.loadClass('se.alipsa.matrix.smile.ml.Silhouette')
    Method score = current.getDeclaredMethod('score', double[][].class, int[].class)
    score.accessible = true
    withBaseline('ml/Silhouette', 'Silhouette') { Class<?> previous ->
      Method oldScore = previous.getDeclaredMethod('score', double[][].class, int[].class)
      oldScore.accessible = true
      compare('Silhouette n=2000 k=8',
          { oldScore.invoke(null, data, labels) as double },
          { score.invoke(null, data, labels) as double }) { double before, double after ->
        assertEquals(before, after, 1e-12d)
      }
    }
  }

  private static void withBaseline(String relativePath, String name, Closure<?> action) {
    String path = "matrix-smile/src/main/groovy/se/alipsa/matrix/smile/${relativePath}.groovy"
    Process process = new ProcessBuilder('git', 'show', "90010062:$path").directory(new File('..')).start()
    String source = process.inputStream.getText('UTF-8')
    assertEquals(0, process.waitFor(), 'Benchmark requires pre-review commit 90010062 in local history')
    String type = "${name}BenchmarkBaseline"
    source = source.replace("class $name {", "class $type {")
    CompilerConfiguration config = new CompilerConfiguration()
    config.addCompilationCustomizers(new ASTTransformationCustomizer(CompileStatic))
    new GroovyClassLoader(SmilePerformanceReviewTest.classLoader, config).withCloseable { GroovyClassLoader loader ->
      action(loader.parseClass(source, "${type}.groovy"))
    }
  }

  private static <T> void compare(String label, Closure<T> previous, Closure<T> current, Closure<?> verify) {
    2.times { verify(previous(), current()) }
    List<Long> beforeTimes = []
    List<Long> afterTimes = []
    5.times { int round ->
      T beforeResult
      T afterResult
      long start
      if (round % 2 == 0) {
        start = System.nanoTime()
        beforeResult = previous()
        beforeTimes.add(System.nanoTime() - start)
        start = System.nanoTime()
        afterResult = current()
        afterTimes.add(System.nanoTime() - start)
      } else {
        start = System.nanoTime()
        afterResult = current()
        afterTimes.add(System.nanoTime() - start)
        start = System.nanoTime()
        beforeResult = previous()
        beforeTimes.add(System.nanoTime() - start)
      }
      verify(beforeResult, afterResult)
    }
    println "$label median previous=${beforeTimes.sort()[2] / 1e6d}ms current=${afterTimes.sort()[2] / 1e6d}ms"
  }

}
