import java.lang.reflect.Method
import java.util.concurrent.Callable
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.ThreadFactory
import java.util.concurrent.TimeUnit

/**
 * Standalone Derby network server launcher for forked-process integration tests.
 * Picks ephemeral loopback ports (never 1527), retries up to 10 attempts, captures
 * asynchronous bind-failure log lines, probes {@code ping()} with bounded per-call
 * timeouts on fresh daemon executors, prints {@code READY <port>} only after a clean
 * successful ping, then waits for stdin EOF before bounded shutdown and exit 0.
 * Derby classes are loaded reflectively because the server class itself is compiled
 * on the Derby-free test classpath and run with the server-only Derby classpath.
 */
class DerbyServerMain {

  private static final String HOST = '127.0.0.1'
  private static final String SERVER_CONTROL_CLASS = 'org.apache.derby.drda.NetworkServerControl'
  private static final String BIND_PORT_MESSAGE = 'Could not listen on port'
  private static final String BIND_EXCEPTION = 'BindException'
  private static final String NEWLINE = '\n'
  private static final String THREAD_PING = 'derby-ping'
  private static final String THREAD_SHUTDOWN = 'derby-shutdown'
  private static final int RESERVED_PORT = 1527
  private static final int MAX_ATTEMPTS = 10
  private static final int PROBE_TIMEOUT_SECONDS = 1
  private static final int SHUTDOWN_TIMEOUT_SECONDS = 5
  private static final long READY_TIMEOUT_MS = 10_000L
  private static final long POLL_PAUSE_MS = 100L

  /**
   * Returns true when a Derby log line indicates a bind failure (including async Derby lines).
   */
  static boolean isBindFailureLogLine(String line) {
    line != null && (line.contains(BIND_PORT_MESSAGE) || line.contains(BIND_EXCEPTION))
  }

  static void main(String[] args) {
    int exitCode = run()
    System.exit(exitCode)
  }

  private static int run() {
    for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
      Map<String, Object> started = startAttempt(attempt)
      Object control = started.control
      if (control != null) {
        System.out.println('READY ' + (started.port as int))
        System.out.flush()
        waitForStdinEof()
        boundedShutdown(control)
        return 0
      }
    }
    System.err.println('Derby network server failed to start after ' + MAX_ATTEMPTS + ' attempts')
    return 1
  }

  private static Map<String, Object> startAttempt(int attempt) {
    int candidatePort = freePort()
    Class<?> controlClass = loadServerControlClass()
    Object server = controlClass.getConstructor(InetAddress, Integer.TYPE)
        .newInstance(InetAddress.getByName(HOST), candidatePort)
    MethodHolder methods = new MethodHolder(controlClass)
    LogCapture capture = new LogCapture()
    PrintWriter logWriter = new PrintWriter(capture, true)
    boolean started = tryStart(server, methods, logWriter, attempt)
    boolean ready = started && pollUntilReady(server, methods, capture)
    if (ready && !hasBindFailure(capture)) {
      return [port: candidatePort, control: server, shutdownMethod: methods.shutdownMethod]
    }
    System.err.println("Derby attempt ${attempt} failed on candidate port ${candidatePort}")
    boundedShutdown(server, methods.shutdownMethod)
    return [:]
  }

  private static boolean tryStart(Object server, MethodHolder methods, PrintWriter logWriter, int attempt) {
    try {
      methods.startMethod.invoke(server, logWriter)
      return true
    } catch (Exception e) {
      Throwable cause = e.cause != null ? e.cause : e
      System.err.println("Derby start threw on attempt ${attempt}: ${cause.message}")
      return false
    }
  }

  private static boolean pollUntilReady(Object server, MethodHolder methods, LogCapture capture) {
    long deadline = System.currentTimeMillis() + READY_TIMEOUT_MS
    while (System.currentTimeMillis() < deadline) {
      if (hasBindFailure(capture)) {
        return false
      }
      boolean pinged = pingOnce(server, methods.pingMethod)
      if (hasBindFailure(capture)) {
        return false
      }
      if (pinged) {
        return true
      }
      Thread.sleep(POLL_PAUSE_MS)
    }
    return false
  }

  private static boolean hasBindFailure(LogCapture capture) {
    return capture.bindFailed || capture.hasBindFailure()
  }

  private static boolean pingOnce(Object server, Method pingMethod) {
    ExecutorService executor = daemonExecutor(THREAD_PING)
    Future<Object> future = null
    try {
      Callable<Object> pingCall = {
        pingMethod.invoke(server)
        return Boolean.TRUE
      } as Callable
      future = executor.submit(pingCall)
      future.get(PROBE_TIMEOUT_SECONDS, TimeUnit.SECONDS)
      return true
    } catch (Exception ignored) {
      return false
    } finally {
      if (future != null) {
        future.cancel(true)
      }
      executor.shutdownNow()
    }
  }

  private static void boundedShutdown(Object server) {
    boundedShutdown(server, loadServerControlClass().getMethod('shutdown'))
  }

  private static void boundedShutdown(Object server, Method shutdownMethod) {
    ExecutorService executor = daemonExecutor(THREAD_SHUTDOWN)
    Future<Object> future = null
    try {
      Callable<Object> shutdownCall = {
        shutdownMethod.invoke(server)
        return Boolean.TRUE
      } as Callable
      future = executor.submit(shutdownCall)
      future.get(SHUTDOWN_TIMEOUT_SECONDS, TimeUnit.SECONDS)
    } catch (Exception e) {
      System.err.println('Derby bounded shutdown did not complete cleanly: ' + e.message)
    } finally {
      if (future != null) {
        future.cancel(true)
      }
      executor.shutdownNow()
    }
  }

  private static ExecutorService daemonExecutor(String threadName) {
    return Executors.newSingleThreadExecutor({ Runnable r ->
      Thread t = new Thread(r, threadName)
      t.daemon = true
      return t
    } as ThreadFactory)
  }

  private static Class<?> loadServerControlClass() {
    Class<?> mainClass = DerbyServerMain
    return mainClass.classLoader.loadClass(SERVER_CONTROL_CLASS)
  }

  private static int freePort() {
    int port = RESERVED_PORT
    while (port == RESERVED_PORT) {
      ServerSocket socket = new ServerSocket(0, 1, InetAddress.getByName(HOST))
      try {
        port = socket.getLocalPort()
      } finally {
        socket.close()
      }
    }
    return port
  }

  private static void waitForStdinEof() {
    try {
      int value = System.in.read()
      while (value != -1) {
        value = System.in.read()
      }
    } catch (IOException e) {
      System.err.println('Derby server stdin read ended with: ' + e.message)
    }
  }

  /**
   * Cached NetworkServerControl methods for reflective invocation.
   */
  static class MethodHolder {
    final Method startMethod
    final Method pingMethod
    final Method shutdownMethod

    MethodHolder(Class<?> controlClass) {
      this.startMethod = controlClass.getMethod('start', PrintWriter)
      this.pingMethod = controlClass.getMethod('ping')
      this.shutdownMethod = controlClass.getMethod('shutdown')
    }
  }

  /**
   * Thread-safe Writer that records lines and flips volatile bindFailed immediately.
   */
  static class LogCapture extends Writer {

    final List<String> lines = Collections.synchronizedList([])
    volatile boolean bindFailed = false
    private final StringBuilder pending = new StringBuilder()

    @Override
    synchronized void write(char[] cbuf, int off, int len) {
      pending.append(cbuf, off, len)
      String text = pending.substring(0, pending.length())
      int newline = text.indexOf(NEWLINE)
      while (newline >= 0) {
        recordLine(text.substring(0, newline).trim())
        pending.delete(0, newline + 1)
        text = pending.substring(0, pending.length())
        newline = text.indexOf(NEWLINE)
      }
      if (DerbyServerMain.isBindFailureLogLine(text)) {
        bindFailed = true
      }
    }

    boolean hasBindFailure() {
      if (bindFailed) {
        return true
      }
      synchronized (lines) {
        return lines.any { String line -> DerbyServerMain.isBindFailureLogLine(line) }
      }
    }

    @Override
    void flush() {
    }

    @Override
    void close() {
    }

    private void recordLine(String line) {
      if (!line.isEmpty()) {
        lines.add(line)
        if (DerbyServerMain.isBindFailureLogLine(line)) {
          bindFailed = true
        }
        System.err.println(line)
      }
    }
  }
}
