package se.alipsa.matrix.json

import static org.junit.jupiter.api.Assertions.*
import static org.junit.jupiter.api.Assumptions.assumeTrue

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.FileSystems
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.PosixFileAttributeView
import java.nio.file.attribute.PosixFilePermissions

class JsonFileReplacementTest {

  @TempDir
  Path directory

  @Test
  void existingPosixTargetsHavePrivateTemporaryPermissionsAtCreation() {
    assumeTrue(Files.getFileAttributeView(directory, PosixFileAttributeView) != null)
    Path target = directory.resolve('original.json')
    Files.writeString(target, 'private')
    Files.setPosixFilePermissions(target, PosixFilePermissions.fromString('rw-------'))
    Path temporary = directory.resolve('temporary.json')
    try {
      JsonFileOutput.openTemporary(target, temporary).withCloseable {
        // Inspect the creation boundary before owner/group restoration or any chmod runs.
        assertEquals(PosixFilePermissions.fromString('rw-------'), Files.getPosixFilePermissions(temporary))
        assertEquals(0, Files.size(temporary))
      }
    } finally {
      Files.deleteIfExists(temporary)
    }
  }

  @Test
  void newOutputRetainsNormalCreationPermissions() {
    assumeTrue(Files.getFileAttributeView(directory, PosixFileAttributeView) != null)
    Path control = Files.createFile(directory.resolve('control.json'))
    Path temporary = directory.resolve('temporary.json')
    try {
      JsonFileOutput.openTemporary(directory.resolve('new.json'), temporary).withCloseable {
        assertEquals(Files.getPosixFilePermissions(control), Files.getPosixFilePermissions(temporary))
      }
    } finally {
      Files.deleteIfExists(temporary)
    }
  }

  @Test
  void fallsBackOnlyWhenAtomicMoveIsUnsupported() {
    Path source = directory.resolve('complete.json')
    Files.writeString(source, '[{"a":1}]')
    Path zip = directory.resolve('output.zip')
    FileSystems.newFileSystem(URI.create("jar:${zip.toUri()}"), [create: 'true']).withCloseable { fs ->
      Path target = fs.getPath('/out.json')
      // Different providers guarantee ATOMIC_MOVE is unsupported, unlike an ordinary ZIP move.
      assertThrows(AtomicMoveNotSupportedException) {
        Files.move(source, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
      }
      assertTrue(Files.exists(source))
      JsonFileOutput.replace(source, target)
      assertFalse(Files.exists(source))
      assertEquals('[{"a":1}]', Files.readString(target))
    }
  }
}
