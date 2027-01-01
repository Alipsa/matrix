import org.gradle.api.GradleException

/** Pure JavaFX 23 platform policy, independent of the machine running its tests. */
class JavafxPlatformPolicy {

  private static final String X64 = 'x64'
  private static final String ARM64 = 'arm64'
  private static final List<String> SUPPORTED_ARCHES = [ARM64, X64].asImmutable()

  /** Resolves a JVM platform; unsupported input is a descriptor, never a configuration error. */
  static Map<String, Object> resolve(String osName, String osArch) {
    String os = (osName ?: '').toLowerCase(Locale.ROOT)
    String arch = (osArch ?: '').toLowerCase(Locale.ROOT)
    String architecture = switch (arch) {
      case 'aarch64', ARM64 -> ARM64
      case 'amd64', 'x86_64', X64 -> X64
      default -> arch
    }
    String classifier = null
    if (os.startsWith('windows') && architecture == X64) {
      classifier = 'win'
    } else if (os.startsWith('linux') && architecture in SUPPORTED_ARCHES) {
      classifier = architecture == ARM64 ? 'linux-aarch64' : 'linux'
    } else if ((os.contains('mac') || os == 'darwin') && architecture in SUPPORTED_ARCHES) {
      classifier = architecture == ARM64 ? 'mac-aarch64' : 'mac'
    }
    [supported: classifier != null, classifier: classifier,
     diagnostic: "JavaFX 23 does not support ${osName}/${osArch} for chart compile/test/doc/archive tasks " +
         '(including headless). Use a supported JDK 21 JVM; Windows ARM64 can use an x64 JVM under emulation. ' +
         'Unrelated modules remain usable.']
  }

  /** Validates test overrides at execution time, without blocking unrelated project tasks. */
  static void checkOverrides(boolean misuse) {
    if (misuse) {
      throw new GradleException('JavaFX platform override misuse: javafx.osName/javafx.osArch require -Pjavafx.policyTest=true')
    }
  }
}
