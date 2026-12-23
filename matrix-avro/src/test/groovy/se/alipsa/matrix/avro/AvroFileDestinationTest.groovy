package se.alipsa.matrix.avro

import static org.junit.jupiter.api.Assertions.*
import static org.junit.jupiter.api.Assumptions.assumeTrue

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

import se.alipsa.matrix.core.Matrix

import java.nio.file.AccessDeniedException
import java.nio.file.FileSystemLoopException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions

class AvroFileDestinationTest {

  @TempDir
  Path directory

  @Test
  void newFilesUseOrdinaryPermissionsAndRewritesPreservePermissions() {
    assumePosix()
    Path plain = directory.resolve('plain')
    new FileOutputStream(plain.toFile()).close()
    Path target = directory.resolve('data.avro')
    MatrixAvroWriter.write(matrix('first'), target)
    assertEquals(Files.getPosixFilePermissions(plain), Files.getPosixFilePermissions(target))
    def permissions = PosixFilePermissions.fromString('rw-rw-r--')
    Files.setPosixFilePermissions(target, permissions)
    MatrixAvroWriter.write(matrix('replacement'), target)
    assertEquals(permissions, Files.getPosixFilePermissions(target))
    assertEquals('replacement', MatrixAvroReader.read(target)[0, 'value'])
  }

  @Test
  void readOnlyDestinationIsPreserved() {
    assumePosix()
    Path target = directory.resolve('readonly.avro')
    MatrixAvroWriter.write(matrix('original'), target)
    byte[] original = Files.readAllBytes(target)
    def permissions = Files.getPosixFilePermissions(target)
    try {
      Files.setPosixFilePermissions(target, PosixFilePermissions.fromString('r--r--r--'))
      assumeTrue(!Files.isWritable(target), 'Requires a user without permission bypass privileges')
      assertThrows(AccessDeniedException) { MatrixAvroWriter.write(matrix('replacement'), target) }
      assertArrayEquals(original, Files.readAllBytes(target))
      assertEquals(['readonly.avro'], directory.toFile().list().toList())
    } finally {
      Files.setPosixFilePermissions(target, permissions)
    }
  }

  @Test
  void symbolicLinkWritesThroughToRealDestination() {
    assumePosix()
    Path actualDirectory = Files.createDirectory(directory.resolve('actual'))
    Path target = actualDirectory.resolve('data.avro')
    MatrixAvroWriter.write(matrix('original'), target)
    Path link = Files.createSymbolicLink(directory.resolve('link.avro'), directory.relativize(target))
    MatrixAvroWriter.write(matrix('replacement'), link)
    assertTrue(Files.isSymbolicLink(link))
    assertEquals('replacement', MatrixAvroReader.read(target)[0, 'value'])
    assertEquals(['data.avro'], actualDirectory.toFile().list().toList())
  }

  @Test
  void writableFileInReadOnlyDirectoryUsesDirectWrite() {
    assumePosix()
    Path target = directory.resolve('data.avro')
    MatrixAvroWriter.write(matrix('original'), target)
    def permissions = Files.getPosixFilePermissions(directory)
    try {
      Files.setPosixFilePermissions(directory, PosixFilePermissions.fromString('r-x------'))
      assumeTrue(!Files.isWritable(directory), 'Requires a user without permission bypass privileges')
      MatrixAvroWriter.write(matrix('replacement'), target)
      assertEquals('replacement', MatrixAvroReader.read(target)[0, 'value'])
    } finally {
      Files.setPosixFilePermissions(directory, permissions)
    }
  }

  @Test
  void specialDeviceUsesDirectWrite() {
    assumePosix()
    Path device = Path.of('/dev/null')
    assumeTrue(Files.exists(device) && Files.isWritable(device) && !Files.isRegularFile(device))
    MatrixAvroWriter.write(matrix('payload'), device)
    assertFalse(Files.isRegularFile(device))
  }

  @Test
  void privateDestinationRemainsPrivateDuringStaging() {
    assumePosix()
    Path target = directory.resolve('private.avro')
    MatrixAvroWriter.write(matrix('original'), target)
    def permissions = PosixFilePermissions.fromString('rw-------')
    Files.setPosixFilePermissions(target, permissions)
    MatrixAvroWriter.write(matrix('replacement'), target, AvroWriteOptions.defaults()) { File staged ->
      assertEquals(permissions, Files.getPosixFilePermissions(staged.toPath()))
      new FileOutputStream(staged)
    }
    assertEquals(permissions, Files.getPosixFilePermissions(target))
    assertEquals('replacement', MatrixAvroReader.read(target)[0, 'value'])
  }

  @Test
  void danglingSymbolicLinkChainsCreateDestination() {
    assumePosix()
    Path actualDirectory = Files.createDirectory(directory.resolve('actual'))
    Path target = actualDirectory.resolve('new.avro')
    Path inner = Files.createSymbolicLink(directory.resolve('inner.avro'), directory.relativize(target))
    Path outer = Files.createSymbolicLink(directory.resolve('outer.avro'), inner)
    MatrixAvroWriter.write(matrix('created'), outer)
    assertTrue(Files.isSymbolicLink(outer))
    assertTrue(Files.isSymbolicLink(inner))
    assertEquals('created', MatrixAvroReader.read(target)[0, 'value'])
    assertEquals(['new.avro'], actualDirectory.toFile().list().toList())
  }

  @Test
  void symbolicLinkCyclesFailBeforeStaging() {
    assumePosix()
    Path first = directory.resolve('first')
    Path second = directory.resolve('second')
    Files.createSymbolicLink(first, second)
    Files.createSymbolicLink(second, first)
    assertThrows(FileSystemLoopException) { MatrixAvroWriter.write(matrix('payload'), first) }
    assertEquals(2, directory.toFile().list().length)
  }

  @Test
  void deniedReplacementFallsBackToValidatedStagedContent() {
    assumePosix()
    Path target = directory.resolve('data.avro')
    MatrixAvroWriter.write(matrix('original'), target)
    def permissions = Files.getPosixFilePermissions(directory)
    int opens = 0
    try {
      MatrixAvroWriter.write(matrix('replacement'), target, AvroWriteOptions.defaults()) { File file ->
        opens++
        if (opens == 1) {
          Files.setPosixFilePermissions(directory, PosixFilePermissions.fromString('r-x------'))
          assumeTrue(!Files.isWritable(directory), 'Requires a user without permission bypass privileges')
        } else {
          assertEquals(target, file.toPath())
          Files.setPosixFilePermissions(directory, permissions)
        }
        new FileOutputStream(file)
      }
      assertEquals(2, opens)
      assertEquals('replacement', MatrixAvroReader.read(target)[0, 'value'])
      assertEquals(['data.avro'], directory.toFile().list().toList())
    } finally {
      Files.setPosixFilePermissions(directory, permissions)
    }
  }

  private void assumePosix() {
    assumeTrue(directory.fileSystem.supportedFileAttributeViews().contains('posix'))
  }

  private static Matrix matrix(String value) {
    Matrix.builder('Strings').columns(value: [value]).types(String).build()
  }
}
