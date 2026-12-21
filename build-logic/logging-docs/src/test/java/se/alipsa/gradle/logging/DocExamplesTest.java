package se.alipsa.gradle.logging;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class DocExamplesTest {
  @TempDir Path work;

  private static List<String> command(String... arguments) throws Exception {
    String java = Path.of(System.getProperty("java.home"), "bin",
        System.getProperty("os.name").startsWith("Windows") ? "java.exe" : "java").toString();
    List<String> command = new ArrayList<>(List.of(java, "-cp",
        Path.of(DocExamplesTest.class.getProtectionDomain().getCodeSource().getLocation().toURI()).toString(),
        ProcessFixture.class.getName()));
    command.addAll(List.of(arguments));
    return command;
  }

  @Test
  void childUsesCurrentJavaHome() throws Exception {
    var result = DocExamples.execute(work, "java-home", command("environment"), Duration.ofSeconds(10));
    assertEquals(0, result.exit());
    assertEquals(System.getProperty("java.home"), result.output().strip());
  }

  @Test
  void timeoutKillsLauncherAndDescendant() throws Exception {
    Path pids = work.resolve("timeout-pids");
    var error = assertThrows(IllegalStateException.class,
        () -> DocExamples.execute(work, "timeout", command(pids.toString()), Duration.ofSeconds(10)));
    try {
      assertTrue(error.getMessage().contains("Timed out:"));
      assertStopped(pids);
    } finally {
      cleanup(pids);
    }
  }

  @Test
  void interruptionKillsLauncherAndDescendant() throws Exception {
    Path pids = work.resolve("interrupted-pids");
    AtomicReference<Throwable> failure = new AtomicReference<>();
    Thread runner = new Thread(() -> {
      try {
        DocExamples.execute(work, "interrupted", command(pids.toString()), Duration.ofMinutes(1));
      } catch (Exception ex) {
        failure.set(ex);
      }
    });
    runner.start();
    try {
      long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
      while (!Files.exists(pids) && System.nanoTime() < deadline) {
        Thread.sleep(20);
      }
      assertTrue(Files.exists(pids), "Process fixture did not start");
      runner.interrupt();
      runner.join(10_000);
      assertFalse(runner.isAlive(), "Interrupted execution did not finish");
      assertInstanceOf(InterruptedException.class, failure.get());
      assertStopped(pids);
    } finally {
      runner.interrupt();
      cleanup(pids);
      runner.join(10_000);
    }
  }

  private static void assertStopped(Path pids) throws Exception {
    assertTrue(Files.exists(pids), "Process fixture did not record its launcher and child");
    var ids = Files.readAllLines(pids);
    assertEquals(2, ids.size());
    for (String id : ids) {
      var handle = ProcessHandle.of(Long.parseLong(id));
      if (handle.isPresent()) {
        handle.get().onExit().get(5, TimeUnit.SECONDS);
        assertFalse(handle.get().isAlive(), "Process survived cleanup: " + id);
      }
    }
  }

  private static void cleanup(Path pids) throws Exception {
    if (Files.exists(pids)) {
      for (String id : Files.readAllLines(pids)) {
        ProcessHandle.of(Long.parseLong(id)).ifPresent(ProcessHandle::destroyForcibly);
      }
    }
  }

  /** A launcher with a long-running child, or an environment-reporting probe. */
  public static class ProcessFixture {
    /** Runs the requested subprocess fixture. */
    public static void main(String[] args) throws Exception {
      if (args[0].equals("environment")) {
        System.out.println(System.getenv("JAVA_HOME"));
      } else if (args[0].equals("sleep")) {
        Thread.sleep(60_000);
      } else {
        Process child = new ProcessBuilder(command("sleep")).inheritIO().start();
        Files.writeString(Path.of(args[0]), ProcessHandle.current().pid() + "\n" + child.pid() + "\n");
        child.waitFor();
      }
    }
  }
}
