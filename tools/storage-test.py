"""Execute the production claim and overlap queries on host SQLite."""
from pathlib import Path
import re
import sqlite3
import unittest

root = Path(__file__).resolve().parents[1]
source = (root / "app/src/main/java/dev/purv/data/PurvDatabase.kt").read_text()
queries = dict((name, query) for query, name in
               re.findall(r'@Query\("""(.*?)"""\)\s+fun (\w+)', source, re.S))


class RollingStore(unittest.TestCase):
    def setUp(self):
        self.db = sqlite3.connect(":memory:")
        self.db.executescript((root / "docs/schema.sql").read_text())
        for i in range(4):
            self.db.execute("""INSERT INTO AudioChunkEntity VALUES
                (?, ?, 0, 30, 30, 100, 'TEMPORARY', 'v1', 's', ?, 480000)""",
                            (str(i), str(i)+".gcm", i*480000))

    def state(self):
        return [x[0] for x in self.db.execute("SELECT status FROM AudioChunkEntity ORDER BY id")]

    def clean(self, at):
        self.db.execute(queries["claim"], {"cutoff": at})

    def test_boundary(self):
        self.clean(479999)
        self.assertEqual(["TEMPORARY"]*4, self.state())
        self.clean(480000)
        self.clean(480000)
        self.assertEqual(["DELETING"] + ["TEMPORARY"]*3, self.state())
        rows = self.db.execute(queries["overlapping"], {"session": "s", "start": 0, "end": 960000})
        self.assertEqual(["1"], [r[0] for r in rows])

    def test_pending_save(self):
        self.db.execute("INSERT INTO PendingSave VALUES ('p','s',0,480000,0)")
        self.clean(9999999)
        self.assertEqual(["TEMPORARY"]*4, self.state())

    def test_repeated_saves(self):
        for key in ("a", "b"):
            self.db.execute("INSERT INTO SavedRecordingEntity VALUES (?,'title',0,1,1)", (key,))
            self.db.execute("INSERT INTO RecordingChunk VALUES (?,0,'1',10,20)", (key,))
            self.db.execute("UPDATE AudioChunkEntity SET status='SAVED' WHERE id='1'")
        self.db.execute("DELETE FROM SavedRecordingEntity WHERE id='a'")
        self.clean(9999999)
        self.assertEqual("SAVED", self.state()[1])
        self.assertEqual(1, len(self.db.execute(queries["slices"], {"id": "b"}).fetchall()))
        with self.assertRaises(sqlite3.IntegrityError):
            self.db.execute("DELETE FROM AudioChunkEntity WHERE id='1'")
        self.db.execute("DELETE FROM SavedRecordingEntity WHERE id='b'")
        self.clean(-1)
        self.assertEqual(["DELETING"]*4, self.state())

    def test_writing_is_protected(self):
        self.db.execute("UPDATE AudioChunkEntity SET status='WRITING'")
        self.clean(9999999)
        self.assertEqual(["WRITING"]*4, self.state())

    def test_save_rollback(self):
        self.db.commit()
        with self.assertRaises(sqlite3.IntegrityError), self.db:
            self.db.execute("UPDATE AudioChunkEntity SET status='SAVED'")
            self.db.execute("INSERT INTO RecordingChunk VALUES ('missing',0,'1',0,12)")
        self.assertEqual(["TEMPORARY"]*4, self.state())


if __name__ == "__main__":
    unittest.main()
