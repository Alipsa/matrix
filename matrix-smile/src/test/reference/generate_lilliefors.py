"""Regenerate licensed calibration data and independent ddof=1 fixtures.

From the repository root, using a separate Python environment:
  pip install -r matrix-smile/src/test/reference/requirements.txt
  python matrix-smile/src/test/reference/generate_lilliefors.py

Source release: https://github.com/statsmodels/statsmodels/tree/v0.14.6
See the generated META-INF/statsmodels-LICENSE.txt notice.
"""

import csv
import hashlib
from pathlib import Path
import shutil

import numpy as np
from scipy.stats import norm
import statsmodels
from statsmodels.stats import _lilliefors as lf

assert statsmodels.__version__ == "0.14.6"
module = Path(__file__).resolve().parents[3]
output = module / "build/lilliefors-reference"
output.mkdir(parents=True, exist_ok=True)
table = lf.lilliefors_table_norm

with (output / "normal-table.csv").open("w", encoding="utf-8", newline="") as stream:
    writer = csv.writer(stream, lineterminator="\n")
    writer.writerow(["n"] + list(table.alpha))
    for size, row in zip(table.size, table.crit_table):
        writer.writerow([int(size)] + list(row))

params = lf.asymp_critical_values["normal"]
with (output / "normal-asymptotic.csv").open("w", encoding="utf-8", newline="") as stream:
    writer = csv.writer(stream, lineterminator="\n")
    for percentile in sorted(params, reverse=True):
        writer.writerow(params[percentile])

with (output / "calibration-reference.csv").open("w", encoding="utf-8", newline="") as stream:
    writer = csv.writer(stream, lineterminator="\n")
    writer.writerow(["n", "d", "p"])
    for size in [5, 6, 20, 23, 25, 100, 101, 300, 1600, 2000, 100000]:
        for scaled_distance in [0.01, 0.5, 0.8, 0.82, 0.9, 1.2, 2.5]:
            distance = scaled_distance / np.sqrt(size)
            probability = lf.pval_lf(distance, size)
            if probability > 0.1:
                probability = table.prob(distance, size)
            writer.writerow([size, distance, probability])

with (output / "sample-reference.csv").open("w", encoding="utf-8", newline="") as stream:
    writer = csv.writer(stream, lineterminator="\n")
    writer.writerow(["n", "d", "p"])
    for size in [5, 20, 23, 100, 101, 300, 1600, 2000]:
        sample = np.array([np.sin(i * 0.37) + 0.4 * np.cos(i * 0.11) for i in range(size)])
        distance, probability = lf.kstest_fit(sample, pvalmethod="approx")
        writer.writerow([size, distance, probability])

license_file = Path(statsmodels.__file__).parent.parent / "statsmodels-0.14.6.dist-info/licenses/LICENSE.txt"
(output / "statsmodels-LICENSE.txt").write_text(
    "Statsmodels 0.14.6: Lilliefors calibration data and interpolation/formula adaptation.\n"
    "Source: https://github.com/statsmodels/statsmodels/tree/v0.14.6\n\n"
    + license_file.read_text(encoding="utf-8"),
    encoding="utf-8",
)
for path in sorted(output.iterdir()):
    print(path.name, hashlib.sha256(path.read_bytes()).hexdigest())

for filename in ["normal-table.csv", "normal-asymptotic.csv"]:
    destination = module / "src/main/resources/se/alipsa/matrix/smile/stats/lilliefors" / filename
    destination.parent.mkdir(parents=True, exist_ok=True)
    shutil.copyfile(output / filename, destination)
for filename in ["sample-reference.csv", "calibration-reference.csv"]:
    shutil.copyfile(output / filename, module / "src/test/resources/lilliefors" / filename)
shutil.copyfile(output / "statsmodels-LICENSE.txt", module / "src/main/resources/META-INF/statsmodels-LICENSE.txt")

# Independent simulation oracle for the Java local-RNG calibration test.
sample = np.array([1.0, 4.0, 3.0, 2.0, 7.0])
size = len(sample)
standardized = np.sort((sample - sample.mean()) / sample.std(ddof=1))
cdf = norm.cdf(standardized)
observed = max(np.max(np.arange(1, size + 1) / size - cdf), np.max(cdf - np.arange(size) / size))
simulated = np.random.default_rng(42).normal(size=(20000, size))
simulated = (simulated - simulated.mean(axis=1, keepdims=True)) / simulated.std(axis=1, ddof=1, keepdims=True)
cdf = norm.cdf(np.sort(simulated, axis=1))
distances = np.maximum(
    (np.arange(1, size + 1) / size - cdf).max(axis=1),
    (cdf - np.arange(size) / size).max(axis=1),
)
probability = ((distances >= observed).sum() + 1) / 20001
print(f"Independent N(0,1) simulation: n={size}, resamples=20000, seed=42, p={probability}")
