package se.alipsa.matrix.json

import groovy.transform.PackageScope

import java.nio.channels.Channels
import java.nio.channels.SeekableByteChannel
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.nio.file.attribute.PosixFileAttributeView
import java.nio.file.attribute.PosixFileAttributes
import java.nio.file.attribute.PosixFilePermissions

/** Serializes JSON file output before replacing its destination. */
@PackageScope
final class JsonFileOutput {

  private JsonFileOutput() {
  }

  /**
   * Writes through a temporary sibling, removing it on every failure, including errors.
   * @param path requested output path
   * @param serialize serialization action, invoked once with an owned UTF-8 Writer
   */
  static void write(Path path, Closure<?> serialize) {
    Path target = targetPath(path)
    Files.createDirectories(target.parent)
    target = target.parent.toRealPath().resolve(target.fileName)
    Path temporary = target.resolveSibling(".matrix-json-${UUID.randomUUID()}.tmp")
    Throwable primary = null
    boolean created = false
    try {
      SeekableByteChannel outputChannel = openTemporary(target, temporary)
      created = true
      outputChannel.withCloseable { SeekableByteChannel channel ->
        preservePermissions(target, temporary)
        def encoder = StandardCharsets.UTF_8.newEncoder()
            .onMalformedInput(CodingErrorAction.REPLACE)
            .onUnmappableCharacter(CodingErrorAction.REPLACE)
        Channels.newWriter(channel, encoder, -1).withCloseable { Writer output ->
          serialize.call(output)
        }
      }
      replace(temporary, target)
    } catch (Throwable failure) {
      primary = failure
      throw failure
    } finally {
      if (created) {
        cleanup(temporary, primary)
      }
    }
  }

  private static void cleanup(Path temporary, Throwable primary) {
    try {
      Files.deleteIfExists(temporary)
    } catch (Throwable failure) {
      if (primary == null) {
        throw failure
      }
      primary.addSuppressed(failure)
    }
  }

  private static Path targetPath(Path path) {
    if (path == null) {
      throw new IllegalArgumentException('Output path cannot be null')
    }
    if (Files.isSymbolicLink(path) && !Files.exists(path)) {
      throw new IOException("Output path '${path}' is a dangling symbolic link")
    }
    if (Files.isDirectory(path)) {
      throw new IOException("Output path '${path}' is a directory, cannot write JSON data")
    }
    if (Files.exists(path) && !Files.isWritable(path)) {
      throw new IOException("Output path '${path}' is not writable")
    }
    Files.exists(path) ? path.toRealPath() : path.toAbsolutePath()
  }

  /**
   * Creates the temporary file with private initial permissions for existing POSIX targets.
   * @param target final output path
   * @param temporary temporary sibling to create
   * @return the owned write channel; its creation is exclusive
   */
  @PackageScope
  static SeekableByteChannel openTemporary(Path target, Path temporary) {
    Set<StandardOpenOption> options = EnumSet.of(StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)
    if (Files.exists(target) && Files.getFileAttributeView(target, PosixFileAttributeView) != null) {
      return Files.newByteChannel(temporary, options,
          PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString('rw-------')))
    }
    Files.newByteChannel(temporary, options)
  }

  private static void preservePermissions(Path target, Path temporary) {
    if (!Files.exists(target) || Files.getFileAttributeView(target, PosixFileAttributeView) == null) {
      return
    }
    PosixFileAttributes original = Files.readAttributes(target, PosixFileAttributes)
    PosixFileAttributes created = Files.readAttributes(temporary, PosixFileAttributes)
    if (original.owner() != created.owner()) {
      try {
        Files.setOwner(temporary, original.owner())
      } catch (IOException | UnsupportedOperationException failure) {
        throw new IOException("Cannot replace JSON target '${target}': POSIX owner mismatch " +
            "(target=${original.owner()}, temporary=${created.owner()}); cannot restore owner", failure)
      }
    }
    if (original.group() != created.group()) {
      try {
        Files.setAttribute(temporary, 'posix:group', original.group())
      } catch (IOException | UnsupportedOperationException failure) {
        throw new IOException("Cannot preserve POSIX group for JSON target '${target}': ${original.group()}", failure)
      }
    }
    PosixFileAttributes restored = Files.readAttributes(temporary, PosixFileAttributes)
    if (restored.owner() != original.owner()) {
      throw new IOException("Cannot restore POSIX owner for JSON target '${target}': ${original.owner()}")
    }
    if (restored.group() != original.group()) {
      throw new IOException("Cannot preserve POSIX group for JSON target '${target}': ${original.group()}")
    }
    Files.setPosixFilePermissions(temporary, original.permissions())
  }

  /**
   * Replaces the target, falling back only when atomic movement is unsupported.
   * @param temporary complete serialized output
   * @param target destination
   */
  @PackageScope
  static void replace(Path temporary, Path target) {
    try {
      Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
    } catch (AtomicMoveNotSupportedException ignored) {
      Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING)
    }
  }
}
