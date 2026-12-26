#!/usr/bin/env python3
"""Local Keevo SQLite maintenance for the operator. All outputs are private files."""

import argparse
from contextlib import ExitStack, closing
from dataclasses import dataclass
from datetime import datetime, timezone
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import sqlite3
import stat
import sys
import tempfile
import time
import uuid

STAMP = "%Y%m%dT%H%M%S%fZ"
SNAPSHOT = re.compile(r"keevo-(\d{8}T\d{12}Z)\.sqlite\Z")
SCHEMAS = (1, 2, 3)
TABLES = {
    "dataset": {"singleton", "id"},
    "devices": {"id", "name", "token_digest", "active"},
    "invitations": {"digest", "expires_at"},
    "aggregates": {"kind", "id", "revision", "payload"},
    "change_batches": {"cursor", "payload"},
    "operations": {"device_id", "operation_id", "digest", "cursor"},
}
ATTACHMENT_COLUMNS = {"id", "expense_id", "sha256", "name", "mime", "size", "added_at", "owner_id", "cursor", "deleted"}
HASH = re.compile(r"[0-9a-f]{64}\Z")
MAX_ATTACHMENT_REFS = 10_000
MAX_OBJECT_BYTES = 20 * 1024 * 1024
MAX_MANIFEST_BYTES = 1024 * 1024


class MaintenanceError(Exception):
    """Only use fixed, safe messages. The CLI never prints SQLite exception text."""


@dataclass(frozen=True)
class Inspection:
    schema: int
    cursor: int
    devices: int


def open_source(path):
    if not path.is_file() or path.is_symlink():
        raise MaintenanceError("Use an existing regular SQLite file.")
    return sqlite3.connect(path.absolute().as_uri() + "?mode=ro", uri=True, timeout=5)


def inspect(path, target_schema=max(SCHEMAS)):
    with closing(open_source(path)) as db:
        db.execute("PRAGMA query_only=ON")
        db.execute("BEGIN")
        version = db.execute("PRAGMA user_version").fetchone()[0]
        if version not in SCHEMAS or version > target_schema:
            raise MaintenanceError("SQLite schema is incompatible with the selected backend.")
        tables = {row[0] for row in db.execute(
            "SELECT name FROM sqlite_schema WHERE type IN ('table', 'view', 'trigger') AND name NOT LIKE 'sqlite_%'"
        )}
        expected = TABLES | ({"attachment_refs": ATTACHMENT_COLUMNS} if version == 3 else {})
        if tables != expected.keys():
            raise MaintenanceError("Unexpected database objects in the Keevo schema.")
        for table, columns in expected.items():
            actual = {row[1] for row in db.execute(f"PRAGMA table_info({table})")}
            permissions = {"permissions"} if version >= 2 and table in ("devices", "invitations") else set()
            if actual != columns | permissions:
                raise MaintenanceError("SQLite table layout does not match the Keevo schema.")
        if db.execute("PRAGMA integrity_check(1)").fetchall() != [("ok",)]:
            raise MaintenanceError("SQLite integrity check failed.")
        if db.execute("PRAGMA foreign_key_check").fetchone() is not None:
            raise MaintenanceError("SQLite foreign key check failed.")
        if db.execute("SELECT singleton FROM dataset").fetchall() != [(1,)]:
            raise MaintenanceError("Invalid dataset metadata.")
        head, count = db.execute("SELECT coalesce(max(cursor), 0), count(*) FROM change_batches").fetchone()
        receipts, unique = db.execute("SELECT count(*), count(DISTINCT cursor) FROM operations").fetchone()
        if not (head == count == receipts == unique) or db.execute(
            "SELECT 1 FROM change_batches WHERE cursor <= 0 LIMIT 1"
        ).fetchone() is not None:
            raise MaintenanceError("Inconsistent cursors or operation receipts.")
        return Inspection(version, head, db.execute("SELECT count(*) FROM devices WHERE active = 1").fetchone()[0])


def require_private_directory(directory):
    info = directory.lstat()
    if not stat.S_ISDIR(info.st_mode) or info.st_uid != os.geteuid() or stat.S_IMODE(info.st_mode) & 0o077:
        raise MaintenanceError("Use a private output directory owned by the operator with mode 0700.")


def copy_sqlite(source, target):
    deadline = time.monotonic() + 60

    def progress(_status, _remaining, _total):
        if time.monotonic() > deadline:
            raise MaintenanceError("The online SQLite backup timed out.")

    with closing(open_source(source)) as db, closing(sqlite3.connect(target, timeout=5)) as clone:
        db.backup(clone, pages=256, progress=progress, sleep=0.05)
        # The published snapshot must be self-contained, even from a WAL source.
        if clone.execute("PRAGMA journal_mode=DELETE").fetchone()[0] != "delete":
            raise MaintenanceError("The copy could not be finalized as a standalone file.")


def referenced_objects(path, schema):
    if schema < 3:
        return {}
    with closing(open_source(path)) as db:
        rows = db.execute("""
            SELECT r.sha256, r.size, r.cursor, r.deleted, a.id
            FROM attachment_refs r
            LEFT JOIN aggregates a ON a.kind = 'EXPENSE' AND a.id = r.expense_id
            LIMIT ?
        """, (MAX_ATTACHMENT_REFS + 1,))
        objects = {}
        cursors = set()
        for count, (digest, size, cursor, deleted, expense) in enumerate(rows, 1):
            if count > MAX_ATTACHMENT_REFS:
                raise MaintenanceError("Too many CAS references.")
            if (not isinstance(digest, str) or not HASH.fullmatch(digest)
                    or not isinstance(size, int) or not 0 < size <= MAX_OBJECT_BYTES
                    or deleted not in (0, 1) or expense is None):
                raise MaintenanceError("Invalid CAS reference.")
            if cursor is None:
                continue
            if not isinstance(cursor, int) or cursor <= 0 or cursor in cursors:
                raise MaintenanceError("Invalid CAS cursor.")
            cursors.add(cursor)
            if digest in objects and objects[digest] != size:
                raise MaintenanceError("Conflicting sizes for a CAS object.")
            objects[digest] = size
        return objects


def object_path(root, digest):
    if root is None or root.is_symlink() or (root / digest[:2]).is_symlink():
        raise MaintenanceError("Select a valid CAS directory for the snapshot.")
    return root / digest[:2] / digest


def verify_object(path, digest, size):
    with open_regular(path, size) as file:
        checksum = hashlib.sha256()
        remaining = size
        while remaining:
            chunk = file.read(min(128 * 1024, remaining))
            if not chunk:
                raise MaintenanceError("A CAS object changed while being verified.")
            checksum.update(chunk)
            remaining -= len(chunk)
        if file.read(1) or checksum.hexdigest() != digest:
            raise MaintenanceError("A CAS object failed its digest check.")


def open_regular(path, maximum):
    fd = os.open(path, os.O_RDONLY | os.O_NOFOLLOW | os.O_NONBLOCK)
    file = os.fdopen(fd, "rb")
    try:
        info = os.fstat(file.fileno())
        if not stat.S_ISREG(info.st_mode) or info.st_size > maximum:
            raise MaintenanceError("A backup file is not regular or exceeds its size limit.")
        return file
    except BaseException:
        file.close()
        raise


def sync_directory(path):
    fd = os.open(path, os.O_RDONLY | os.O_DIRECTORY)
    try:
        os.fsync(fd)
    finally:
        os.close(fd)


def copy_objects(objects, source, destination):
    destination.mkdir(mode=0o700, exist_ok=True)
    require_private_directory(destination)
    for digest, size in objects.items():
        target = object_path(destination, digest)
        target.parent.mkdir(mode=0o700, exist_ok=True)
        require_private_directory(target.parent)
        installed = False
        if not os.path.lexists(target):
            origin = object_path(source, digest)
            with tempfile.NamedTemporaryFile(dir=target.parent, prefix=".keevo-object-") as temporary:
                with open_regular(origin, size) as file:
                    copied = 0
                    while chunk := file.read(128 * 1024):
                        copied += len(chunk)
                        if copied > size:
                            raise MaintenanceError("A CAS object changed while being copied.")
                        temporary.write(chunk)
                    temporary.flush()
                    os.fsync(temporary.fileno())
                verify_object(Path(temporary.name), digest, size)
                try:
                    os.link(temporary.name, target)
                    installed = True  # The new name points to the file just verified.
                except FileExistsError:
                    pass  # A simultaneous backup installed the same hash.
        if not installed:
            verify_object(target, digest, size)
        sync_directory(target.parent)
    sync_directory(destination)


def check_manifest(snapshot, schema, objects):
    manifest = snapshot.with_suffix(".manifest.json")
    if os.path.lexists(manifest):
        expected = {"format": "keevo-cas-manifest-1", "objects": objects}
        with open_regular(manifest, MAX_MANIFEST_BYTES) as file:
            content = file.read(MAX_MANIFEST_BYTES + 1)
        if len(content) > MAX_MANIFEST_BYTES:
            raise MaintenanceError("The CAS manifest exceeds its size limit.")
        data = json.loads(content, object_pairs_hook=unique_keys)
        if data != expected or any(type(size) is not int for size in data["objects"].values()):
            raise MaintenanceError("The CAS manifest does not match the SQLite snapshot.")
    elif schema == 3 and SNAPSHOT.fullmatch(snapshot.name):
        raise MaintenanceError("The managed CAS snapshot is missing its manifest.")


def check_objects(snapshot, schema, cas_root, objects=None):
    if objects is None:
        objects = referenced_objects(snapshot, schema)
    check_manifest(snapshot, schema, objects)
    for digest, size in objects.items():
        verify_object(object_path(cas_root, digest), digest, size)


def unique_keys(pairs):
    result = {}
    for key, value in pairs:
        if key in result:
            raise MaintenanceError("The CAS manifest contains duplicate keys.")
        result[key] = value
    return result


def publish(source, destination, *, target_schema=max(SCHEMAS), reconcile=False, cas_root=None, backup_objects=None):
    require_private_directory(destination.parent)
    if any(os.path.lexists(f"{destination}{suffix}") for suffix in ("", "-wal", "-shm", "-journal")):
        raise MaintenanceError("Destination already exists. No files were overwritten.")
    with tempfile.TemporaryDirectory(prefix=".keevo-", dir=destination.parent) as workspace:
        temporary = Path(workspace) / "snapshot.sqlite"
        copy_sqlite(source, temporary)
        before = inspect(temporary, target_schema)
        objects = referenced_objects(temporary, before.schema)
        if before.schema == 3 and backup_objects is not None:
            copy_objects(objects, cas_root, backup_objects)
        elif reconcile:
            # The isolated object copy below verifies the contents before publication.
            check_manifest(source, before.schema, objects)
        elif before.schema == 3:
            raise MaintenanceError("A CAS snapshot requires an object backup directory.")
        if reconcile:
            with closing(sqlite3.connect(temporary, timeout=5)) as db, db:
                db.execute("PRAGMA foreign_keys=ON")
                db.execute("UPDATE dataset SET id = ? WHERE singleton = 1", (str(uuid.uuid4()),))
                db.execute("UPDATE devices SET active = 0 WHERE active = 1")
                db.execute("DELETE FROM invitations")
                if before.schema == 3:
                    db.execute("DELETE FROM attachment_refs WHERE cursor IS NULL")
            info = inspect(temporary, target_schema)
            if info.cursor != before.cursor or info.devices != 0:
                raise MaintenanceError("Isolated recovery verification failed.")
        else:
            info = before
        temporary.chmod(0o600)
        with temporary.open("rb") as file:
            os.fsync(file.fileno())
        with ExitStack() as rollback:
            if reconcile and objects:
                recovered_objects = destination.with_suffix(destination.suffix + ".objects")
                recovered_objects.mkdir(mode=0o700)
                rollback.callback(shutil.rmtree, recovered_objects)
                copy_objects(objects, cas_root, recovered_objects)
            if before.schema == 3 and backup_objects is not None:
                manifest = Path(workspace) / "manifest.json"
                with manifest.open("w") as file:
                    manifest.chmod(0o600)
                    json.dump({"format": "keevo-cas-manifest-1", "objects": objects}, file, sort_keys=True)
                    file.flush()
                    os.fsync(file.fileno())
                published_manifest = destination.with_suffix(".manifest.json")
                os.link(manifest, published_manifest)
                rollback.callback(published_manifest.unlink)
            # Make the auxiliaries durable before making the SQLite name visible.
            sync_directory(destination.parent)
            os.link(temporary, destination)
            rollback.callback(destination.unlink)
            sync_directory(destination.parent)
            rollback.pop_all()
    return info


def retention_plan(directory, daily, weekly, monthly):
    if min(daily, weekly, monthly) < 0:
        raise MaintenanceError("Retention counts must be nonnegative.")
    require_private_directory(directory)
    backups = []
    for file in directory.iterdir():
        match = SNAPSHOT.fullmatch(file.name)
        if not match or file.is_symlink() or not file.is_file():
            continue
        try:
            timestamp = datetime.strptime(match[1], STAMP).replace(tzinfo=timezone.utc)
        except ValueError:
            continue
        backups.append((timestamp, file))
    backups.sort(reverse=True)
    keep = {backups[0][1]} if backups else set()
    for maximum, bucket in (
        (daily, lambda t: t.date()),
        (weekly, lambda t: t.isocalendar()[:2]),
        (monthly, lambda t: (t.year, t.month)),
    ):
        seen = set()
        for timestamp, file in backups:
            period = bucket(timestamp)
            if len(seen) == maximum:
                break
            if period not in seen:
                seen.add(period)
                keep.add(file)
    return keep, [file for _, file in backups if file not in keep]


def report(info, target):
    compatibility = "upgrade required" if info.schema < target else "compatible"
    print(f"OK | schema {info.schema} ({compatibility}) | cursor {info.cursor} | active devices {info.devices}")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    commands = parser.add_subparsers(dest="command", required=True)
    backup = commands.add_parser("backup")
    backup.add_argument("source", type=Path)
    backup.add_argument("directory", type=Path)
    backup.add_argument("--cas-root", type=Path)
    for name in ("verify", "rehearse", "prepare-recovery"):
        command = commands.add_parser(name)
        command.add_argument("source", type=Path)
        command.add_argument("--cas-root", type=Path)
        command.add_argument("--target-schema", type=int, choices=SCHEMAS, default=max(SCHEMAS))
        if name == "prepare-recovery":
            command.add_argument("destination", type=Path)
    retain = commands.add_parser("retention")
    retain.add_argument("directory", type=Path)
    retain.add_argument("--daily", type=int, default=7)
    retain.add_argument("--weekly", type=int, default=4)
    retain.add_argument("--monthly", type=int, default=12)
    retain.add_argument("--apply", action="store_true")
    args = parser.parse_args()
    os.umask(0o077)
    try:
        if args.command == "backup":
            stamp = datetime.now(timezone.utc).strftime(STAMP)
            destination = args.directory / f"keevo-{stamp}.sqlite"
            report(publish(args.source, destination, cas_root=args.cas_root,
                           backup_objects=args.directory / "objects"), max(SCHEMAS))
            print(destination.name)
        elif args.command == "verify":
            info = inspect(args.source, args.target_schema)
            check_objects(args.source, info.schema, args.cas_root or args.source.parent / "objects")
            report(info, args.target_schema)
        elif args.command == "rehearse":
            with tempfile.TemporaryDirectory(prefix="keevo-rehearsal-") as isolated:
                report(publish(args.source, Path(isolated) / "recovered.sqlite",
                               target_schema=args.target_schema, reconcile=True,
                               cas_root=args.cas_root or args.source.parent / "objects"), args.target_schema)
        elif args.command == "prepare-recovery":
            report(publish(args.source, args.destination, target_schema=args.target_schema, reconcile=True,
                           cas_root=args.cas_root or args.source.parent / "objects"),
                   args.target_schema)
        else:
            keep, remove = retention_plan(args.directory, args.daily, args.weekly, args.monthly)
            if args.apply:
                # Abort before deletions if any retained managed snapshot is unreadable.
                for file in keep:
                    info = inspect(file)
                    check_objects(file, info.schema, args.directory / "objects")
                for file in remove:
                    file.unlink()
                    file.with_suffix(".manifest.json").unlink(missing_ok=True)
            print(f"{'Applied' if args.apply else 'Dry run'} | keep {len(keep)} | expire {len(remove)}")
        return 0
    except MaintenanceError as failure:
        print(str(failure), file=sys.stderr)
    except (OSError, sqlite3.Error, ValueError, RecursionError):
        print("Maintenance failed. Check access, free space and the selected SQLite files.", file=sys.stderr)
    return 1


if __name__ == "__main__":
    sys.exit(main())
