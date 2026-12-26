# Local SQLite/CAS benchmark with 100,000 expenses

This profile measures the local [SQLite/CAS maintenance tool](../server/tools/keevo_backup.py).
The [fixture generator](../server/tools/benchmark_100k.py) builds a disposable
server schema 3 database with 100,000 synthetic household expenses in BRL,
using seed `5252` and UTC dates in 2020. It inserts one catalog batch and 100
financial batches of 1,000 expenses directly into SQLite. The database has
100 confirmed attachment references to four unique objects. Each object is
either 256 KiB or 20 MiB, depending on the profile.

Each run discards one warm-up and measures three repetitions against the
same source. Every repetition creates a fresh snapshot, verifies its
manifest and objects, queries its CAS references, and imports it as an
isolated recovery candidate. These operations call the maintenance tool's
own functions. A separate timed SQLite query checks expense count and total
integer cents in the candidate. Fixture creation and the final row-by-row
comparisons of aggregates and references are outside the operation timings.
Every round also verifies the recovered objects by size and SHA-256 and
checks that the candidate has zero active devices.

## Reproduce

Run from the repository root on Linux with Python 3.10 or later, SQLite
with JSON support, and `timeout`, `taskset` and `prlimit`. The commands
use one available logical CPU, at most 45 seconds of CPU time, a 60-second
wall-time limit followed by a 3-second termination grace period, a 512 MiB
address-space limit and a 256 MiB per-file limit. Allow about 850 MiB of free
space in the system temporary filesystem for the larger profile. Source,
snapshot and candidate coexist for one round. The script creates fresh,
private temporary directories and removes them when finished.

```sh
cpu=$(python3 -I -S -c 'import os; print(min(os.sched_getaffinity(0)))')
for profile in 256 20480; do
  timeout -k 3s 60s taskset -c "$cpu" \
    prlimit --cpu=45 --as=536870912 --fsize=268435456 --core=0 -- \
    python3 -B -E -S server/tools/benchmark_100k.py --object-kib "$profile" || exit
done
```

The maintenance unit suite also runs entirely on synthetic local files.
All 13 tests passed for this documentation update.

```sh
timeout -k 3s 30s prlimit --cpu=20 --as=536870912 --fsize=134217728 --core=0 -- \
  python3 -B -E -S -m unittest discover -s server/tools -v
```

## Observed results

The documentation rerun used maintenance code at `ee18853`, Linux
`7.3.8-200.fc44.x86_64`, logical CPU 0 on an Intel Core i5-11400H,
Python 3.14.10 and SQLite 3.51.2, with temporary files on `tmpfs`.
The checks passed in every round for 100,000 expenses, 5,005,954,192
centavos, 100 references and four unique objects. Source, snapshot
and candidate each occupied 166,363,136 bytes. Peak process RSS was
30,396 KiB with 1 MiB of unique originals and 30,416 KiB with 80 MiB.

| Operation | 1 MiB wall median (range), ms | 80 MiB wall median (range), ms |
| --- | ---: | ---: |
| Export SQLite snapshot, manifest and objects | 164.006 (163.042–165.917) | 244.222 (241.320–252.687) |
| Open and verify the snapshot and objects | 80.825 (80.626–80.906) | 133.641 (133.085–134.845) |
| Query CAS references | 0.456 (0.452–0.462) | 0.527 (0.510–0.529) |
| Prepare the isolated recovery candidate | 238.402 (238.037–238.947) | 313.543 (311.250–313.745) |
| Query the expense count and total cents | 132.836 (132.593–134.507) | 129.243 (129.106–134.820) |

The benchmark also prints median process CPU time. Use wall time for the
short CAS reference query, which recorded a CPU median of zero in the
1 MiB run. Process RSS includes the generator and excludes `tmpfs` pages.

## Performance comparison

The first 1 MiB profile recorded a median of 171.812 ms for export and
251.840 ms for isolated recovery on the same CPU model with `tmpfs`.
A later controlled comparison used the same generator with the maintenance
tool from `c53649e` and from `ee18853`. The source had no concurrent
writes. The table shows the medians from that comparison.

| Operation | 1 MiB before, ms | 1 MiB after, ms | 80 MiB before, ms | 80 MiB after, ms |
| --- | ---: | ---: | ---: | ---: |
| Export snapshot and objects | 169.571 | 168.425 | 296.200 | 242.661 |
| Open and verify snapshot and objects | 84.377 | 83.875 | 134.010 | 133.999 |
| Query CAS references | 0.454 | 0.451 | 0.497 | 0.497 |
| Prepare an isolated recovery candidate | 245.260 | 241.176 | 423.805 | 314.166 |
| Query the expense count and total cents | 130.040 | 129.677 | 131.245 | 130.194 |

With 80 MiB of originals, export time fell by 18% and candidate preparation
by 26%. With an empty destination CAS, both operations now read the object
volume twice. The tool reads the source to copy it, then reads the synced
temporary file to verify its SHA-256 and length before publishing the same
file with a hard link. Previously export read that volume three times and
recovery four times. If a destination object already exists, including
after a competing copy publishes it, the tool verifies that object in full.
SQLite validation before and after recovery and source manifest validation
remain part of the measured workflow.

The documentation rerun of this comparison with 80 MiB measured medians of
296.872 ms and 242.262 ms for export, and 424.419 ms and 313.827 ms for
recovery, before and after the change. With 1 MiB, the rerun measured
175.511 ms and 176.934 ms for export, and 247.408 ms and 284.044 ms for
recovery. The smaller profile's medians varied between runs.

Use a checkout at `ee18853` or a descendant with the same tool and
generator. Run both versions under the same resource limits.

```sh
scratch=$(mktemp -d ./keevo-performance-baseline.XXXXXX) || exit
trap 'rm -rf -- "$scratch"' EXIT
git show c53649e:server/tools/keevo_backup.py > "$scratch/keevo_backup.py" || exit
cp server/tools/benchmark_100k.py "$scratch/benchmark_100k.py" || exit
cpu=$(python3 -I -S -c 'import os; print(min(os.sched_getaffinity(0)))')
for profile in 256 20480; do
  for benchmark in "$scratch/benchmark_100k.py" server/tools/benchmark_100k.py; do
    timeout -k 3s 60s taskset -c "$cpu" \
      prlimit --cpu=45 --as=536870912 --fsize=268435456 --core=0 -- \
      python3 -B -E -S "$benchmark" --object-kib "$profile" || exit
  done
done
```

## Scope and resource limits

- The source, snapshot and candidate, with all three CAS copies, occupied
  about 479 MiB for the 1 MiB profile and 716 MiB for the 80 MiB profile,
  before filesystem metadata and journals. In regular use, each backup
  generation adds a full SQLite snapshot. The shared backup CAS reuses
  verified objects and retains them independently of snapshot retention.
  Recovery creates another SQLite file and a separate CAS.
- Maintenance streams originals in blocks of at most 128 KiB. It accepts up
  to 10,000 attachment records, 20 MiB per object and a 1 MiB snapshot
  manifest. The tool's 60-second SQLite copy deadline applies to the copy
  step. Verification and CAS copies add time.
- These measurements describe warm-cache SQLite/CAS maintenance on
  `tmpfs` with four unique objects and a quiescent source. Physical
  storage, active WAL writes, thousands of objects, sync API traffic,
  Room, and Android ZIP or UI performance were outside the measurement.
  The portable ZIP and standalone financial JSON both have a 20 MiB
  financial payload limit. At 100,000 expenses that gives an average
  budget below 210 bytes per expense even before the envelope and
  catalogs. [Portable archive limits](backup-completo.md#file-format)
