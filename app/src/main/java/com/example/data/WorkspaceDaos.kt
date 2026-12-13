package com.example.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface FolderDao {
    @Query("SELECT * FROM folders ORDER BY name COLLATE NOCASE ASC")
    fun observeAllFolders(): Flow<List<FolderEntity>>

    @Query("SELECT * FROM folders ORDER BY name COLLATE NOCASE ASC")
    suspend fun getAllFolders(): List<FolderEntity>

    @Query("SELECT * FROM folders WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): FolderEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(folder: FolderEntity): Long

    @Update
    suspend fun update(folder: FolderEntity)

    @Query("DELETE FROM folders WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Dao
interface CodeFileDao {
    @Query("SELECT * FROM code_files ORDER BY updatedAt DESC")
    fun observeAllFiles(): Flow<List<CodeFileEntity>>

    @Query("SELECT * FROM code_files WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): CodeFileEntity?

    @Query("SELECT * FROM code_files WHERE folderId = :folderId")
    suspend fun getByFolderId(folderId: Long): List<CodeFileEntity>

    @Query("SELECT COUNT(*) FROM code_files")
    suspend fun count(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(file: CodeFileEntity): Long

    @Update
    suspend fun update(file: CodeFileEntity)

    @Query("DELETE FROM code_files WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM code_files WHERE folderId = :folderId")
    suspend fun deleteByFolderId(folderId: Long)
}

@Dao
interface RunHistoryDao {
    @Query("SELECT * FROM run_history ORDER BY timestamp DESC LIMIT 50")
    fun observeRecentRuns(): Flow<List<RunHistoryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entry: RunHistoryEntity): Long

    @Query("DELETE FROM run_history")
    suspend fun clearAll()
}

@Dao
interface ResearchReportDao {
    @Query("SELECT * FROM research_reports ORDER BY createdAt DESC")
    fun observeAllReports(): Flow<List<ResearchReportEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(report: ResearchReportEntity): Long

    @Query("DELETE FROM research_reports WHERE id = :id")
    suspend fun deleteById(id: Long)
}
