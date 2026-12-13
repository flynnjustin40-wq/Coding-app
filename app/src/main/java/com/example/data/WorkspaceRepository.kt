package com.example.data

import android.content.Context
import com.example.ai.ResearchCitation
import com.example.ai.ResearchFinalReport
import com.example.compiler.CodeLanguage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

class WorkspaceRepository(
    context: Context,
    private val db: CodeForgeDatabase,
) {
    private val workspaceRoot = File(context.applicationContext.filesDir, "workspace").apply {
        if (!exists()) mkdirs()
    }

    val folders: Flow<List<FolderEntity>> = db.folderDao().observeAllFolders()
    val files: Flow<List<CodeFileEntity>> = db.codeFileDao().observeAllFiles()
    val recentRuns: Flow<List<RunHistoryEntity>> = db.runHistoryDao().observeRecentRuns()
    val researchReports: Flow<List<ResearchReportEntity>> = db.researchReportDao().observeAllReports()

    suspend fun ensureSeeded(): CodeFileEntity? = withContext(Dispatchers.IO) {
        if (db.codeFileDao().count() > 0) {
            return@withContext null
        }
        val folderColors = mapOf(
            "Python Labs" to "emerald",
            "C++ Algorithms" to "violet",
            "JavaScript Studio" to "amber",
            "Bytecode & SQL" to "cyan",
        )
        val folderIds = linkedMapOf<String, Long>()
        for ((name, color) in folderColors) {
            val id = createFolder(name, color)
            folderIds[name] = id
        }

        var firstFile: CodeFileEntity? = null
        for (tpl in StarterTemplates.all) {
            val fId = folderIds[tpl.folderName]
            val created = createFile(
                name = tpl.fileName,
                language = tpl.language,
                folderId = fId,
                code = tpl.code,
                stdin = tpl.stdin,
            )
            if (firstFile == null) firstFile = created
        }
        firstFile
    }

    suspend fun createFolder(name: String, colorTag: String = "cyan"): Long = withContext(Dispatchers.IO) {
        val clean = sanitizeName(name).ifBlank { "New Project" }
        val dir = File(workspaceRoot, clean)
        if (!dir.exists()) dir.mkdirs()
        db.folderDao().insert(FolderEntity(name = clean, colorTag = colorTag))
    }

    suspend fun renameFolder(folder: FolderEntity, newName: String) = withContext(Dispatchers.IO) {
        val clean = sanitizeName(newName).ifBlank { folder.name }
        if (clean == folder.name) return@withContext
        val oldDir = File(workspaceRoot, folder.name)
        val newDir = File(workspaceRoot, clean)
        if (oldDir.exists() && !newDir.exists()) {
            oldDir.renameTo(newDir)
        } else if (!newDir.exists()) {
            newDir.mkdirs()
        }
        db.folderDao().update(folder.copy(name = clean, updatedAt = System.currentTimeMillis()))

        // Update relative paths of contained files
        val children = db.codeFileDao().getByFolderId(folder.id)
        for (child in children) {
            db.codeFileDao().update(child.copy(relativePath = "$clean/${child.name}"))
        }
    }

    suspend fun deleteFolder(folder: FolderEntity, deleteContainedFiles: Boolean) = withContext(Dispatchers.IO) {
        val children = db.codeFileDao().getByFolderId(folder.id)
        if (deleteContainedFiles) {
            children.forEach { deletePhysicalFile(it.relativePath) }
            db.codeFileDao().deleteByFolderId(folder.id)
        } else {
            // Move contained files to workspace root
            children.forEach { child ->
                val oldFile = File(workspaceRoot, child.relativePath)
                val newFile = File(workspaceRoot, child.name)
                if (oldFile.exists()) oldFile.renameTo(newFile)
                db.codeFileDao().update(child.copy(folderId = null, relativePath = child.name))
            }
        }
        val dir = File(workspaceRoot, folder.name)
        if (dir.exists()) dir.deleteRecursively()
        db.folderDao().deleteById(folder.id)
    }

    suspend fun createFile(
        name: String,
        language: CodeLanguage,
        folderId: Long?,
        code: String,
        stdin: String = "",
    ): CodeFileEntity = withContext(Dispatchers.IO) {
        val normalizedName = ensureExtension(sanitizeName(name).ifBlank { "snippet" }, language)
        val folderName = folderId?.let { db.folderDao().getById(it)?.name }
        val relPath = if (folderName != null) "$folderName/$normalizedName" else normalizedName
        writePhysicalFile(relPath, code)

        val entity = CodeFileEntity(
            folderId = folderId,
            name = normalizedName,
            languageId = language.id,
            code = code,
            stdin = stdin,
            relativePath = relPath,
            updatedAt = System.currentTimeMillis(),
        )
        val id = db.codeFileDao().insert(entity)
        entity.copy(id = id)
    }

    suspend fun saveFile(file: CodeFileEntity): CodeFileEntity = withContext(Dispatchers.IO) {
        val folderName = file.folderId?.let { db.folderDao().getById(it)?.name }
        val relPath = if (folderName != null) "$folderName/${file.name}" else file.name
        if (file.relativePath.isNotBlank() && file.relativePath != relPath) {
            deletePhysicalFile(file.relativePath)
        }
        writePhysicalFile(relPath, file.code)
        val updated = file.copy(relativePath = relPath, updatedAt = System.currentTimeMillis())
        db.codeFileDao().update(updated)
        updated
    }

    suspend fun renameFile(file: CodeFileEntity, newName: String): CodeFileEntity = withContext(Dispatchers.IO) {
        val lang = CodeLanguage.fromId(file.languageId)
        val normalized = ensureExtension(sanitizeName(newName).ifBlank { file.name }, lang)
        val folderName = file.folderId?.let { db.folderDao().getById(it)?.name }
        val newRel = if (folderName != null) "$folderName/$normalized" else normalized
        if (file.relativePath.isNotBlank() && file.relativePath != newRel) {
            val oldPhysical = File(workspaceRoot, file.relativePath)
            val newPhysical = File(workspaceRoot, newRel)
            newPhysical.parentFile?.mkdirs()
            if (oldPhysical.exists()) oldPhysical.renameTo(newPhysical)
            else writePhysicalFile(newRel, file.code)
        } else {
            writePhysicalFile(newRel, file.code)
        }
        val updated = file.copy(name = normalized, relativePath = newRel, updatedAt = System.currentTimeMillis())
        db.codeFileDao().update(updated)
        updated
    }

    suspend fun moveFileToFolder(file: CodeFileEntity, targetFolderId: Long?): CodeFileEntity = withContext(Dispatchers.IO) {
        val targetFolderName = targetFolderId?.let { db.folderDao().getById(it)?.name }
        val newRel = if (targetFolderName != null) "$targetFolderName/${file.name}" else file.name
        if (file.relativePath != newRel) {
            val oldPhysical = File(workspaceRoot, file.relativePath)
            val newPhysical = File(workspaceRoot, newRel)
            newPhysical.parentFile?.mkdirs()
            if (oldPhysical.exists()) oldPhysical.renameTo(newPhysical)
            else writePhysicalFile(newRel, file.code)
        }
        val updated = file.copy(folderId = targetFolderId, relativePath = newRel, updatedAt = System.currentTimeMillis())
        db.codeFileDao().update(updated)
        updated
    }

    suspend fun duplicateFile(file: CodeFileEntity): CodeFileEntity = withContext(Dispatchers.IO) {
        val lang = CodeLanguage.fromId(file.languageId)
        val base = file.name.removeSuffix(lang.extension)
        createFile(
            name = "${base}_copy${lang.extension}",
            language = lang,
            folderId = file.folderId,
            code = file.code,
            stdin = file.stdin,
        )
    }

    suspend fun deleteFile(file: CodeFileEntity) = withContext(Dispatchers.IO) {
        deletePhysicalFile(file.relativePath)
        db.codeFileDao().deleteById(file.id)
    }

    suspend fun logRun(entry: RunHistoryEntity) = withContext(Dispatchers.IO) {
        db.runHistoryDao().insert(entry)
    }

    suspend fun clearRunHistory() = withContext(Dispatchers.IO) {
        db.runHistoryDao().clearAll()
    }

    suspend fun saveResearchReport(report: ResearchFinalReport): Long = withContext(Dispatchers.IO) {
        val citationsArr = JSONArray().apply {
            report.citations.forEach { c ->
                put(
                    JSONObject().apply {
                        put("index", c.index)
                        put("title", c.title)
                        put("uri", c.uri)
                    }
                )
            }
        }
        val queriesArr = JSONArray().apply {
            report.searchQueries.forEach { put(it) }
        }
        db.researchReportDao().insert(
            ResearchReportEntity(
                title = report.title,
                question = report.question,
                markdownBody = report.markdownBody,
                citationsJson = citationsArr.toString(),
                queriesJson = queriesArr.toString(),
            )
        )
    }

    suspend fun deleteResearchReport(id: Long) = withContext(Dispatchers.IO) {
        db.researchReportDao().deleteById(id)
    }

    fun decodeCitations(json: String): List<ResearchCitation> {
        return try {
            val arr = JSONArray(json)
            (0 until arr.length()).map { i ->
                val obj = arr.getJSONObject(i)
                ResearchCitation(
                    index = obj.optInt("index", i + 1),
                    title = obj.optString("title", "Source"),
                    uri = obj.optString("uri", ""),
                )
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun decodeQueries(json: String): List<String> {
        return try {
            val arr = JSONArray(json)
            (0 until arr.length()).mapNotNull { arr.optString(it).takeIf { s -> s.isNotBlank() } }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun writePhysicalFile(relativePath: String, content: String) {
        val file = File(workspaceRoot, relativePath)
        file.parentFile?.mkdirs()
        file.writeText(content)
    }

    private fun deletePhysicalFile(relativePath: String) {
        if (relativePath.isBlank()) return
        val file = File(workspaceRoot, relativePath)
        if (file.exists()) file.delete()
    }

    private fun sanitizeName(raw: String): String =
        raw.trim().replace(Regex("[/\\\\:*?\"<>|]"), "_").take(48)

    private fun ensureExtension(name: String, language: CodeLanguage): String =
        if (name.endsWith(language.extension, ignoreCase = true)) name else "$name${language.extension}"
}
