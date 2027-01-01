import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.TaskAction

/** Tests supported tuples, aliases, and rejection without requiring their physical machines. */
@SuppressWarnings('DuplicateStringLiteral') // Independent expected platform tuples are regression data.
abstract class VerifyJavafxPlatformPolicy extends DefaultTask {

  @Input boolean overrideMisuse

  /** Executes the platform policy check using captured task inputs. */
  @TaskAction
  void verify() {
    JavafxPlatformPolicy.checkOverrides(overrideMisuse)
    Map<String, List<String>> aliases = [x64: ['amd64', 'x86_64', 'x64'], arm64: ['aarch64', 'arm64']]
    ['Mac OS X': ['mac', 'mac-aarch64'], Linux: ['linux', 'linux-aarch64'], Windows: ['win', null]].each {
      String os, List<String> classifiers ->
        aliases.eachWithIndex { String arch, List<String> names, int index ->
          names.each { String name ->
            Map descriptor = JavafxPlatformPolicy.resolve(os, name)
            if (descriptor.classifier != classifiers[index] || descriptor.supported != (classifiers[index] != null)) {
              throw new GradleException("Unexpected JavaFX descriptor for ${os}/${name}: ${descriptor}")
            }
          }
        }
        ['x86', 'i386', 'unknown'].each { String name ->
          if (JavafxPlatformPolicy.resolve(os, name).supported) {
            throw new GradleException("Unexpected JavaFX support for ${os}/${name}")
          }
        }
    }
    if (JavafxPlatformPolicy.resolve('unknown', 'amd64').supported) {
      throw new GradleException('Unknown OS must remain unsupported')
    }
    logger.lifecycle('JavaFX platform policy: all supported, unsupported, and alias cases passed.')
  }
}
