# JavaFX platform requirements

Use JDK 21. The charts, ggplot, and pict builds share JavaFX 23.0.2 classifier selection based
on the **running JVM's** OS and architecture, not the physical machine's CPU alone.

| OS | JVM architecture | Classifier |
| --- | --- | --- |
| macOS | x64 (`amd64`, `x86_64`, `x64`) | `mac` |
| macOS | ARM64 (`aarch64`, `arm64`) | `mac-aarch64` |
| Linux | x64 | `linux` |
| Linux | ARM64 | `linux-aarch64` |
| Windows | x64, including under ARM64 OS emulation | `win` |

Native Windows ARM64 and 32-bit Windows JVMs have no matching JavaFX 23.0.2 artifacts. Other
unsupported OS/architecture pairs are also rejected. Use an x64 Java 21 JVM under Windows ARM64
emulation to run supported chart builds; this does not establish native ARM64 support.

Unsupported platforms still configure the whole repository successfully. Execution of compile,
Test (including testFast), Groovydoc, Javadoc, and archive tasks in matrix-charts, matrix-ggplot,
and matrix-pict fails in `verifyJavafxPlatform` with an actionable diagnostic. `-Pheadless=true`
does not bypass the guard. Root `build`/`check` aggregate module tasks and therefore also reach
chart guards; unrelated tasks such as `:matrix-core:test` remain usable. Upstream core/stats
compilation can run before a chart guard fails. JavaFX Java-only compilation on unsupported
native platforms is not supported by this build policy.

On a supported JVM, run the standard validation:

```bash
./gradlew :codenarcBuildScripts
./gradlew :matrix-charts:codenarcMain :matrix-ggplot:codenarcMain :matrix-pict:codenarcMain
./gradlew :spotlessCheck
./gradlew :matrix-charts:spotlessCheck :matrix-ggplot:spotlessCheck :matrix-pict:spotlessCheck
./gradlew verifyJavafxPlatformPolicy
./gradlew :matrix-charts:test :matrix-ggplot:test :matrix-pict:test -Pheadless=true
```

The root owns CodeNarc and Spotless checks for `build-logic/javafx-platform`, the included build whose
`se.alipsa.javafx-platform` convention plugin each chart module applies. Root `check`
and `build` include those checks along with the module lifecycle tasks.

## Simulating a platform for guard tests

`verifyJavafxPlatformPolicy` exercises supported tuples, unsupported tuples, and architecture
aliases without loading native libraries. To verify task wiring on the current host, opt in
with `javafx.policyTest=true` and override either/both inputs:

| Property | Default | Meaning |
| --- | --- | --- |
| `javafx.policyTest` | `false` | Enables test-only platform overrides when exactly `true`. |
| `javafx.osName` | JVM `os.name` | Simulated OS input, such as `Windows`. |
| `javafx.osArch` | JVM `os.arch` | Simulated JVM architecture, such as `aarch64` or `x86`. |

```bash
# Must succeed: unrelated module remains usable.
./gradlew :matrix-core:test -Pjavafx.policyTest=true -Pjavafx.osName=Windows -Pjavafx.osArch=aarch64

# Expected failure at verifyJavafxPlatform, including for headless tests.
./gradlew :matrix-charts:test -Pheadless=true -Pjavafx.policyTest=true -Pjavafx.osName=Windows -Pjavafx.osArch=aarch64 --console=plain --info
```

Overrides only change what the guard sees. The JavaFX dependencies on the classpath always
match the running JVM.

Override inputs without the policyTest opt-in are ignored during configuration and rejected as
misuse when a chart guard or the root policy-test task executes. They do not break `help` or
unrelated module tasks. Simulation verifies mapping/guard behavior only; it cannot prove native
loading on another CPU/OS. Use actual platform properties for JavaFX toolkit/export smoke tests,
and record missing hardware or GUI access as a test limitation.
