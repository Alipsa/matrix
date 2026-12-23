package se.alipsa.matrix.avro

import se.alipsa.matrix.core.Matrix

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions

/** Runs only the writer in a subprocess whose umask removes owner access. */
class AvroUmaskProbe {

  /** Verifies new-file and rewrite permissions under the inherited process umask. */
  static void main(String[] args) {
    Path directory = Path.of(args[0])
    String mask = args[1]
    Path plain = directory.resolve("plain-${mask}")
    new FileOutputStream(plain.toFile()).withCloseable { OutputStream stream -> stream.write(1) }
    def createdPermissions = Files.getPosixFilePermissions(plain)
    assert !createdPermissions.containsAll(PosixFilePermissions.fromString('rw-------'))

    Path target = directory.resolve("data-${mask}.avro")
    write('created', target)
    assert Files.getPosixFilePermissions(target) == createdPermissions
    def rewritePermissions = PosixFilePermissions.fromString('rw-rw----')
    Files.setPosixFilePermissions(target, rewritePermissions)
    assert MatrixAvroReader.read(target)[0, 'value'] == 'created'

    write('rewritten', target)
    assert Files.getPosixFilePermissions(target) == rewritePermissions
    assert MatrixAvroReader.read(target)[0, 'value'] == 'rewritten'
    assert !directory.toFile().list().any { String name -> name.startsWith('.matrix-avro-') }
  }

  private static void write(String value, Path target) {
    Matrix matrix = Matrix.builder('Umask').columns(value: [value]).types(String).build()
    MatrixAvroWriter.write(matrix, target, AvroWriteOptions.defaults()) { File staged ->
      def permissions = Files.getPosixFilePermissions(staged.toPath())
      assert permissions.containsAll(PosixFilePermissions.fromString('rw-------'))
      new FileOutputStream(staged)
    }
  }
}
