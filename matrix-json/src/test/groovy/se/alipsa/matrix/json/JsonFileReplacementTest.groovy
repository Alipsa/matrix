package se.alipsa.matrix.json

import static org.junit.jupiter.api.Assertions.*

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.FileSystems
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption

class JsonFileReplacementTest {

  @TempDir
  Path directory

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
