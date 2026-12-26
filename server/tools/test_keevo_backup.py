from contextlib import closing
from datetime import datetime, timezone
import hashlib
import json
import os
from pathlib import Path
import sqlite3
import subprocess
import sys
from tempfile import TemporaryDirectory
import unittest
from unittest.mock import patch

import keevo_backup as backup


class BackupTest(unittest.TestCase):
    def setUp(self):
        self.workspace = TemporaryDirectory(prefix="keevo-backup-fixture-")
        self.addCleanup(self.workspace.cleanup)
        self.root = Path(self.workspace.name)
        self.source = self.root / "fixture.sqlite"
        self.destination = self.root / "snapshots"
        self.destination.mkdir(mode=0o700)

    def fixture(self, schema=2):
        connection = self.enterContext(closing(sqlite3.connect(self.source)))
        connection.execute("PRAGMA journal_mode=WAL")
        connection.execute("PRAGMA wal_autocheckpoint=0")
        permissions = ", permissions INTEGER NOT NULL DEFAULT 15" if schema >= 2 else ""
        connection.executescript(f"""
            CREATE TABLE dataset (singleton INTEGER PRIMARY KEY, id TEXT NOT NULL UNIQUE);
            CREATE TABLE devices (id TEXT PRIMARY KEY, name TEXT, token_digest TEXT, active INTEGER{permissions});
            CREATE TABLE invitations (digest TEXT PRIMARY KEY, expires_at INTEGER{permissions});
            CREATE TABLE aggregates (kind TEXT, id TEXT, revision INTEGER, payload TEXT, PRIMARY KEY(kind,id));
            CREATE TABLE change_batches (cursor INTEGER PRIMARY KEY, payload TEXT);
            CREATE TABLE operations (device_id TEXT REFERENCES devices(id), operation_id TEXT,
                                     digest TEXT, cursor INTEGER REFERENCES change_batches(cursor),
                                     PRIMARY KEY(device_id,operation_id));
            PRAGMA user_version={schema};
            INSERT INTO dataset VALUES(1,'synthetic-dataset');
            INSERT INTO devices(id,name,token_digest,active) VALUES('synthetic-id','Test','synthetic-digest',1);
            INSERT INTO invitations(digest,expires_at) VALUES('synthetic-invite',1000);
            INSERT INTO aggregates VALUES('PAYMENT','synthetic',1,'{{}}');
            INSERT INTO change_batches VALUES(1,'{{}}');
            INSERT INTO operations VALUES('synthetic-id','synthetic-operation','synthetic-digest',1);
        """)
        if schema == 3:
            connection.execute("""CREATE TABLE attachment_refs (id TEXT PRIMARY KEY, expense_id TEXT, sha256 TEXT,
                name TEXT, mime TEXT, size INTEGER, added_at TEXT, owner_id TEXT REFERENCES devices(id),
                cursor INTEGER UNIQUE, deleted INTEGER)""")
        return connection

    def test_snapshot_captures_committed_wal_and_excludes_uncommitted_write(self):
        db = self.fixture()
        self.assertTrue(Path(str(self.source) + "-wal").is_file())
        db.execute("INSERT INTO change_batches VALUES(2,'{}')")
        db.execute("INSERT INTO operations VALUES('synthetic-id','uncommitted','test',2)")
        target = self.destination / "snapshot.sqlite"
        self.assertEqual(backup.Inspection(2, 1, 1), backup.publish(self.source, target))
        self.assertEqual(0o600, target.stat().st_mode & 0o777)
        self.assertFalse(Path(str(target) + "-wal").exists())
        self.assertEqual(2, db.execute("SELECT count(*) FROM change_batches").fetchone()[0])
        db.rollback()
        self.assertEqual(1, db.execute("SELECT count(*) FROM change_batches").fetchone()[0])

    def test_isolated_recovery_rotates_identity_and_revokes_every_credential(self):
        db = self.fixture(schema=1)
        target = self.destination / "candidate.sqlite"
        info = backup.publish(self.source, target, target_schema=2, reconcile=True)
        self.assertEqual(backup.Inspection(1, 1, 0), info)
        with closing(sqlite3.connect(target)) as copy:
            self.assertNotEqual("synthetic-dataset", copy.execute("SELECT id FROM dataset").fetchone()[0])
            self.assertEqual(0, copy.execute("SELECT count(*) FROM invitations").fetchone()[0])
            self.assertEqual(1, copy.execute("SELECT count(*) FROM operations").fetchone()[0])
        self.assertEqual("synthetic-dataset", db.execute("SELECT id FROM dataset").fetchone()[0])
        self.assertEqual(1, db.execute("SELECT active FROM devices").fetchone()[0])
        with self.assertRaises(backup.MaintenanceError):
            backup.publish(self.source, self.source, reconcile=True)
        with self.assertRaises(backup.MaintenanceError):
            backup.publish(self.source, target, reconcile=True)
        result = subprocess.run([sys.executable, backup.__file__, "rehearse", str(self.source)],
                                check=True, capture_output=True, text=True)
        self.assertIn("upgrade required", result.stdout)
        self.assertNotIn("synthetic", result.stdout)

    def test_recovery_failure_publishes_nothing(self):
        db = self.fixture()
        db.execute("UPDATE operations SET device_id = 'missing'")
        db.commit()
        target = self.destination / "recovery.sqlite"
        with self.assertRaisesRegex(backup.MaintenanceError, "foreign key"):
            backup.publish(self.source, target, reconcile=True)
        self.assertEqual([], list(self.destination.iterdir()))
        self.assertEqual("synthetic-dataset", db.execute("SELECT id FROM dataset").fetchone()[0])

    def test_future_schema_and_pre_upgrade_binary_are_rejected(self):
        db = self.fixture()
        with self.assertRaises(backup.MaintenanceError):
            backup.inspect(self.source, target_schema=1)
        db.execute("PRAGMA user_version=4")
        with self.assertRaises(backup.MaintenanceError):
            backup.inspect(self.source)
        self.assertEqual([], list(self.destination.iterdir()))

    def test_retention_unions_utc_daily_iso_week_and_month_buckets(self):
        def snapshot(date):
            timestamp = datetime.fromisoformat(date).replace(tzinfo=timezone.utc)
            path = self.destination / f"keevo-{timestamp.strftime(backup.STAMP)}.sqlite"
            path.touch()
            return path

        newest = snapshot("2025-01-08")
        yesterday = snapshot("2025-01-07")
        expired = snapshot("2025-01-06")
        previous_week = snapshot("2025-01-05")
        previous_month = snapshot("2024-12-31")
        personal_name = self.destination / "unmanaged.sqlite"
        personal_name.touch()
        keep, remove = backup.retention_plan(self.destination, 2, 2, 2)
        self.assertEqual({newest, yesterday, previous_week, previous_month}, keep)
        self.assertEqual([expired], remove)
        self.assertEqual({newest}, backup.retention_plan(self.destination, 0, 0, 0)[0])
        run = [sys.executable, backup.__file__, "retention", str(self.destination), "--daily", "0", "--weekly", "0", "--monthly", "0"]
        subprocess.run(run, check=True, capture_output=True, text=True)
        self.assertTrue(expired.exists())
        # The newest fixture is an invalid snapshot, so pruning must stop before deleting.
        failed = subprocess.run(run + ["--apply"], capture_output=True, text=True)
        self.assertNotEqual(0, failed.returncode)
        self.assertTrue(expired.exists())
        self.assertTrue(personal_name.exists())

    def test_explicit_retention_removes_only_expired_managed_snapshots(self):
        self.fixture()
        newest = self.destination / "keevo-20250108T000000000000Z.sqlite"
        expired = self.destination / "keevo-20240108T000000000000Z.sqlite"
        unmanaged = self.destination / "other.sqlite"
        for path in (newest, expired, unmanaged):
            backup.publish(self.source, path)
        subprocess.run([sys.executable, backup.__file__, "retention", str(self.destination),
                        "--daily", "1", "--weekly", "0", "--monthly", "0", "--apply"],
                       check=True, capture_output=True, text=True)
        self.assertTrue(newest.exists())
        self.assertFalse(expired.exists())
        self.assertTrue(unmanaged.exists())

    def cas_fixture(self):
        db = self.fixture(schema=3)
        content = b"%PDF-1.4\nSynthetic backup content"
        digest = hashlib.sha256(content).hexdigest()
        source = self.root / "synthetic-cas"
        file = source / digest[:2] / digest
        file.parent.mkdir(parents=True)
        file.write_bytes(content)
        db.execute("INSERT INTO aggregates VALUES ('EXPENSE','synthetic-expense',1,'{}')")
        args = ("synthetic-expense", digest, "Synthetic.pdf", "application/pdf", len(content), "2024-01-01T00:00:00Z", "synthetic-id")
        db.execute("INSERT INTO attachment_refs VALUES ('confirmed', ?, ?, ?, ?, ?, ?, ?, 1, 0)", args)
        db.execute("INSERT INTO attachment_refs VALUES ('staged', ?, ?, ?, ?, ?, ?, ?, NULL, 0)", args)
        db.commit()
        return source, digest, content

    def test_cas_backup_reuses_objects_and_keeps_them_after_retention(self):
        source, digest, content = self.cas_fixture()
        objects = self.destination / "objects"
        first = self.destination / "keevo-20240108T000000000000Z.sqlite"
        second = self.destination / "keevo-20250108T000000000000Z.sqlite"
        backup.publish(self.source, first, cas_root=source, backup_objects=objects)
        file = objects / digest[:2] / digest
        self.assertEqual(0o600, file.stat().st_mode & 0o777)
        self.assertEqual(0o700, file.parent.stat().st_mode & 0o777)
        identity = file.stat().st_ino
        backup.publish(self.source, second, cas_root=source, backup_objects=objects)
        self.assertEqual(identity, file.stat().st_ino)
        self.assertEqual({digest: len(content)}, json.loads(second.with_suffix(".manifest.json").read_text())["objects"])
        subprocess.run([sys.executable, backup.__file__, "retention", str(self.destination),
                        "--daily", "1", "--weekly", "0", "--monthly", "0", "--apply"],
                       check=True, capture_output=True, text=True)
        self.assertFalse(first.exists())
        self.assertFalse(first.with_suffix(".manifest.json").exists())
        self.assertEqual(content, file.read_bytes())
        backup.check_objects(second, 3, objects)

    def test_cas_recovery_keeps_confirmed_objects_and_refuses_corrupt_backup_bytes(self):
        source, digest, content = self.cas_fixture()
        objects = self.destination / "objects"
        snapshot = self.destination / "snapshot.sqlite"
        candidate = self.destination / "candidate.sqlite"
        backup.publish(self.source, snapshot, cas_root=source, backup_objects=objects)
        self.assertEqual(0, backup.publish(snapshot, candidate, cas_root=objects, reconcile=True).devices)
        recovered_file = candidate.with_suffix(".sqlite.objects") / digest[:2] / digest
        self.assertEqual(content, recovered_file.read_bytes())
        with closing(sqlite3.connect(candidate)) as db:
            self.assertEqual([("confirmed",)], db.execute("SELECT id FROM attachment_refs").fetchall())
        (objects / digest[:2] / digest).write_bytes(b"x" * len(content))
        unusable = self.destination / "unusable.sqlite"
        with self.assertRaisesRegex(backup.MaintenanceError, "digest"):
            backup.publish(snapshot, unusable, cas_root=objects, reconcile=True)
        self.assertEqual({objects, snapshot, snapshot.with_suffix(".manifest.json"), candidate,
                          candidate.with_suffix(".sqlite.objects")}, set(self.destination.iterdir()))

    def test_cas_copy_checks_racing_object_instead_of_replacing_it(self):
        source, digest, content = self.cas_fixture()
        objects = self.destination / "objects"
        target = objects / digest[:2] / digest
        snapshot = self.destination / "keevo-20250108T000000000000Z.sqlite"
        corrupt = b"x" * len(content)

        def install_corrupt_winner(_origin, path):
            self.assertEqual(target, path)
            target.write_bytes(corrupt)
            raise FileExistsError

        with patch.object(backup.os, "link", side_effect=install_corrupt_winner):
            with self.assertRaisesRegex(backup.MaintenanceError, "digest"):
                backup.publish(self.source, snapshot, cas_root=source, backup_objects=objects)
        self.assertEqual(corrupt, target.read_bytes())
        self.assertEqual([target], list(target.parent.iterdir()))
        self.assertEqual([objects], list(self.destination.iterdir()))

    def test_retention_and_recovery_require_managed_manifest_even_without_attachments(self):
        self.fixture(schema=3)
        objects = self.destination / "objects"
        previous = self.destination / "keevo-20240108T000000000000Z.sqlite"
        snapshot = self.destination / "keevo-20250108T000000000000Z.sqlite"
        for target in (previous, snapshot):
            backup.publish(self.source, target, backup_objects=objects)
        manifest = snapshot.with_suffix(".manifest.json")
        backup.check_objects(snapshot, 3, objects)
        manifest.unlink()
        candidate = self.destination / "candidate.sqlite"
        with self.assertRaisesRegex(backup.MaintenanceError, "missing its manifest"):
            backup.publish(snapshot, candidate, cas_root=objects, reconcile=True)
        self.assertFalse(candidate.exists())
        result = subprocess.run(
            [sys.executable, backup.__file__, "retention", str(self.destination),
             "--daily", "0", "--weekly", "0", "--monthly", "0", "--apply"],
            capture_output=True, text=True, timeout=10,
        )
        self.assertEqual(1, result.returncode)
        self.assertTrue(previous.exists())

    def test_manifest_size_and_object_records_are_checked(self):
        source, digest, content = self.cas_fixture()
        objects = self.destination / "objects"
        snapshot = self.destination / "snapshot.sqlite"
        backup.publish(self.source, snapshot, cas_root=source, backup_objects=objects)
        manifest = snapshot.with_suffix(".manifest.json")
        with manifest.open("wb") as file:
            file.truncate(backup.MAX_MANIFEST_BYTES + 1)
        with self.assertRaisesRegex(backup.MaintenanceError, "size limit"):
            backup.check_objects(snapshot, 3, objects)
        manifest.write_text(json.dumps({"format": "keevo-cas-manifest-1", "objects": {digest: float(len(content))}}))
        with self.assertRaisesRegex(backup.MaintenanceError, "does not match"):
            backup.check_objects(snapshot, 3, objects)
        manifest.write_text('{"format":"keevo-cas-manifest-1","objects":{},"objects":{}}')
        with self.assertRaisesRegex(backup.MaintenanceError, "duplicate"):
            backup.check_objects(snapshot, 3, objects)

    def test_cas_reference_limit_includes_staged_rows_and_preserves_financial_tombstones(self):
        source, digest, content = self.cas_fixture()
        with closing(sqlite3.connect(self.source)) as db, db:
            db.execute("UPDATE aggregates SET payload = NULL WHERE kind = 'EXPENSE'")
            db.execute("UPDATE attachment_refs SET deleted = 1 WHERE id = 'confirmed'")
        self.assertEqual({digest: len(content)}, backup.referenced_objects(self.source, 3))
        with patch.object(backup, "MAX_ATTACHMENT_REFS", 1):
            with self.assertRaisesRegex(backup.MaintenanceError, "Too many"):
                backup.referenced_objects(self.source, 3)
        with closing(sqlite3.connect(self.source)) as db, db:
            db.execute("UPDATE attachment_refs SET cursor = 0 WHERE id = 'confirmed'")
        with self.assertRaisesRegex(backup.MaintenanceError, "CAS cursor"):
            backup.referenced_objects(self.source, 3)

    def test_failed_publication_cleans_up_only_its_own_auxiliaries(self):
        source, _, _ = self.cas_fixture()
        objects = self.destination / "objects"
        snapshot = self.destination / "snapshot.sqlite"
        candidate = self.destination / "candidate.sqlite"
        link = os.link

        def fail_database_link(origin, target):
            if target in (snapshot, candidate):
                raise OSError("Synthetic publication failure")
            return link(origin, target)

        with patch.object(backup.os, "link", side_effect=fail_database_link):
            with self.assertRaises(OSError):
                backup.publish(self.source, snapshot, cas_root=source, backup_objects=objects)
            with self.assertRaises(OSError):
                backup.publish(self.source, candidate, cas_root=objects, reconcile=True)
        self.assertEqual([objects], list(self.destination.iterdir()))
        wal = self.destination / "candidate.sqlite-wal"
        wal.write_bytes(b"synthetic sidecar")
        with self.assertRaisesRegex(backup.MaintenanceError, "Destination already exists"):
            backup.publish(self.source, candidate, cas_root=objects, reconcile=True)
        self.assertEqual(b"synthetic sidecar", wal.read_bytes())


if __name__ == "__main__":
    unittest.main()
