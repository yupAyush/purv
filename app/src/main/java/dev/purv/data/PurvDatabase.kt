package dev.purv.data

import androidx.room.*
import kotlinx.coroutines.flow.Flow

enum class Status { WRITING, TEMPORARY, SAVED, DELETING, DELETED }

@Entity(indices = [Index("status", "endTime"), Index("sessionId", "firstSample", unique = true),
    Index("filePath", unique = true)])
data class AudioChunkEntity(
    @PrimaryKey val id: String, val filePath: String, val startTime: Long, val endTime: Long,
    val durationMs: Long, val sizeBytes: Long, val status: Status, val encryptionMetadata: String,
    val sessionId: String, val firstSample: Long, val sampleCount: Int
)

@Entity(indices = [Index("createdAt")])
data class SavedRecordingEntity(
    @PrimaryKey val id: String, val title: String, val startTime: Long,
    val endTime: Long, val createdAt: Long
)

@Entity(primaryKeys = ["recordingId", "ordinal"], indices = [Index("chunkId")], foreignKeys = [
    ForeignKey(entity = SavedRecordingEntity::class, parentColumns = ["id"],
        childColumns = ["recordingId"], onDelete = ForeignKey.CASCADE),
    ForeignKey(entity = AudioChunkEntity::class, parentColumns = ["id"],
        childColumns = ["chunkId"], onDelete = ForeignKey.RESTRICT)
])
data class RecordingChunk(val recordingId: String, val ordinal: Int, val chunkId: String,
                          val fromSample: Int, val untilSample: Int)

@Entity(indices = [Index("recordingId")], foreignKeys = [
    ForeignKey(entity = SavedRecordingEntity::class, parentColumns = ["id"],
        childColumns = ["recordingId"], onDelete = ForeignKey.CASCADE)
])
data class TranscriptEntity(@PrimaryKey val id: String, val recordingId: String,
                            val language: String, val text: String, val createdAt: Long)

@Entity
data class PendingSave(@PrimaryKey val id: String, val sessionId: String,
                       val firstSample: Long, val untilSample: Long, val requestedAt: Long)

@Dao
interface AudioChunkDao {
    @Insert fun insert(row: AudioChunkEntity)
    @Update fun update(row: AudioChunkEntity)
    @Query("SELECT * FROM AudioChunkEntity WHERE status=:state")
    fun rows(state: Status): List<AudioChunkEntity>
    @Query("""SELECT * FROM AudioChunkEntity WHERE sessionId=:session
        AND status IN ('SAVED','TEMPORARY') AND firstSample < :end
        AND firstSample+sampleCount > :start ORDER BY firstSample""")
    fun overlapping(session: String, start: Long, end: Long): List<AudioChunkEntity>
    @Query("""UPDATE AudioChunkEntity SET status='DELETING'
        WHERE (status='TEMPORARY' AND firstSample+sampleCount <= :cutoff OR status='SAVED')
        AND NOT EXISTS (SELECT 1 FROM RecordingChunk WHERE chunkId=AudioChunkEntity.id)
        AND NOT EXISTS (SELECT 1 FROM PendingSave WHERE sessionId=AudioChunkEntity.sessionId)""")
    fun claim(cutoff: Long)
    @Query("DELETE FROM AudioChunkEntity WHERE status='DELETED'")
    fun prune()
}

data class Slice(@Embedded val chunk: AudioChunkEntity, val fromSample: Int, val untilSample: Int)

@Dao
interface SavedRecordingDao {
    @Insert fun insert(row: SavedRecordingEntity)
    @Insert fun link(row: RecordingChunk)
    @Insert fun prepare(save: PendingSave)
    @Query("SELECT * FROM PendingSave") fun pending(): List<PendingSave>
    @Query("DELETE FROM PendingSave WHERE id=:id") fun finish(id: String)
    @Query("DELETE FROM SavedRecordingEntity WHERE id=:id") fun delete(id: String)
    @Query("""SELECT c.*, r.fromSample, r.untilSample FROM RecordingChunk r
        JOIN AudioChunkEntity c ON r.chunkId=c.id WHERE r.recordingId=:id
        AND c.status='SAVED' ORDER BY r.ordinal""")
    fun slices(id: String): List<Slice>
    @Query("""SELECT * FROM SavedRecordingEntity WHERE instr(lower(title),lower(:term))>0
        OR id IN (SELECT recordingId FROM TranscriptEntity WHERE instr(lower(text),lower(:term))>0)
        ORDER BY createdAt DESC""")
    fun search(term: String): Flow<List<SavedRecordingEntity>>
}

@Dao
interface TranscriptDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE) fun put(row: TranscriptEntity)
    @Query("SELECT * FROM TranscriptEntity WHERE recordingId=:id ORDER BY createdAt DESC LIMIT 1")
    fun latest(id: String): TranscriptEntity?
}

@Database(entities = [AudioChunkEntity::class, SavedRecordingEntity::class, TranscriptEntity::class,
    RecordingChunk::class, PendingSave::class], version = 1, exportSchema = true)
abstract class PurvDatabase : RoomDatabase() {
    abstract fun chunks(): AudioChunkDao
    abstract fun saved(): SavedRecordingDao
    abstract fun transcripts(): TranscriptDao
}
