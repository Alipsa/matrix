#!/usr/bin/env bash
# Usage: bash scripts/profile-logging-configuration.sh [label]
# label defaults to sample; reports are saved under build/reports/logging-configuration/<label>.
# Run before and after the change on the same machine/JDK with no other profiling builds active.
# Build the included plugin first after implementation; preparation is excluded from medians.
set -euo pipefail
cd "$(dirname "$0")/.."
label=${1:-sample}
if [[ ! "$label" =~ ^[a-zA-Z0-9_-]+$ ]]; then
  echo 'Label must contain only letters, digits, underscores or hyphens' >&2
  exit 1
fi
profile_output="build/reports/logging-configuration/$label"
mkdir -p "$profile_output"
printf 'mode,run,milliseconds\n' > "$profile_output/timings.csv"
for mode in uncached cc; do
  cache_flag=--no-configuration-cache
  if [[ "$mode" == cc ]]; then cache_flag=--configuration-cache; fi
  # Run zero warms the daemon or populates the cache; never include it in medians.
  for run in 0 1 2 3 4 5; do
    log="$profile_output/$mode-$run.txt"
    ./gradlew :matrix-core:help --profile "$cache_flag" --console=plain | tee "$log"
    grep -Fq 'BUILD SUCCESSFUL' "$log"
    if [[ "$mode" == cc && "$run" != 0 ]]; then
      grep -Fq 'Configuration cache entry reused.' "$log"
    fi
    python3 - "$profile_output" "$mode" "$run" <<'PY'
import pathlib, re, shutil, sys
output, mode, run = pathlib.Path(sys.argv[1]), sys.argv[2], int(sys.argv[3])
profile = max(pathlib.Path('build/reports/profile').glob('profile-*.html'), key=lambda p: p.stat().st_mtime_ns)
# Preserve each report immediately: multiple fast builds can share the timestamp in its filename.
shutil.copyfile(profile, output / f'{mode}-{run}.html')
match = re.search(r'<td>Total Build Time</td>\s*<td class="numeric">([^<]+)</td>', profile.read_text())
if not match:
    raise SystemExit('Missing Total Build Time in Gradle profile')
value = match.group(1).strip()
parts = re.fullmatch(r'(?:(\d+)m)?([\d.]+)s', value)
if not parts:
    raise SystemExit(f'Unrecognized profile time: {value}')
milliseconds = round((int(parts.group(1) or 0) * 60 + float(parts.group(2))) * 1000)
if run:
    with (output / 'timings.csv').open('a') as stream:
        stream.write(f'{mode},{run},{milliseconds}\n')
PY
  done
done
python3 - "$profile_output/timings.csv" <<'PY'
import csv, statistics, sys
with open(sys.argv[1]) as stream:
    rows = list(csv.DictReader(stream))
for mode in ('uncached', 'cc'):
    values = [int(row['milliseconds']) for row in rows if row['mode'] == mode]
    print(f'{mode}: {values}; median {statistics.median(values)} ms')
PY
