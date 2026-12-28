import static org.junit.jupiter.api.Assertions.*

import org.junit.jupiter.api.Test

class DocumentationPolishTest {

  @Test
  void testPublishedNormalityExamplesRunVerbatim() {
    ['README.md', '../docs/tutorial/17-matrix-smile.md', '../docs/cookbook/matrix-smile.md'].each { String name ->
      String text = new File(name).getText('UTF-8')
      int section = text.indexOf('### Calibrated normality tests (v0.3.0)')
      assertTrue(section >= 0)
      def matcher = text.substring(section) =~ /```groovy\n([\s\S]*?)```/
      assertTrue(matcher.find())
      new GroovyShell(getClass().classLoader).evaluate(matcher.group(1))
    }
  }

}
