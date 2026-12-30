#!/usr/bin/env groovy
import groovy.json.JsonOutput
import groovy.json.JsonSlurper
import java.nio.file.Files

File root = new File(args ? args[0] : '.').canonicalFile
File temporary = Files.createTempDirectory('matrix-inventory-inheritance').toFile()
try {
  File mapping = new File(temporary, 'scripts/release-all/external-requirements.json')
  mapping.parentFile.mkdirs()
  mapping.text = '{}'
  File manifest = new File(temporary, 'manifest.json')
  manifest.text = JsonOutput.toJson([verificationScope: [':fixture']])
  Closure scan = { File sourceRoot, boolean slow ->
    def builder = new ProcessBuilder('groovy', new File(root, 'scripts/release-all/external-inventory.groovy').path,
      manifest.path, sourceRoot.path).redirectErrorStream(true)
    builder.environment().putAll([RUN_EXTERNAL_TESTS: 'true', RUN_SLOW_TESTS: slow.toString(),
      RELEASE_ALL_DEDICATED_EXTERNAL_TESTS: 'true'])
    Process process = builder.start()
    String output = process.inputStream.text
    [code: process.waitFor(), output: output]
  }
  ['groovy', 'java'].each { language ->
    File sources = new File(temporary, "fixture/src/test/${language}")
    sources.mkdirs()
    File base = new File(sources, "Base.${language}")
    File child = new File(sources, "Child.${language}")
    File unrelated = new File(sources, "Other.${language}")
    base.text = 'package fixture; class Base<T> {}'
    child.text = 'package fixture; class Child extends Base<String> { @org.junit.jupiter.api.Test void test() {} }'
    def result = scan(temporary, true)
    assert result.code == 0: result.output

    // Follow a grandparent even when the intermediate class has no annotations.
    unrelated.text = 'package fixture; @org.junit.jupiter.api.Tag("external") class Ancestor {}'
    base.text = 'package fixture; class Base<T> extends Ancestor {}'
    result = scan(temporary, true)
    assert result.code != 0 && result.output.contains('inherited test tags') && result.output.contains('fixture.Ancestor'): result.output

    unrelated.delete()
    base.text = 'package fixture; @org.junit.jupiter.api.Disabled class Base<T> {}'
    result = scan(temporary, true)
    assert result.code != 0 && result.output.contains('inherited test tags'): result.output

    // A tagged class in a different package cannot turn a library base into a local one.
    base.text = 'package unrelated; @org.junit.jupiter.api.Tag("external") class ArrayList {}'
    child.text = 'package fixture; import java.util.ArrayList; class Child extends ArrayList<String> {}'
    result = scan(temporary, true)
    assert result.code == 0: result.output
    child.text = 'package fixture; class Child extends java.util.ArrayList<String> {}'
    result = scan(temporary, true)
    assert result.code == 0: result.output

    // A composed tag on a superclass must also trigger the diagnostic.
    base.text = 'package fixture; @testutil.Slow class Base<T> {}'
    child.text = 'package fixture; class Child extends Base<String> {}'
    File annotation = new File(temporary, 'fixture/src/test/groovy/Slow.groovy')
    annotation.parentFile.mkdirs()
    annotation.text = 'package testutil; @org.junit.jupiter.api.Tag("slow") @interface Slow {}'
    result = scan(temporary, false)
    assert result.code != 0 && result.output.contains('inherited test tags'): result.output
    annotation.delete()

    // JUnit inherits interface tags too, including generic interfaces and parent interfaces.
    base.text = 'package fixture; @org.junit.jupiter.api.Tag("external") interface Ext<T> {}'
    child.text = 'package fixture; class Child implements Ext<String> { @org.junit.jupiter.api.Test void test() {} }'
    result = scan(temporary, true)
    assert result.code != 0 && result.output.contains('inherited test tags') && result.output.contains('fixture.Ext'): result.output

    base.text = 'package fixture; interface Ext<T> extends Left, Right {}'
    unrelated.text = 'package fixture; interface Left {}\ninterface Right extends Tagged {}\n@org.junit.jupiter.api.Tag("external") interface Tagged {}'
    result = scan(temporary, true)
    assert result.code != 0 && result.output.contains('inherited test tags') && result.output.contains('fixture.Tagged'): result.output

    // Reaching an untagged interface via both sides of a diamond is not a cycle.
    unrelated.text = 'package fixture; interface Left extends Shared {}\ninterface Right extends Shared {}\ninterface Shared {}'
    result = scan(temporary, true)
    assert result.code == 0: result.output

    unrelated.text = 'package fixture; interface Left extends Right {}\ninterface Right extends Left {}'
    result = scan(temporary, true)
    assert result.code != 0 && result.output.contains('Cyclic test-source inheritance'): result.output
    unrelated.delete()
    sources.deleteDir()
  }
  // Exercise the actual repository, including untagged test bases and nested helpers.
  List<String> modules = root.listFiles().findAll { it.directory && it.name.startsWith('matrix-') && it.name != 'matrix-examples' }.collect { ':' + it.name }
  assert !modules.empty
  manifest.text = JsonOutput.toJson([verificationScope: modules])
  // Collect every registered site across slow on/off (dedicated BigQuery included) so the
  // mapping cannot keep entries for deleted, renamed, disabled or untagged tests.
  String prefix = 'External prerequisite triggered by '
  Set<String> triggered = []
  [true, false].each { slow ->
    def result = scan(root, slow)
    assert result.code == 0: result.output
    result.output.eachLine { String line -> if (line.startsWith(prefix)) triggered.add(line.substring(prefix.length())) }
  }
  Set<String> mapped = (new JsonSlurper().parse(new File(root, 'scripts/release-all/external-requirements.json')) as Map).keySet()
  Set<String> stale = mapped - triggered
  assert stale.empty: "Stale external-requirements.json entries match no enabled external-tagged test: ${stale.sort()}"
  println 'Inheritance inventory checks passed: untagged helpers, ancestor tags, disabled bases, generic Java bases, qualified/imported library names, composed tags, interface trees/diamonds/cycles and all repository modules with slow tests on/off; no stale mapping entries.'
} finally {
  temporary.deleteDir()
}
