package com.example.core.storage

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "documents")
data class Document(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val title: String,
    val originalFilePath: String,
    val extractedTextEncrypted: String, // AES-GCM Encrypted
    val summaryEncrypted: String?,      // AES-GCM Encrypted
    val category: String,               // Receipt, Invoice, Personal, Business, Legal, Other
    val tags: String,                  // Comma-separated tags
    val timestamp: Long = System.currentTimeMillis()
)

@Entity(tableName = "sync_jobs")
data class SyncJob(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val documentId: Int,
    val promptKey: String,             // "summarize", "classify", etc.
    val variablesJson: String,         // Moshi-serialized task parameters
    val status: String = "PENDING",    // PENDING, COMPLETED, FAILED
    val retryCount: Int = 0,
    val timestamp: Long = System.currentTimeMillis()
)
