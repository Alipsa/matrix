# Maven-BOM release history

## v3.0.0 (unreleased)
- Update the managed Groovy runtime from 6.0.0 to 6.0.1.
- The managed Matrix modules are built with Groovy 6.0.1 and require a Groovy 6 runtime; declare `org.apache.groovy` 6.0.0 or later.

## v2.6.0, 2026-09-22

### Remove matrix-smile
matrix-smile is now excluded from the bom and the matrix-all packages since the GPL nature of smile-core would otherwise force users to adhere to the GPL license of any derived product. 
If you have a GPL project and want to use matrix-smile, you can just add the dependency directly instead.

### Add new matrix-jupyter module

Dependency changes:
- Add matrix-jupyter 0.1.0
- Upgrade matrix-arff 0.2.1 -> 0.3.0
- Upgrade matrix-avro 0.3.0 -> 0.3.1
- Upgrade matrix-bigquery 0.7.0 -> 0.7.1
- Upgrade matrix-charts 0.5.0 -> 0.6.0
- Upgrade matrix-core 3.8.0 -> 3.9.0
- Upgrade matrix-csv 2.4.0 -> 2.5.0
- Upgrade matrix-datasets 2.2.0 -> 2.2.1
- Upgrade matrix-ggplot 0.5.0 -> 0.6.0
- Upgrade matrix-groovy-ext 0.3.0 -> 0.4.0
- Upgrade matrix-gsheets 0.2.1 -> 0.3.0
- Upgrade matrix-json 2.3.1 -> 2.3.2
- Upgrade matrix-logging 0.1.1 -> 0.1.2
- Upgrade matrix-parquet 0.6.0 -> 0.7.0
- Upgrade matrix-pict 0.5.0 -> 0.6.0
- Upgrade matrix-spreadsheet 2.4.1 -> 2.5.0
- Upgrade matrix-sql 2.4.0 -> 2.5.0
- Upgrade matrix-stats 2.5.2 -> 2.5.3
- Upgrade matrix-tablesaw 0.3.2 -> 0.4.0
- Upgrade matrix-xchart 0.3.2 -> 0.4.0

## v2.5.1, 2026-07-10
Pom files available at maven central
- [matrix-bom](https://repo1.maven.org/maven2/se/alipsa/matrix/matrix-bom/2.5.1/matrix-bom-2.5.1.pom)
- [matrix-all](https://repo1.maven.org/maven2/se/alipsa/matrix/matrix-all/2.5.1/matrix-all-2.5.1.pom)

Dependency changes:
- Upgrade matrix-bigquery 0.6.1 -> 0.7.0
- Upgrade matrix-gsheets 0.2.0 -> 0.2.1
- Upgrade matrix-json 2.3.0 -> 2.3.1
- Upgrade matrix-logging 0.1.0 -> 0.1.1
- Upgrade matrix-spreadsheet 2.4.0 -> 2.4.1
- Upgrade matrix-stats 2.5.1 -> 2.5.2
- Upgrade matrix-tablesaw 0.3.1 -> 0.3.2
- Upgrade matrix-xchart 0.3.1 -> 0.3.2

## v2.5.0, 2026-07-04
Pom files available at maven central
- [matrix-bom](https://repo1.maven.org/maven2/se/alipsa/matrix/matrix-bom/2.5.0/matrix-bom-2.5.0.pom)
- [matrix-all](https://repo1.maven.org/maven2/se/alipsa/matrix/matrix-all/2.5.0/matrix-all-2.5.0.pom)

Dependency changes:
- Add matrix-ggplot 0.5.0 (new)
- Add matrix-logging 0.1.0 (new)
- Add matrix-pict 0.5.0 (new)
- Upgrade matrix-core 3.6.0 -> 3.8.0
- Upgrade matrix-stats 2.3.0 -> 2.5.1
- Upgrade matrix-sql 2.3.0 -> 2.4.0
- Upgrade matrix-spreadsheet 2.3.0 -> 2.4.0
- Upgrade matrix-datasets 2.1.2 -> 2.2.0
- Upgrade matrix-json 2.1.2 -> 2.3.0
- Upgrade matrix-csv 2.2.2 -> 2.4.0
- Upgrade matrix-parquet 0.4.0 -> 0.6.0
- Upgrade matrix-bigquery 0.5.1 -> 0.6.1
- Upgrade matrix-charts 0.4.0 -> 0.5.0
- Upgrade matrix-xchart 0.2.3 -> 0.3.1
- Upgrade matrix-tablesaw 0.2.2 -> 0.3.1
- Upgrade matrix-gsheets 0.1.1 -> 0.2.0
- Upgrade matrix-arff 0.1.0 -> 0.2.1
- Upgrade matrix-avro 0.1.0 -> 0.3.0
- Upgrade matrix-groovy-ext 0.1.0 -> 0.3.0
- Upgrade matrix-smile 0.1.0 -> 0.2.0

## v2.4.0, 2026-01-31
Pom files available at maven central
- [matrix-bom](https://repo1.maven.org/maven2/se/alipsa/matrix/matrix-bom/2.4.0/matrix-bom-2.4.0.pom)
- [matrix-all](https://repo1.maven.org/maven2/se/alipsa/matrix/matrix-all/2.4.0/matrix-all-2.4.0.pom)

Dependency changes:
- Add matrix-arff 0.1.0 (new)
- Add matrix-avro 0.1.0 (new)
- Add matrix-groovy-ext 0.1.0 (new)
- Add matrix-smile 0.1.0 (new)
- Upgrade matrix-core 3.5.0 -> 3.6.0
- Upgrade matrix-stats 2.2.0 -> 2.3.0
- Upgrade matrix-sql 2.1.1 -> 2.3.0
- Upgrade matrix-spreadsheet 2.2.1 -> 2.3.0
- Upgrade matrix-datasets 2.1.1 -> 2.1.2
- Upgrade matrix-json 2.1.1 -> 2.1.2
- Upgrade matrix-csv 2.2.1 -> 2.2.2
- Upgrade matrix-parquet 0.3.0 -> 0.4.0
- Upgrade matrix-bigquery 0.4.0 -> 0.5.1
- Upgrade matrix-charts 0.3.1 -> 0.4.0
- Upgrade matrix-xchart 0.2.2 -> 0.2.3
- Upgrade matrix-tablesaw 0.2.1 -> 0.2.2
- Upgrade matrix-gsheets 0.0.1 -> 0.1.1

## v2.3.0, 2025-09-06
Pom file available at [maven central](https://repo1.maven.org/maven2/se/alipsa/matrix/matrix-bom/2.3.0/matrix-bom-2.3.0.pom)

## v2.2.2, 2025-07-19
Pom file available at [maven central](https://repo1.maven.org/maven2/se/alipsa/matrix/matrix-bom/2.2.3/matrix-bom-2.2.3.pom)
- Upgrade matrix-core 3.4.0 -> 3.4.1
- Upgrade matrix-bigquery 0.3.1 -> 0.3.2
- Upgrade matrix-tablesaw 0.2.0 -> 0.2.1
- Upgrade matrix-spreadsheet 2.2.0 -> 2.2.1
- Upgrade matrix-datasets 2.2.0 -> 2.2.1
- Upgrade matrix-charts 0.3.0 -> 0.3.1

## v2.2.2, 2025-07-10
Pom file available at [maven central](https://repo1.maven.org/maven2/se/alipsa/matrix/matrix-bom/2.2.2/matrix-bom-2.2.2.pom)
- Upgrade matrix-core 3.3.0 -> 3.4.0
- Upgrade matrix-csv 2.2.0 -> 2.2.1
- Upgrade matrix-bigquery 0.3.0 -> 0.3.1

## v2.2.1, 2025-06-03
Pom file available at [maven central](https://repo1.maven.org/maven2/se/alipsa/matrix/matrix-bom/2.2.1/matrix-bom-2.2.1.pom)
- Upgrade matrix-core 3.2.0 -> 3.3.0
- Upgrade matrix-csv 2.1.0 -> 2.2.0
- Upgrade matrix-bigquery 0.2.0 -> 0.3.0
- Upgrade matrix-stats 2.1.0 -> 2.2.0
- Upgrade matrix-sql 2.1.0 -> 2.1.1
- Upgrade matrix-datasets 2.0.1 -> 2.1.0
- Upgrade matrix-spreadsheet 2.1.0 -> 2.2.0
- Upgrade matrix-parquet 0.1.0 -> 0.3.0
- Upgrade matrix-bigquery 0.1.0 -> 0.3.0
- Upgrade matrix-xchart 0.2.0 -> 0.2.1
- 
## v2.2.0, 2025-04-01
Pom file available at [maven central](https://repo1.maven.org/maven2/se/alipsa/matrix/matrix-bom/2.2.0/matrix-bom-2.2.0.pom)

- Upgrade matrix-core 3.1.0 -> 3.2.0
- Upgrade matrix-stats 2.0.0 -> 2.1.0
- Upgrade matrix-sql 2.0.1 -> 2.1.0
- Upgrade matrix-json 2.0.0 -> 2.1.0
- Upgrade matrix-csv 2.0.0 -> 2.1.0
- Upgrade matrix-charts 0.2 -> 0.3.0
- Upgrade matrix-xchart 0.1 -> 0.2.0
- Upgrade matrix-tablesaw 0.1 -> 0.2.0

## v2.1.0, 2025-03-26
- Upgrade matrix-core 3.0.0 -> 3.1.0
- Upgrade matrix-sql 2.0.0 -> 2.0.1
- Upgrade matrix-datasets 2.0.0 -> 2.0.1
- Upgrade matrix-spreadsheet 2.0.0 -> 2.1.0

## v2.0.0, 2025-03-12
- Upgrade all modules due to bump to jdk 21 as min version

## v1.1.2, 2025-02-21
- Upgrade matrix core 2.3.0 -> 2.3.1

## v1.1.1, 2025-02-17
- Bump matrix-spreadsheet 1.2.0 -> 1.2.1

## v1.1.0, 2025-02-16
Matrix modules defined in this version are
- matrix-core Version 2.3.0
- matrix-stats Version 1.1.0 (no change since bom 1.0.0)
- matrix-sql Version 1.1.1
- matrix-datasets Version 1.1.0 (no change since bom 1.0.0)
- matrix-spreadsheet Version 1.2.0
- matrix-json Version 1.1.0 (no change since 1.0.0)
- matrix-csv Version 1.1.0 (no change since 1.0.0)
- matrix-parquet Version 0.1
- matrix-bigquery Version 0.1
- matrix-charts Version 0.1

## v1.0.0, 2025-01-24
Initial release
