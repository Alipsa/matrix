import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.TaskAction

/** Execution gate for tasks that need the supported JavaFX compilation/runtime policy. */
abstract class VerifyJavafxPlatform extends DefaultTask {

  @Input String platformOs
  @Input String platformArch
  @Input boolean overrideMisuse
  @Input boolean simulated

  /** Executes the platform policy check using captured task inputs. */
  @TaskAction
  void verify() {
    JavafxPlatformPolicy.checkOverrides(overrideMisuse)
    if (simulated) {
      logger.lifecycle('JavaFX policy test overrides simulate resolver inputs only; they do not prove native runtime support.')
    }
    Map<String, Object> descriptor = JavafxPlatformPolicy.resolve(platformOs, platformArch)
    if (!descriptor.supported) {
      throw new GradleException(descriptor.diagnostic as String)
    }
  }
}
