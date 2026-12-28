import static org.junit.jupiter.api.Assertions.*
import static org.junit.jupiter.api.Assumptions.assumeTrue

import org.junit.jupiter.api.Test

import se.alipsa.matrix.core.Matrix
import se.alipsa.matrix.json.JsonFormatProvider
import se.alipsa.matrix.json.JsonWriter

import java.nio.file.Files
import java.nio.file.Path

/** Tests driven by explicitly provisioned, unprivileged platform fixtures. */
class JsonPermissionTest {

  @Test
  void foreignOwnerWriter() {
    verifyRefusal('owner') { Matrix matrix, Path target -> JsonWriter.write(matrix).to(target) }
  }

  @Test
  void foreignOwnerSpi() {
    verifyRefusal('owner') { Matrix matrix, Path target -> matrix.write(target.toFile()) }
  }

  @Test
  void foreignOwnerProvider() {
    verifyRefusal('owner') { Matrix matrix, Path target -> new JsonFormatProvider().write(matrix, target.toFile(), [:]) }
  }

  @Test
  void groupRestorationFailure() {
    verifyRefusal('group') { Matrix matrix, Path target -> JsonWriter.write(matrix).to(target) }
  }

  @Test
  void restoresGroupBeforeSerializationAndKeepsSubsequentAccess() {
    verifySuccessfulReplacement(fixture('group-success'))
  }

  @Test
  void restoresOwnerForPrivilegedWriter() {
    Path target = fixture('owner-success')
    assertEquals('0', System.getProperty('matrix.json.permissionExpectedUid'))
    verifySuccessfulReplacement(target)
  }

  private static void verifySuccessfulReplacement(Path target) {
    def original = metadata(target)
    assertTrue(Files.isWritable(target))
    boolean observed = false
    def value = new Object() {
      String toString() {
        Files.list(target.parent).withCloseable { paths ->
          Path temporary = paths.filter { it.fileName.toString().startsWith('.matrix-json-') }.findFirst().orElseThrow()
          def attributes = metadata(temporary)
          assertEquals(original.owner, attributes.owner)
          assertEquals(original.group, attributes.group)
          assertEquals(original.permissions, attributes.permissions)
          observed = true
        }
        'ok'
      }
    }
    JsonWriter.write(Matrix.builder().data(a: [value]).build()).to(target)
    assertTrue(observed)
    assertEquals(original, metadata(target))
    assertTrue(Files.isWritable(target))
    JsonWriter.write(Matrix.builder().data(a: [2]).build()).to(target)
    assertEquals(original, metadata(target))
    assertTrue(Files.isWritable(target))
    assertNoTemporaries(target)
  }

  @Test
  void refusesReadOnlyTargetBeforeCreatingTemporary() {
    Path target = fixture('readonly')
    byte[] original = Files.readAllBytes(target)
    assertFalse(Files.isWritable(target))
    IOException failure = assertThrows(IOException) {
      JsonWriter.write(Matrix.builder().data(a: [1]).build()).to(target)
    }
    assertTrue(failure.message.contains('not writable'))
    assertArrayEquals(original, Files.readAllBytes(target))
    assertNoTemporaries(target)
  }

  @Test
  void refusesWritableFileInUnwritableParent() {
    Path target = fixture('readonly-parent')
    assertTrue(Files.isWritable(target))
    assertFalse(Files.isWritable(target.parent))
    byte[] original = Files.readAllBytes(target)
    assertThrows(IOException) { JsonWriter.write(Matrix.builder().data(a: [1]).build()).to(target) }
    assertArrayEquals(original, Files.readAllBytes(target))
    assertNoTemporaries(target)
  }

  private static void verifyRefusal(String scenario, Closure<?> write) {
    Path target = fixture(scenario)
    byte[] original = Files.readAllBytes(target)
    def attributes = metadata(target)
    assertTrue(Files.isWritable(target))
    assertTrue(Files.isWritable(target.parent))
    IOException failure = assertThrows(IOException) { write.call(Matrix.builder().data(a: [1]).build(), target) }
    assertTrue(failure.message.contains(scenario == 'owner' ? 'POSIX owner mismatch' : 'Cannot preserve POSIX group'))
    assertTrue(failure.message.contains(target.toString()))
    if (scenario == 'owner') {
      assertTrue(failure.message.contains("target=${attributes.owner}"))
      assertTrue(failure.message.contains("temporary=${System.getProperty('user.name')}"))
    } else {
      assertTrue(failure.message.contains(attributes.group.toString()))
      assertNotNull(failure.cause)
    }
    assertArrayEquals(original, Files.readAllBytes(target))
    assertEquals(attributes, metadata(target))
    assertNoTemporaries(target)
  }

  private static Path fixture(String scenario) {
    String file = System.getProperty('matrix.json.permissionFixture')
    assumeTrue(file != null, 'Missing externally provisioned matrix.json.permissionFixture')
    assertEquals(scenario, System.getProperty('matrix.json.permissionScenario'))
    String expectedUid = System.getProperty('matrix.json.permissionExpectedUid')
    assertNotNull(expectedUid)
    Process process = new ProcessBuilder('id', '-u').start()
    assertEquals(expectedUid, process.inputStream.text.trim())
    assertEquals(0, process.waitFor())
    Path target = Path.of(file)
    assertTrue(Files.exists(target))
    target
  }

  private static Map metadata(Path target) {
    def attributes = Files.readAttributes(target, 'posix:*')
    [owner: attributes.owner, group: attributes.group, permissions: attributes.permissions]
  }

  private static void assertNoTemporaries(Path target) {
    Files.list(target.parent).withCloseable { paths ->
      assertFalse(paths.anyMatch { it.fileName.toString().startsWith('.matrix-json-') })
    }
  }
}
