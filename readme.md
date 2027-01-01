![Groovy](https://img.shields.io/badge/groovy-4298B8.svg?style=for-the-badge&logo=apachegroovy&logoColor=white)
![Java](https://img.shields.io/badge/java-%23ED8B00.svg?style=for-the-badge&logo=openjdk&logoColor=white)
# Matrix
This is a Groovy library (that also works in Java) to make it easy to work with
a matrix (tabular i.e. 2-dimensional) data. Whenever you have a structure like this
List<List<?>> (typically defined in 
Groovy like this `def myList = [ [1,2,3], [3.4, 7.12, 0.19] ]`) a Matrix or
a Grid can greatly enhance the experience of working with that data structure.

The Matrix project consists of the following modules:
1. _[matrix-core](https://github.com/Alipsa/matrix/blob/main/matrix-core/readme.md)_ The matrix-core is the heart of the matrix project. It
   contains the Matrix and Grid classes as well as several utility classes to
   do basic statistics (sum, mean, median, sd, variance, counts, frequency etc.) and to
   convert data into various shapes and formats
   See [tests](https://github.com/Alipsa/matrix/blob/main/matrix-core/src/test/groovy/MatrixTest.groovy) for more usage examples or
   the [javadocs](https://javadoc.io/doc/se.alipsa.matrix/matrix-core/latest/index.html) for more info.
1. _[matrix-arff](https://github.com/Alipsa/matrix/blob/main/matrix-arff/README.md)_ provides reading and writing of ARFF (Attribute-Relation File Format) files.
1. _[matrix-avro](https://github.com/Alipsa/matrix/blob/main/matrix-avro/README.md)_ provides ways to import and export between Matrix and [Avro](https://avro.apache.org/). 
1. _[matrix-bigquery](https://github.com/Alipsa/matrix/blob/main/matrix-bigquery/readme.md)_
   provides ways to import and export between Matrix and [Google Big Query](https://cloud.google.com/bigquery).
1. _[matrix-bom](https://github.com/Alipsa/matrix/blob/main/matrix-bom/readme.md)_ Bill of materials for simpler dependency management.
1. _[matrix-charts](https://github.com/Alipsa/matrix/blob/main/matrix-charts/README.md)_ provides the Charm grammar-of-graphics rendering engine and export utilities for creating charts in various formats (file, JavaFX, SVG) based on Matrix data.
1. _[matrix-csv](https://github.com/Alipsa/matrix/blob/main/matrix-csv/README.md)_ provides a more advanced way to import and export between a Matrix and a CSV file using commons-csv(matrix-core has basic support
   for doing this built in)
1. _[matrix-datasets](https://github.com/Alipsa/matrix/blob/main/matrix-datasets/README.md)_ contains some common datasets used in R and Python such as mtcars, iris, diamonds, plantgrowth, toothgrowth etc.
1. _[matrix-ggplot](https://github.com/Alipsa/matrix/blob/main/matrix-ggplot/README.md)_ provides a ggplot2-style charting API (very close to the ggplot2 library in R). Delegates to the Charm engine in matrix-charts.
1. _[matrix-groovy-ext](https://github.com/Alipsa/matrix/blob/main/matrix-groovy-ext/README.md)_ provides Groovy extensions for more idiomatic numeric operations with Matrix.
1. _[matrix-gsheets](https://github.com/Alipsa/matrix/blob/main/matrix-gsheets/readme.md)_ provides ways to import and export between a Matrix and a Google Sheets spreadsheet
1. _[matrix-json](https://github.com/Alipsa/matrix/blob/main/matrix-json/README.md)_ provides ways to import and export between a Matrix and Json
1. _[matrix-jupyter](https://github.com/Alipsa/matrix/blob/main/matrix-jupyter/README.md)_ provides Jupyter MIME renderers for Matrix tables and SVG charts.
1. _[matrix-logging](https://github.com/Alipsa/matrix/blob/main/matrix-logging/README.md)_ optional convenience logging setup for Groovy scripts and small tools.
1. _[matrix-parquet](https://github.com/Alipsa/matrix/blob/main/matrix-parquet/readme.md)_ provides ways to import and export between Matrix and [Parquet](https://parquet.apache.org/). 
1. _[matrix-pict](https://github.com/Alipsa/matrix/blob/main/matrix-pict/README.md)_ provides a familiar chart-type-first API for common visualizations such as bar, line, area, pie, scatter, bubble, histogram, and box charts. Delegates to the Charm engine in matrix-charts.
1. _[matrix-smile](https://github.com/Alipsa/matrix/blob/main/matrix-smile/README.md)_ Integration between Matrix and the Smile library (Statistical Machine Intelligence and Learning Engine).
1. _[matrix-spreadsheet](https://github.com/Alipsa/matrix/blob/main/matrix-spreadsheet/README.md)_ provides ways to import and export between a Matrix and an Excel or OpenOffice Calc spreadsheet
1. _[matrix-sql](https://github.com/Alipsa/matrix/blob/main/matrix-sql/readme.md)_ relational database interaction
1. _[matrix-stats](https://github.com/Alipsa/matrix/blob/main/matrix-stats/README.md)_ The stats library contains statistical methods and tests including
   correlations, normalization, regression, formula/model-frame workflows, linear algebra, interpolation, t-tests, time-series diagnostics, numerical solvers, distributions, and clustering.
1. _[matrix-tablesaw](https://github.com/Alipsa/matrix/blob/main/matrix-tablesaw/readme.md)_ interoperability between Matrix and the [Tablesaw](https://github.com/jtablesaw/tablesaw) library. Experimental
1. _[matrix-xchart](https://github.com/Alipsa/matrix/blob/main/matrix-xchart/README.md)_ allows you to create charts in various formats (file, svg, swing) based on Matrix data and the [XChart library](https://github.com/knowm/XChart).

## Setup
Maintainers can use [`releaseAll.sh`](docs/releaseAll.md) to release eligible modules together in one Central bundle.

To list the library modules in API update order, use [`buildOrder.sh`](buildOrder.sh) with JDK 21 configured:

```bash
./buildOrder.sh
./buildOrder.sh --help
```

With no arguments, the script reads the current Gradle production project dependencies and prints a table
of numbered layers. Modules within a row have no production dependencies on each other. It includes
`compileOnly` dependencies and excludes test dependencies, example projects and Maven BOM aggregators.
`--help` (or `-h`) prints usage without starting Gradle. The script also works when called by path from
another directory. For the actual task execution order, including test prerequisites, use
`./gradlew build --dry-run --console=plain`. The report does not build or publish modules.
To verify the reporter against isolated dependency graphs, run `./scripts/test-build-order.sh`.

Matrix targets Groovy 6 and JDK 21. Binary builds can be downloaded
from the [Matrix project release page](https://github.com/Alipsa/matrix/releases) but if you use a build system that 
handles dependencies via maven central (gradle, maven ivy etc.) you can add your dependencies from there
. The group name is se.alipsa.matrix. 
The version numbers of the matrix modules does not align with each other so a way to handle this in a simpler way is to 
use the bom file.

An example for matrix-core is as follows for Gradle
```groovy
implementation(platform('se.alipsa.matrix:matrix-bom:2.6.0'))
implementation('se.alipsa.matrix:matrix-core')
```
...or the following for maven
```xml
<project>
   ...
   <dependencyManagement>
      <dependencies>
         <dependency>
            <groupId>se.alipsa.matrix</groupId>
            <artifactId>matrix-bom</artifactId>
            <version>2.6.0</version>
            <type>pom</type>
            <scope>import</scope>
         </dependency>
      </dependencies>
   </dependencyManagement>
   <dependencies>
      <dependency>
         <groupId>se.alipsa.matrix</groupId>
         <artifactId>matrix-core</artifactId>
      </dependency>
      <dependency>
         <groupId>org.apache.groovy</groupId>
         <artifactId>groovy-all</artifactId>
         <version>6.0.2</version>
      </dependency>
   </dependencies>
   ...
</project>
```

## Matrix-all convenience dependency

When you want every Matrix module and its transitive dependencies, `matrix-all`
is a convenient alternative to importing `matrix-bom` and selecting individual
modules. It is simpler, but less flexible and brings in more dependencies.

`matrix-all` intentionally does not include a Groovy runtime, so add the
Groovy version your application uses explicitly:

```groovy
implementation('org.apache.groovy:groovy-all:6.0.2')
implementation('se.alipsa.matrix:matrix-all:2.6.0')
```

```xml
<project>
   ...
   <dependencies>
      <dependency>
         <groupId>org.apache.groovy</groupId>
         <artifactId>groovy-all</artifactId>
         <version>6.0.2</version>
      </dependency>
      <dependency>
         <groupId>se.alipsa.matrix</groupId>
         <artifactId>matrix-all</artifactId>
         <version>2.6.0</version>
      </dependency>
   </dependencies>
   ...
</project>
```

## Logging

Matrix itself does not require SLF4J, Log4j, JUL, or any other logging
framework. Matrix logs through a small `matrix-core` logger backed by the JDK
`System.Logger` facade.

Some Matrix modules use third-party libraries that log through SLF4J, Log4j,
JUL, or JDK Platform Logging. Applications should choose one logging backend
and route the other logging APIs into it. Groovy script users who want an
out-of-the-box default can add `matrix-logging`. See
[Logging setup](docs/logging.md) for Gradle and Maven examples for
SLF4J/Logback, Log4j 2, and JUL.

## Java Version Requirements

The project requires **JDK 21**. While some modules may work with higher JDK versions, the following constraints apply:

| Module(s)                   | Constraint | Reason                                                                                |
|-----------------------------|------------|---------------------------------------------------------------------------------------|
| matrix-parquet, matrix-avro | JDK 21 max | Hadoop 3.4.x dependencies do not support JDK 22+                                      |
| matrix-charts               | JDK 21 max | JavaFX 23.x is the latest version compatible with JDK 21; JavaFX 24+ requires JDK 22+ |
| matrix-smile                | JDK 21 min | Smile 4.x is used (requires at least java 21; Smile 5+ requires Java 25)              |

Since Matrix is a library, it makes sense to stay on java 21 to ensure compatibility across all modules for the foreseeable future.
These constraints are enforced in `build.gradle` via dependency version ceiling rules.
JavaFX classifier selection and supported JVM architectures for the chart modules are documented
in [JavaFX platform requirements](docs/javafx-platforms.md).

For more information see the [tutorial](docs/tutorial/outline.md) and the readme file and test classes in each subproject.
<!---
[Cookbook](docs/cookbook/cookbook.md)
-->
