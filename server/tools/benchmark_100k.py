#!/usr/bin/env python3
"""Benchmark the local SQLite/CAS maintenance tools on disposable data."""

import argparse
from contextlib import closing
from datetime import datetime, timedelta, timezone
from hashlib import sha256
import json
import os
from pathlib import Path
from random import Random
import resource
import signal
import sqlite3
from statistics import median
import sys
from tempfile import TemporaryDirectory
from time import perf_counter_ns, process_time_ns
from uuid import UUID

import keevo_backup as backup


EXPENSES = 100_000
SEED = 5252
BATCH_SIZE = 1000
REPETITIONS = 3
DEFAULT_ORIGINAL_KIB = 256
START = datetime(2020, 1, 1, tzinfo=timezone.utc)
STAMP = START.isoformat()

# Server schema 3. Ingestion here prepares a fixture outside the timed profile.
SCHEMA = """
PRAGMA foreign_keys=ON;
PRAGMA user_version=3;
CREATE TABLE dataset (singleton INTEGER PRIMARY KEY CHECK (singleton = 1), id TEXT NOT NULL UNIQUE);
CREATE TABLE invitations (digest TEXT PRIMARY KEY NOT NULL, expires_at INTEGER NOT NULL,
    permissions INTEGER NOT NULL DEFAULT 15 CHECK (permissions BETWEEN 0 AND 15));
CREATE TABLE devices (id TEXT PRIMARY KEY NOT NULL, name TEXT NOT NULL, token_digest TEXT NOT NULL UNIQUE,
    active INTEGER NOT NULL CHECK (active IN (0, 1)),
    permissions INTEGER NOT NULL DEFAULT 15 CHECK (permissions BETWEEN 0 AND 15));
CREATE TABLE aggregates (kind TEXT NOT NULL, id TEXT NOT NULL, revision INTEGER NOT NULL CHECK (revision > 0),
    payload TEXT, PRIMARY KEY (kind, id));
CREATE TABLE change_batches (cursor INTEGER PRIMARY KEY, payload TEXT NOT NULL);
CREATE TABLE operations (device_id TEXT NOT NULL REFERENCES devices(id), operation_id TEXT NOT NULL,
    digest TEXT NOT NULL, cursor INTEGER NOT NULL REFERENCES change_batches(cursor), PRIMARY KEY (device_id, operation_id));
CREATE TABLE attachment_refs (id TEXT PRIMARY KEY NOT NULL, expense_id TEXT NOT NULL, sha256 TEXT NOT NULL,
    name TEXT NOT NULL, mime TEXT NOT NULL, size INTEGER NOT NULL CHECK (size > 0), added_at TEXT NOT NULL,
    owner_id TEXT NOT NULL REFERENCES devices(id), cursor INTEGER UNIQUE,
    deleted INTEGER NOT NULL DEFAULT 0 CHECK (deleted IN (0, 1)));
INSERT INTO dataset VALUES (1, 'synthetic-dataset');
INSERT INTO devices VALUES ('synthetic-device', 'Fixture', '', 1, 15);
"""
EXPENSE_DEFAULTS = dict(space="HOME", categoryId="synthetic-category", currency="BRL", zoneId="UTC",
                        paymentId="synthetic-payment", merchantId=None, vehicleId=None, note="", place="",
                        latitude=None, longitude=None, fuelLiters=None, odometer=None, fuelType="",
                        fullTank=False, createdAt=STAMP, updatedAt=STAMP, entryKind="OTHER", unitPrice=None,
                        missedPrevious=False, importKey=None, driverId=None, fuelId=None, fuelUnit="LITER",
                        distanceUnit="KM", serviceItems=[], discountCents=0, reasonId=None, externalSource=None,
                        timeKnown=True, description="Synthetic expense")
FINANCIAL_TOTAL = """
    SELECT count(*), sum(json_extract(payload, '$.body.amountCents'))
    FROM aggregates WHERE kind = 'EXPENSE' AND payload IS NOT NULL
"""


def compact(value):
    return json.dumps(value, ensure_ascii=False, separators=(",", ":"))


def aggregate(kind, position, body):
    return dict(key=dict(kind=kind, id=body["id"]), revision=1, value=dict(position=position, body=body))


def write_batch(db, cursor, changes):
    db.executemany("INSERT INTO aggregates VALUES (?, ?, 1, ?)", (
        (change["key"]["kind"], change["key"]["id"], compact(change["value"])) for change in changes
    ))
    operation = str(UUID(int=cursor))
    batch = compact(dict(cursor=cursor, aggregates=changes, deviceId="synthetic-device", operationId=operation))
    db.execute("INSERT INTO change_batches VALUES (?, ?)", (cursor, batch))
    # No replay requests are made against this fixture.
    db.execute("INSERT INTO operations VALUES ('synthetic-device', ?, 'fixture', ?)", (operation, cursor))


def create_fixture(source, cas, original_bytes):
    originals = []
    for index in range(4):
        header = f"%PDF-1.4\n% Keevo synthetic object {index}\n".encode()
        checksum = sha256(header)
        temporary = cas / "synthetic-object.tmp"
        remaining = original_bytes - len(header)
        padding = b" " * (64 * 1024)
        with temporary.open("wb") as file:
            file.write(header)
            while remaining:
                chunk = padding[:remaining]
                file.write(chunk)
                checksum.update(chunk)
                remaining -= len(chunk)
        digest = checksum.hexdigest()
        path = cas / digest[:2] / digest
        path.parent.mkdir(exist_ok=True)
        temporary.rename(path)
        originals.append(digest)

    random = Random(SEED)
    total = 0
    with closing(sqlite3.connect(source)) as db, db:
        db.executescript(SCHEMA)
        write_batch(db, 1, [
            aggregate("CATEGORY", 0, dict(id="synthetic-category", space="HOME", group="Outras",
                                          name="Synthetic", archived=False, updatedAt=STAMP)),
            aggregate("PAYMENT", 0, dict(id="synthetic-payment", type="PIX", name="Synthetic",
                                         color=0xFF87CEEB, lastFour="", archived=False, updatedAt=STAMP)),
        ])
        for offset in range(0, EXPENSES, BATCH_SIZE):
            changes = []
            for position in range(offset, offset + BATCH_SIZE):
                cents = random.randrange(100, 100_001)
                total += cents
                occurred = START + timedelta(minutes=random.randrange(366 * 24 * 60))
                expense = dict(EXPENSE_DEFAULTS, id=f"synthetic-{position:06}", amountCents=cents,
                               occurredAt=occurred.isoformat())
                changes.append(aggregate("EXPENSE", position, expense))
            index = offset // BATCH_SIZE
            write_batch(db, index + 2, changes)
            db.execute("INSERT INTO attachment_refs VALUES (?, ?, ?, 'Synthetic.pdf', 'application/pdf', "
                       "?, ?, 'synthetic-device', ?, 0)",
                       (f"synthetic-ref-{index}", changes[0]["key"]["id"], originals[index % len(originals)],
                        original_bytes, STAMP, index + 1))
    return total


def measure(samples, name, operation):
    wall = perf_counter_ns()
    cpu = process_time_ns()
    result = operation()
    samples.setdefault(name, []).append(((perf_counter_ns() - wall) / 1e6, (process_time_ns() - cpu) / 1e6))
    return result


def verify_snapshot(snapshot, objects):
    info = backup.inspect(snapshot)
    backup.check_objects(snapshot, info.schema, objects)
    return info


def cycle(root, source, source_cas, expected_total, original_bytes, samples):
    snapshot = root / "keevo-20200101T000000000000Z.sqlite"
    objects = root / "objects"
    candidate = root / "candidate.sqlite"
    expected = backup.Inspection(3, 1 + EXPENSES // BATCH_SIZE, 1)
    exported = measure(samples, "snapshot_export", lambda: backup.publish(
        source, snapshot, cas_root=source_cas, backup_objects=objects))
    opened = measure(samples, "snapshot_open_verify", lambda: verify_snapshot(snapshot, objects))
    queried = measure(samples, "cas_reference_query", lambda: backup.referenced_objects(snapshot, opened.schema))
    recovered = measure(samples, "recovery_import", lambda: backup.publish(
        snapshot, candidate, cas_root=objects, reconcile=True))

    if exported != expected or opened != expected or recovered != backup.Inspection(3, expected.cursor, 0):
        raise RuntimeError("Unexpected schema, cursor, or device count")
    if sorted(queried.values()) != [original_bytes] * 4:
        raise RuntimeError("Unexpected unique CAS object count or size")
    if backup.referenced_objects(candidate, recovered.schema) != queried:
        raise RuntimeError("Recovery changed CAS references")
    backup.check_objects(candidate, recovered.schema, candidate.with_suffix(".sqlite.objects"), queried)
    with closing(backup.open_source(source)) as origin, closing(backup.open_source(candidate)) as copy:
        financial = measure(samples, "financial_diagnostic", lambda: copy.execute(FINANCIAL_TOTAL).fetchone())
        if financial != (EXPENSES, expected_total):
            raise RuntimeError("Recovery changed the expense count or total in cents")
        for query in ("SELECT * FROM aggregates ORDER BY kind, id", "SELECT * FROM attachment_refs ORDER BY id"):
            rows = zip(origin.execute(query), copy.execute(query), strict=True)
            if any(original != restored for original, restored in rows):
                raise RuntimeError("Recovery changed an aggregate or attachment reference")
    return snapshot.stat().st_size, candidate.stat().st_size


def stop(signum, _frame):
    raise SystemExit(128 + signum)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--object-kib", type=int, default=DEFAULT_ORIGINAL_KIB,
                        help="size of each of the four synthetic CAS objects in KiB (default: %(default)s)")
    args = parser.parse_args()
    original_bytes = args.object_kib * 1024
    if not 0 < original_bytes <= backup.MAX_OBJECT_BYTES:
        parser.error(f"--object-kib must be between 1 and {backup.MAX_OBJECT_BYTES // 1024}")
    signal.signal(signal.SIGTERM, stop)
    os.umask(0o077)
    with TemporaryDirectory(prefix="keevo-benchmark-100k-", dir="/tmp") as workspace:
        root = Path(workspace)
        source = root / "source.sqlite"
        cas = root / "source-cas"
        cas.mkdir()
        total = create_fixture(source, cas, original_bytes)
        samples = {}
        for repetition in range(REPETITIONS + 1):
            with TemporaryDirectory(dir=root) as scratch:
                snapshot_size, candidate_size = cycle(
                    Path(scratch), source, cas, total, original_bytes, samples if repetition else {})

        print(f"Python={sys.version.split()[0]} SQLite={sqlite3.sqlite_version} CPU={sorted(os.sched_getaffinity(0))}")
        print(f"seed={SEED} expenses={EXPENSES} total_cents={total} references={EXPENSES // BATCH_SIZE} "
              f"unique_cas_objects=4 cas_bytes={4 * original_bytes} source_bytes={source.stat().st_size} "
              f"snapshot_bytes={snapshot_size} candidate_bytes={candidate_size} repetitions={REPETITIONS} warmup=1")
        print("operation wall_min_ms wall_median_ms wall_max_ms cpu_median_ms")
        for name, readings in samples.items():
            wall, cpu = zip(*readings)
            print(f"{name} {min(wall):.3f} {median(wall):.3f} {max(wall):.3f} {median(cpu):.3f}")
        print(f"peak_rss_kib={resource.getrusage(resource.RUSAGE_SELF).ru_maxrss}")


if __name__ == "__main__":
    main()
