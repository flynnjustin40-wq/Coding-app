package com.example.data

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "folders")
data class FolderEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val colorTag: String = "cyan",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
)

@Entity(
    tableName = "code_files",
    foreignKeys = [
        ForeignKey(
            entity = FolderEntity::class,
            parentColumns = ["id"],
            childColumns = ["folderId"],
            onDelete = ForeignKey.SET_NULL,
        )
    ],
    indices = [Index(value = ["folderId"])],
)
data class CodeFileEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val folderId: Long?,
    val name: String,
    val languageId: String,
    val code: String,
    val stdin: String = "",
    val relativePath: String = "",
    val updatedAt: Long = System.currentTimeMillis(),
)

@Entity(tableName = "run_history")
data class RunHistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val fileName: String,
    val languageId: String,
    val success: Boolean,
    val durationMs: Long,
    val outputPreview: String,
    val codeSnapshot: String,
    val timestamp: Long = System.currentTimeMillis(),
)

@Entity(tableName = "research_reports")
data class ResearchReportEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val question: String,
    val markdownBody: String,
    val citationsJson: String,
    val queriesJson: String,
    val createdAt: Long = System.currentTimeMillis(),
)
