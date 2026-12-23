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
import java.nio.file.attribute.PosixFileAttributeView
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
    ['rw-------', '-w--w----'].each { String mode ->
      Path target = directory.resolve('data.avro')
      MatrixAvroWriter.write(matrix('original'), target)
      def directoryPermissions = Files.getPosixFilePermissions(directory)
      def originalPermissions = Files.getPosixFilePermissions(target)
      def targetPermissions = PosixFilePermissions.fromString(mode)
      Files.setPosixFilePermissions(target, targetPermissions)
      int opens = 0
      try {
        MatrixAvroWriter.write(matrix('replacement'), target, AvroWriteOptions.defaults()) { File file ->
          opens++
          if (opens == 1) {
            def stagedPermissions = Files.getPosixFilePermissions(file.toPath())
            assertTrue(stagedPermissions.containsAll(PosixFilePermissions.fromString('rw-------')))
            assertTrue(Files.isReadable(file.toPath()))
            assertTrue(Files.isWritable(file.toPath()))
            Files.setPosixFilePermissions(directory, PosixFilePermissions.fromString('r-x------'))
            assumeTrue(!Files.isWritable(directory), 'Requires a user without permission bypass privileges')
          } else {
            assertTrue(Files.isSameFile(target, file.toPath()))
            assertEquals(targetPermissions, Files.getPosixFilePermissions(target))
            Files.setPosixFilePermissions(directory, directoryPermissions)
          }
          new FileOutputStream(file)
        }
        assertEquals(2, opens)
        assertEquals(targetPermissions, Files.getPosixFilePermissions(target))
        Files.setPosixFilePermissions(target, originalPermissions)
        assertEquals('replacement', MatrixAvroReader.read(target)[0, 'value'])
        assertEquals(['data.avro'], directory.toFile().list().toList())
      } finally {
        Files.setPosixFilePermissions(directory, directoryPermissions)
        Files.setPosixFilePermissions(target, originalPermissions)
      }
    }
  }

  @Test
  void writeOnlyDestinationRetainsExactPermissionsAfterAtomicMove() {
    assumePosix()
    Path target = directory.resolve('writeonly.avro')
    MatrixAvroWriter.write(matrix('original'), target)
    def originalPermissions = Files.getPosixFilePermissions(target)
    def permissions = PosixFilePermissions.fromString('-w--w----')
    try {
      Files.setPosixFilePermissions(target, permissions)
      MatrixAvroWriter.write(matrix('replacement'), target, AvroWriteOptions.defaults()) { File staged ->
        assertFalse(Files.isSameFile(target, staged.toPath()))
        assertTrue(Files.isReadable(staged.toPath()))
        assertTrue(Files.isWritable(staged.toPath()))
        new FileOutputStream(staged)
      }
      assertEquals(permissions, Files.getPosixFilePermissions(target))
      Files.setPosixFilePermissions(target, originalPermissions)
      assertEquals('replacement', MatrixAvroReader.read(target)[0, 'value'])
    } finally {
      Files.setPosixFilePermissions(target, originalPermissions)
    }
  }

  @Test
  void relativeLinkThroughAliasedParentUsesRealParentBeforeDotDot() {
    assumePosix()
    Path real = Files.createDirectory(directory.resolve('real'))
    Path child = Files.createDirectory(real.resolve('c'))
    Path alias = Files.createSymbolicLink(directory.resolve('alias'), directory.relativize(child))
    Path target = real.resolve('data.avro')
    Path wrongTarget = directory.resolve('data.avro')
    MatrixAvroWriter.write(matrix('untouched'), wrongTarget)
    Path link = Files.createSymbolicLink(child.resolve('link.avro'), Path.of('../data.avro'))
    [false, true].each { boolean existing ->
      assertEquals(existing, Files.exists(target))
      MatrixAvroWriter.write(matrix('replacement'), alias.resolve('link.avro'))
      assertEquals('replacement', MatrixAvroReader.read(target)[0, 'value'])
      assertEquals('untouched', MatrixAvroReader.read(wrongTarget)[0, 'value'])
      assertTrue(Files.isSymbolicLink(link))
      assertTrue(Files.isSymbolicLink(alias))
      assertEquals(['data.avro', 'c'] as Set, real.toFile().list().toSet())
    }
  }

  @Test
  void destinationGroupIsPreservedBeforeStagedDataIsWritten() {
    assumePosix()
    Path target = directory.resolve('shared.avro')
    MatrixAvroWriter.write(matrix('original'), target)
    def attributes = Files.getFileAttributeView(target, PosixFileAttributeView)
    def originalGroup = attributes.readAttributes().group()
    def lookup = directory.fileSystem.userPrincipalLookupService
    def group = ['staff', 'users', 'daemon', 'nogroup'].findResult { String name ->
      try {
        def candidate = lookup.lookupPrincipalByGroupName(name)
        if (candidate == originalGroup) return null
        attributes.setGroup(candidate)
        candidate
      } catch (IOException ignored) {
        null
      }
    }
    assumeTrue(group != null, 'Requires permission to assign an alternate group')
    def permissions = PosixFilePermissions.fromString('rw-rw----')
    Files.setPosixFilePermissions(target, permissions)
    int opens = 0
    MatrixAvroWriter.write(matrix('replacement'), target, AvroWriteOptions.defaults()) { File staged ->
      opens++
      assertFalse(Files.isSameFile(target, staged.toPath()))
      def stagedAttributes = Files.getFileAttributeView(staged.toPath(), PosixFileAttributeView).readAttributes()
      assertEquals(group, stagedAttributes.group())
      assertTrue(permissions.containsAll(stagedAttributes.permissions()))
      new FileOutputStream(staged)
    }
    assertEquals(1, opens)
    assertEquals(group, attributes.readAttributes().group())
    assertEquals(permissions, Files.getPosixFilePermissions(target))
    assertEquals('replacement', MatrixAvroReader.read(target)[0, 'value'])
    assertEquals(['shared.avro'], directory.toFile().list().toList())
  }

  private void assumePosix() {
    assumeTrue(directory.fileSystem.supportedFileAttributeViews().contains('posix'))
  }

  private static Matrix matrix(String value) {
    Matrix.builder('Strings').columns(value: [value]).types(String).build()
  }
}
