package se.alipsa.gradle.logging

import groovy.transform.CompileStatic
import org.gradle.api.GradleException
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.artifacts.VersionCatalog
import org.gradle.api.artifacts.VersionCatalogsExtension

/** Configures documentation checks using the consuming build's catalog. */
@CompileStatic
class LoggingDocsPlugin implements Plugin<Project> {

  @Override
  void apply(Project project) {
    VersionCatalog catalog = project.extensions.getByType(VersionCatalogsExtension).named('libs')
    Map<String, String> versions = [:]
    ['slf4j', 'log4j', 'logback', 'groovy'].each { String name ->
      String alias = "v_${name}"
      def version = catalog.findVersion(alias)
      if (!version.present) {
        throw new GradleException("Missing version alias '${alias}' in catalog 'libs'")
      }
      versions.put(name, version.get().requiredVersion)
    }
    def checker = project.tasks.register('checkDocumentedVersion', CheckLoggingDocs) { CheckLoggingDocs task ->
      task.group = 'verification'
      task.description = 'Checks Matrix and logging dependency examples against release versions.'
      task.guide.set(project.rootProject.layout.projectDirectory.file('docs/logging.md'))
      task.readme.set(project.layout.projectDirectory.file('README.md'))
      task.bom.set(project.rootProject.layout.projectDirectory.file('matrix-bom/bom.xml'))
      task.moduleVersion.set(project.version.toString() - '-SNAPSHOT')
      task.versions.set(versions)
      task.marker.set(project.layout.buildDirectory.file('verification/documented-version.txt'))
    }
    project.tasks.register('testLoggingDocExamples', TestLoggingDocExamples) { TestLoggingDocExamples task ->
      task.group = 'verification'
      task.description = 'Compiles guide examples; requires Maven >= 3.9.9, JDK 21 and network access.'
      task.guide.set(project.rootProject.layout.projectDirectory.file('docs/logging.md'))
      task.versions.set(versions)
      task.gradleExecutable.set(project.rootProject.layout.projectDirectory.file(
          System.getProperty('os.name').startsWith('Windows') ? 'gradlew.bat' : 'gradlew'))
      task.workDirectory.set(project.layout.buildDirectory.dir('logging-doc-examples'))
    }
    project.tasks.named('check').configure { it.dependsOn(checker) }
  }
}
