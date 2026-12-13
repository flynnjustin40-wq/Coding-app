package com.example.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        FolderEntity::class,
        CodeFileEntity::class,
        RunHistoryEntity::class,
        ResearchReportEntity::class,
    ],
    version = 1,
    exportSchema = false,
)
abstract class CodeForgeDatabase : RoomDatabase() {
    abstract fun folderDao(): FolderDao
    abstract fun codeFileDao(): CodeFileDao
    abstract fun runHistoryDao(): RunHistoryDao
    abstract fun researchReportDao(): ResearchReportDao

    companion object {
        @Volatile
        private var INSTANCE: CodeForgeDatabase? = null

        fun getInstance(context: Context): CodeForgeDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    CodeForgeDatabase::class.java,
                    "codeforge_workspace.db",
                ).fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
