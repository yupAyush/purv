PRAGMA foreign_keys = ON;
CREATE TABLE AudioChunkEntity(
 id TEXT PRIMARY KEY NOT NULL, filePath TEXT NOT NULL UNIQUE,
 startTime INTEGER NOT NULL, endTime INTEGER NOT NULL, durationMs INTEGER NOT NULL, sizeBytes INTEGER NOT NULL,
 status TEXT NOT NULL,
 encryptionMetadata TEXT NOT NULL, sessionId TEXT NOT NULL, firstSample INTEGER NOT NULL,
 sampleCount INTEGER NOT NULL, UNIQUE(sessionId,firstSample)
);
CREATE INDEX expiry ON AudioChunkEntity(status,endTime);
CREATE TABLE SavedRecordingEntity(
 id TEXT PRIMARY KEY NOT NULL, title TEXT NOT NULL, startTime INTEGER NOT NULL,
 endTime INTEGER NOT NULL, createdAt INTEGER NOT NULL
);
CREATE INDEX library ON SavedRecordingEntity(createdAt);
CREATE TABLE RecordingChunk(
 recordingId TEXT NOT NULL REFERENCES SavedRecordingEntity(id) ON DELETE CASCADE,
 ordinal INTEGER NOT NULL, chunkId TEXT NOT NULL REFERENCES AudioChunkEntity(id) ON DELETE RESTRICT,
 fromSample INTEGER NOT NULL, untilSample INTEGER NOT NULL,
 PRIMARY KEY(recordingId,ordinal)
);
CREATE INDEX owners ON RecordingChunk(chunkId);
CREATE TABLE TranscriptEntity(
 id TEXT PRIMARY KEY NOT NULL, recordingId TEXT NOT NULL REFERENCES SavedRecordingEntity(id) ON DELETE CASCADE,
 language TEXT NOT NULL, text TEXT NOT NULL, createdAt INTEGER NOT NULL
);
CREATE INDEX transcripts ON TranscriptEntity(recordingId);
CREATE TABLE PendingSave(id TEXT PRIMARY KEY NOT NULL, sessionId TEXT NOT NULL,
 firstSample INTEGER NOT NULL, untilSample INTEGER NOT NULL, requestedAt INTEGER NOT NULL);
