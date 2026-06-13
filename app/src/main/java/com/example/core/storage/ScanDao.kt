package com.example.core.storage

import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Dao
interface ScanDao {

    @Query("SELECT * FROM documents ORDER BY timestamp DESC")
    fun getAllDocuments(): Flow<List<Document>>

    @Query("SELECT * FROM documents WHERE id = :id")
    suspend fun getDocumentById(id: Int): Document?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDocument(document: Document): Long

    @Update
    suspend fun updateDocument(document: Document)

    @Delete
    suspend fun deleteDocument(document: Document)

    @Query("DELETE FROM documents WHERE id = :id")
    suspend fun deleteDocumentById(id: Int)

    // Sync Jobs (Offline-First Queue)
    @Query("SELECT * FROM sync_jobs WHERE status = 'PENDING' ORDER BY timestamp ASC")
    suspend fun getPendingSyncJobs(): List<SyncJob>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSyncJob(job: SyncJob): Long

    @Update
    suspend fun updateSyncJob(job: SyncJob)

    @Query("DELETE FROM sync_jobs WHERE id = :id")
    suspend fun deleteSyncJobById(id: Int)
}
