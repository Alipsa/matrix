package se.alipsa.gradle.logging

import groovy.transform.CompileStatic
import org.gradle.api.DefaultTask
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.MapProperty
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction

/** Opt-in networked compatibility tests using extracted documentation. */
@CompileStatic
abstract class TestLoggingDocExamples extends DefaultTask {
  @InputFile @PathSensitive(PathSensitivity.RELATIVE)
  abstract RegularFileProperty getGuide()
  @Input abstract MapProperty<String, String> getVersions()
  @InputFile @PathSensitive(PathSensitivity.NONE)
  abstract RegularFileProperty getGradleExecutable()
  @Internal abstract DirectoryProperty getWorkDirectory()

  @TaskAction
  void verify() {
    DocExamples.run(guide.get().asFile.toPath(), workDirectory.get().asFile.toPath(),
        gradleExecutable.get().asFile.toPath(), versions.get())
  }
}
