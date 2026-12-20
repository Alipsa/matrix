package se.alipsa.gradle.logging

import groovy.transform.CompileStatic
import org.gradle.api.DefaultTask
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.MapProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction

/** Validates declared inputs without accessing the project during execution. */
@CompileStatic
abstract class CheckLoggingDocs extends DefaultTask {
  @InputFile @PathSensitive(PathSensitivity.RELATIVE)
  abstract RegularFileProperty getGuide()
  @InputFile @PathSensitive(PathSensitivity.RELATIVE)
  abstract RegularFileProperty getReadme()
  @InputFile @PathSensitive(PathSensitivity.RELATIVE)
  abstract RegularFileProperty getBom()
  @Input abstract Property<String> getModuleVersion()
  @Input abstract MapProperty<String, String> getVersions()
  @OutputFile abstract RegularFileProperty getMarker()

  @TaskAction
  void verify() {
    LoggingGuide.validate(guide.get().asFile.toPath(), readme.get().asFile.toPath(),
        bom.get().asFile.toPath(), moduleVersion.get(), versions.get())
    File output = marker.get().asFile
    output.parentFile.mkdirs()
    output.text = "Verified Matrix and logging documentation\n"
  }
}
