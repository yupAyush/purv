package dev.purv.repository

import dev.purv.data.*
import dev.purv.storage.*
import javax.inject.Inject

class SavedAudioRepository @Inject constructor(
    private val db: PurvDatabase,
    private val chunks: ChunkManager,
    private val storage: AudioStorageManager
) {
    fun search(term: String) = db.saved().search(term)
    fun recover() = chunks.recover()
    fun delete(id: String) = chunks.delete(id)
    fun slices(id: String) = db.saved().slices(id).also { check(it.isNotEmpty()) }
    fun decode(slice: Slice): ShortArray = storage.read(slice.chunk)
}
