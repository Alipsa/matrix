import static org.junit.jupiter.api.Assertions.*
import static org.junit.jupiter.api.Assumptions.assumeTrue

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledOnOs
import org.junit.jupiter.api.condition.OS
import org.junit.jupiter.api.io.TempDir

import se.alipsa.matrix.core.Matrix
import se.alipsa.matrix.json.JsonWriter

import java.nio.channels.FileChannel
import java.nio.file.FileSystems
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import java.nio.file.attribute.PosixFileAttributeView
import java.nio.file.attribute.PosixFilePermissions

class JsonFileOutputTest {

  @TempDir
  Path directory

  @Test
  void preparationFailuresDoNotTouchFilesOrCreateParents() {
    Path file = directory.resolve('original.json')
    Files.writeString(file, 'original')
    Matrix matrix = Matrix.builder().data(a: [1]).build()
    [file, directory.resolve('new/parents/out.json')].each { Path target ->
      assertThrows(IllegalArgumentException) { JsonWriter.write(matrix).formatter('missing') { it }.to(target) }
      assertThrows(IllegalStateException) {
        JsonWriter.write(matrix).formatter('a') { throw new IllegalStateException('format failed') }.to(target)
      }
    }
    assertEquals('original', Files.readString(file))
    assertFalse(Files.exists(directory.resolve('new')))
    assertNoTemporaries()
  }

  @Test
  void serializationErrorsIncludingRawErrorsPreserveFilesAndRemoveTemporaries() {
    [new IllegalStateException('cell failed'), new AssertionError('cell assertion')].each { Throwable failure ->
      Path file = directory.resolve('original.json')
      Files.writeString(file, 'original')
      def value = new Object() {
        String toString() { throw failure }
      }
      Matrix matrix = Matrix.builder().data(a: [value]).build()
      [file, directory.resolve('new/parents/out.json')].each { Path target ->
        Throwable actual = assertThrows(failure.class) { JsonWriter.write(matrix).to(target) }
        assertSame(failure, actual)
      }
      assertEquals('original', Files.readString(file))
      assertFalse(Files.exists(directory.resolve('new/parents/out.json')))
      assertTrue(Files.isDirectory(directory.resolve('new/parents')))
      assertNoTemporaries()
    }
  }

  @Test
  void replacesFilesThroughAllTargetsAndRunsFormattersOnce() {
    Matrix matrix = Matrix.builder().data(a: [1, 2]).build()
    int calls = 0
    def builder = JsonWriter.write(matrix).formatter('a') { calls++; it + 1 }
    Path file = directory.resolve('out.json')
    builder.to(file)
    assertEquals(2, calls)
    assertEquals('[{"a":2},{"a":3}]', Files.readString(file))
    builder.to(file.toFile())
    builder.to(file.toString())
    assertEquals(6, calls)
    assertEquals([1, 2], matrix.column('a'))
    assertNoTemporaries()
  }

  @Test
  @EnabledOnOs([OS.MAC, OS.LINUX])
  void suppressesCleanupFailureOnOriginalError() {
    Path folder = Files.createDirectory(directory.resolve('cleanup'))
    Path target = folder.resolve('out.json')
    Files.writeString(target, 'original')
    AssertionError original = new AssertionError('cell assertion')
    def value = new Object() {
      String toString() {
        Files.setPosixFilePermissions(folder, PosixFilePermissions.fromString('r-x------'))
        throw original
      }
    }
    try {
      assumeTrue(System.getProperty('user.name') != 'root', 'Requires unprivileged permission checks')
      Throwable failure = assertThrows(AssertionError) {
        JsonWriter.write(Matrix.builder().data(a: [value]).build()).to(target)
      }
      assertSame(original, failure)
      assertTrue(failure.suppressed.any { it instanceof IOException })
      assertEquals('original', Files.readString(target))
    } finally {
      Files.setPosixFilePermissions(folder, PosixFilePermissions.fromString('rwx------'))
      Files.list(folder).withCloseable { paths ->
        paths.filter { it.fileName.toString().startsWith('.matrix-json-') }.forEach { Files.delete(it) }
      }
    }
  }

  @Test
  void preservesPermissionsBeforeCellSerializationAndOnSecondExport() {
    assumeTrue(Files.getFileAttributeView(directory, PosixFileAttributeView) != null)
    Path target = directory.resolve('out.json')
    Files.writeString(target, 'original')
    ['rw-------', 'rw-rw-rw-'].each { String mode ->
      Files.setPosixFilePermissions(target, PosixFilePermissions.fromString(mode))
      def original = Files.readAttributes(target, 'posix:*')
      boolean observed = false
      def value = new Object() {
        String toString() {
          Files.list(directory).withCloseable { paths ->
            Path temporary = paths.filter { it.fileName.toString().startsWith('.matrix-json-') }.findFirst().orElseThrow()
            assertEquals(original.owner, Files.getOwner(temporary))
            assertEquals(original.group, Files.readAttributes(temporary, 'posix:*').group)
            assertEquals(original.permissions, Files.getPosixFilePermissions(temporary))
            observed = true
          }
          'value'
        }
      }
      JsonWriter.write(Matrix.builder().data(a: [value]).build()).to(target)
      assertTrue(observed)
      assertEquals(original.permissions, Files.getPosixFilePermissions(target))
      JsonWriter.write(Matrix.builder().data(a: [1]).build()).to(target)
      assertEquals(original.owner, Files.getOwner(target))
      assertEquals(original.group, Files.readAttributes(target, 'posix:*').group)
    }
    Path control = directory.resolve('control')
    Files.createFile(control)
    Path newOutput = directory.resolve('new.json')
    JsonWriter.write(Matrix.builder().data(a: [1]).build()).to(newOutput)
    assertEquals(Files.getPosixFilePermissions(control), Files.getPosixFilePermissions(newOutput))
  }

  @Test
  @EnabledOnOs([OS.MAC, OS.LINUX])
  void preservesLinksAndRejectsDanglingLinks() {
    Path target = directory.resolve('other/out.json')
    Files.createDirectories(target.parent)
    Files.writeString(target, 'original')
    Path link = directory.resolve('link.json')
    Files.createSymbolicLink(link, target)
    def value = new Object() {
      String toString() {
        Files.list(target.parent).withCloseable { paths ->
          assertTrue(paths.anyMatch { it.fileName.toString().startsWith('.matrix-json-') })
        }
        'ok'
      }
    }
    JsonWriter.write(Matrix.builder().data(a: [value]).build()).to(link)
    assertTrue(Files.isSymbolicLink(link))
    assertEquals('[{"a":"ok"}]', Files.readString(target))
    Path hardLink = directory.resolve('hard.json')
    Files.createLink(hardLink, target)
    JsonWriter.write(Matrix.builder().data(a: [2]).build()).to(target)
    assertEquals('[{"a":"ok"}]', Files.readString(hardLink))
    Path dangling = directory.resolve('dangling.json')
    Files.createSymbolicLink(dangling, directory.resolve('absent.json'))
    assertThrows(IOException) { JsonWriter.write(Matrix.builder().data(a: [1]).build()).to(dangling) }
    assertTrue(Files.isSymbolicLink(dangling))
    assertFalse(Files.exists(directory.resolve('absent.json')))
  }

  @Test
  void supportsZipFilesystemPathsAndReplacementEncoding() {
    Path zip = directory.resolve('output.zip')
    FileSystems.newFileSystem(URI.create("jar:${zip.toUri()}"), [create: 'true']).withCloseable { fs ->
      Path target = fs.getPath('/folder/out.json')
      JsonWriter.write(Matrix.builder().data(a: [1]).build()).to(target)
      JsonWriter.write(Matrix.builder().data(a: [2]).build()).to(target)
      assertEquals('[{"a":2}]', Files.readString(target))
    }
    String surrogate = 'a' + ((char) 0xD800) + 'b'
    Matrix matrix = Matrix.builder().data(a: [surrogate]).build()
    Path file = directory.resolve('surrogate.json')
    [file, file.toFile(), file.toString()].each { output ->
      JsonWriter.write(matrix).to(output)
      assertEquals('[{"a":"a?b"}]', Files.readString(file))
    }
    assertTrue(JsonWriter.write(matrix).asString().contains(surrogate))
    StringWriter output = new StringWriter()
    JsonWriter.write(matrix).to(output)
    assertTrue(output.toString().contains(surrogate))
  }

  @Test
  @EnabledOnOs([OS.MAC, OS.LINUX])
  void resolvesNewOutputParentThroughSymlinksBeforeDotDot() {
    Path logical = Files.createDirectory(directory.resolve('logical'))
    Path actual = Files.createDirectories(directory.resolve('physical/deep'))
    Files.createSymbolicLink(logical.resolve('link'), actual)
    Path requested = logical.resolve('link/../out.json')
    Path expected = directory.resolve('physical/out.json')
    assertFalse(Files.exists(requested))
    JsonWriter.write(Matrix.builder().data(a: [1]).build()).to(requested)
    assertEquals('[{"a":1}]', Files.readString(expected))
    assertFalse(Files.exists(logical.resolve('out.json')))
  }

  @Test
  @EnabledOnOs(OS.WINDOWS)
  void refusesWindowsSharingViolationsAndReadOnlyTargets() {
    Path file = directory.resolve('out.json')
    Files.writeString(file, 'original')
    def noShareDelete = Enum.valueOf(getClass().classLoader.loadClass('com.sun.nio.file.ExtendedOpenOption'), 'NOSHARE_DELETE')
    FileChannel.open(file, [StandardOpenOption.READ, noShareDelete] as Set).withCloseable {
      assertThrows(IOException) { Files.move(file, directory.resolve('renamed.json')) }
      assertThrows(IOException) { JsonWriter.write(Matrix.builder().data(a: [1]).build()).to(file) }
      assertEquals('original', Files.readString(file))
      assertNoTemporaries()
    }
    JsonWriter.write(Matrix.builder().data(a: [1]).build()).to(file)
    Files.setAttribute(file, 'dos:readonly', true)
    try {
      assertThrows(IOException) { JsonWriter.write(Matrix.builder().data(a: [2]).build()).to(file) }
      assertEquals('[{"a":1}]', Files.readString(file))
    } finally {
      Files.setAttribute(file, 'dos:readonly', false)
    }
  }

  private void assertNoTemporaries() {
    Files.walk(directory).withCloseable { paths ->
      assertFalse(paths.anyMatch { it.fileName.toString().startsWith('.matrix-json-') })
    }
  }
}
