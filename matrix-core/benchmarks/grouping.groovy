import se.alipsa.matrix.core.Matrix
import se.alipsa.matrix.core.Stat
import java.lang.management.ManagementFactory

// Run with the main classes, resources, groovy and matrix-groovy-ext on the classpath.
// Each case has 10,000 rows and ten logical numeric keys (zero case: two).
int size = 10_000
Map<String, Closure> cases = [
    integer: { int i -> i % 10 },
    long: { int i -> (i % 10) as Long },
    double: { int i -> (i % 10) as Double },
    mixed: { int i -> i.intdiv(10) % 2 ? (i % 10) as Double : i % 10 },
    decimal: { int i -> BigDecimal.valueOf(i % 10).setScale(i % 3) },
    zero: { int i -> i % 3 == 0 ? -0.0d : (i % 3 == 1 ? 0.0d : 1.0d) }
]
def bean = ManagementFactory.threadMXBean
long thread = Thread.currentThread().threadId()
cases.each { String name, Closure key ->
  Matrix m = Matrix.builder().data(k: (0..<size).collect(key), v: (0..<size).collect { it % 10 }).build()
  [split: { m.split('k') }, groupBy: { Stat.groupBy(m, 'k') }, multi: { Stat.groupBy(m, 'k', 'v') }].each { op, action ->
    15.times { action() }
    long allocated = bean.getThreadAllocatedBytes(thread)
    long start = System.nanoTime()
    30.times { action() }
    long elapsed = System.nanoTime() - start
    long bytes = bean.getThreadAllocatedBytes(thread) - allocated
    println "${name},${op},${elapsed / 30 / 1e6},${bytes.intdiv(30)}"
  }
}
