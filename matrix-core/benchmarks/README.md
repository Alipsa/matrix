# Grouping benchmark (2026-12-18)

Measured on the local Mac with OpenJDK 21.0.12.1, Groovy 6.0.1 and a 512 MiB fixed heap.
The script builds 10,000 rows per case, warms each operation 15 times, and measures 30 iterations.
It reports mean milliseconds and current-thread allocated bytes per operation using the HotSpot ThreadMXBean.
All cases have ten mathematical keys, except signed zero (two). Before normalization, mixed types
have 20 raw keys, decimal scales 30, and signed zero three; the multi-column signed-zero case has
30 raw / 20 normalized keys. Other multi-column cases have the same counts as their single-key versions.

Run from the repository root after `./gradlew :matrix-core:classes`:

```sh
MATRIX_GROOVY_JAR=$(rg --files "$HOME/.gradle/caches/modules-2/files-2.1/org.apache.groovy/groovy/6.0.2" | rg "/groovy-6.0.2.jar$")
java -Xms512m -Xmx512m -cp "$MATRIX_GROOVY_JAR:matrix-core/build/classes/groovy/main:matrix-core/build/resources/main:matrix-groovy-ext/build/classes/groovy/main:matrix-groovy-ext/build/resources/main" groovy.ui.GroovyMain matrix-core/benchmarks/grouping.groovy
```

CSV columns: case, operation (`multi` is groupBy(k, v)), mean milliseconds, allocated bytes per call.
`before.csv` uses the original compiled classes at 3a879fc5. `normalized.csv` is the first implementation
normalizing every numeric cell; `after.csv` is the final implementation with a verified runtime-type
homogeneity scan, signed-zero handling, cached column arrays and an uncaptured primitive row loop.
Each snapshot uses a separate JVM with identical warmup and heap settings. Timing is illustrative:
these short runs are noisy and include sub-matrix construction, not just key hashing. They are not
a statistically controlled throughput claim; allocation is more useful for comparing paths.

| Case | Operation | Before ms | Every-cell ms | Final ms | Before MB | Every-cell MB | Final MB |
| --- | --- | ---: | ---: | ---: | ---: | ---: | ---: |
| integer | split | 2.345 | 2.993 | 2.591 | 9.04 | 9.66 | 9.06 |
| integer | groupBy | 2.064 | 2.035 | 1.853 | 9.02 | 9.75 | 9.03 |
| integer | multi | 2.259 | 3.061 | 2.767 | 9.02 | 9.99 | 9.27 |
| long | split | 1.471 | 5.625 | 2.219 | 8.98 | 9.73 | 9.02 |
| long | groupBy | 2.671 | 2.750 | 2.306 | 9.02 | 9.71 | 9.06 |
| long | multi | 1.786 | 4.463 | 6.041 | 9.02 | 13.80 | 13.50 |
| double | split | 2.074 | 3.591 | 3.106 | 8.98 | 11.45 | 9.02 |
| double | groupBy | 1.685 | 2.178 | 2.719 | 9.02 | 11.46 | 9.03 |
| double | multi | 1.660 | 3.752 | 2.480 | 9.02 | 15.54 | 12.71 |
| mixed | split | 1.540 | 3.526 | 2.181 | 8.98 | 11.35 | 10.69 |
| mixed | groupBy | 1.639 | 2.145 | 1.956 | 9.02 | 11.43 | 10.70 |
| mixed | multi | 1.609 | 4.663 | 2.818 | 9.02 | 15.44 | 12.71 |
| decimal | split | 1.452 | 2.677 | 2.009 | 8.98 | 9.61 | 8.77 |
| decimal | groupBy | 1.722 | 4.827 | 2.445 | 8.99 | 9.74 | 8.78 |
| decimal | multi | 1.864 | 3.821 | 2.013 | 8.99 | 13.82 | 10.81 |
| zero | split | 1.516 | 2.984 | 2.458 | 8.98 | 11.14 | 10.81 |
| zero | groupBy | 1.788 | 2.216 | 2.275 | 9.01 | 11.16 | 10.82 |
| zero | multi | 2.294 | 4.020 | 3.814 | 8.99 | 15.17 | 12.79 |

The fast path skips numeric conversion only after checking actual runtime values; declared schema
alone is insufficient. It merges signed zero explicitly and still normalizes GroupedMatrix probes.
Homogeneous single-key allocation is close to baseline (about 9 MB/call); mixed/scaled keys still pay
for normalization, and some multi-column timings/allocations regress materially. The correctness
change is retained with these costs documented; no general speedup is claimed. Larger workloads and
more forks should guide future optimization. All snapshots preserve source data and first-seen keys.
Grouping regression tests cover mixed types, BigDecimal scale variants, signed zero, aggregate parity,
and raw-key split lookups.


## Index and unique-count benchmark (2026-12-19)

`indexing.groovy` measures `createIndex('k')` and `info()` on 10,000 rows, with 20 warmup
calls and 40 measured calls per case. JVM and heap settings match the grouping benchmark.
Inputs declare Number to preserve their actual runtime classes; the mixed case uses
separate return paths to avoid Groovy ternary numeric promotion. There are ten distinct
mathematical keys, except signed zero (two). CSV columns are case, operation, mean
milliseconds and current-thread allocated bytes per call; the script has no arguments.

`results/index-before.csv` uses a separate build of e63ec1e0 (per-cell canonical
normalization); `results/index-after.csv` uses NumericKeyStrategy. Measurements ran in
separate JVMs sequentially with the same script. To reproduce both from the repository
root with Java 21 (baseline output comes first):

```sh
MATRIX_INDEX_BEFORE=$(mktemp -d)
git archive e63ec1e0 | tar -x -C "$MATRIX_INDEX_BEFORE"
MATRIX_INDEX_SCRIPT="$PWD/matrix-core/benchmarks/indexing.groovy"
MATRIX_INDEX_GROOVY_JAR=$(rg --files "$HOME/.gradle/caches/modules-2/files-2.1/org.apache.groovy/groovy/6.0.2" | rg '/groovy-6.0.2.jar$')
for MATRIX_INDEX_ROOT in "$MATRIX_INDEX_BEFORE" "$PWD"; do
  ./gradlew -p "$MATRIX_INDEX_ROOT" :matrix-core:classes
  java -Xms512m -Xmx512m -cp "$MATRIX_INDEX_GROOVY_JAR:$MATRIX_INDEX_ROOT/matrix-core/build/classes/groovy/main:$MATRIX_INDEX_ROOT/matrix-core/build/resources/main:$MATRIX_INDEX_ROOT/matrix-groovy-ext/build/classes/groovy/main:$MATRIX_INDEX_ROOT/matrix-groovy-ext/build/resources/main" groovy.ui.GroovyMain "$MATRIX_INDEX_SCRIPT"
done
```

| Case | Operation | Before ms | After ms | Before MB | After MB |
| --- | --- | ---: | ---: | ---: | ---: |
| integer | index | 0.491 | 0.488 | 0.347 | 0.348 |
| integer | info | 0.229 | 0.205 | 0.158 | 0.158 |
| long | index | 0.766 | 0.638 | 0.326 | 0.326 |
| long | info | 0.163 | 0.120 | 0.152 | 0.151 |
| double | index | 0.772 | 0.242 | 2.036 | 0.324 |
| double | info | 0.365 | 0.175 | 1.863 | 0.150 |
| mixed | index | 1.040 | 0.920 | 3.102 | 2.902 |
| mixed | info | 0.555 | 0.504 | 2.924 | 2.724 |
| decimal | index | 0.163 | 0.240 | 0.323 | 0.324 |
| decimal | info | 0.126 | 0.126 | 0.147 | 0.147 |
| zero | index | 0.280 | 0.822 | 1.765 | 0.405 |
| zero | info | 0.269 | 0.210 | 1.603 | 0.243 |

Double key allocation fell about 84% for index construction and 92% for `info()`;
signed-zero cases fell about 77% and 85%. Small Integer/Long inputs were already cheap
with cached decimal values and remain close to baseline allocation. Mixed and scaled
inputs keep canonical numeric semantics. These short timing runs are illustrative,
include JIT effects, and contain regressions as well as improvements; they do not
establish a general throughput speedup.
