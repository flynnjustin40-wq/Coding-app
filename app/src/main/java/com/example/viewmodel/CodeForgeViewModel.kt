package com.example.viewmodel

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.ai.ResearchAssistantService
import com.example.ai.ResearchFinalReport
import com.example.ai.ResearchProgressEvent
import com.example.compiler.CodeLanguage
import com.example.compiler.ExecutionResult
import com.example.compiler.OnDeviceCompiler
import com.example.data.CodeFileEntity
import com.example.data.CodeForgeDatabase
import com.example.data.FolderEntity
import com.example.data.IdePreferences
import com.example.data.IdePreferencesRepository
import com.example.data.ResearchReportEntity
import com.example.data.RunHistoryEntity
import com.example.data.StarterTemplate
import com.example.data.StarterTemplates
import com.example.data.WorkspaceRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

private const val TAG = "CodeForgeViewModel"

enum class MainTab {
    EDITOR,
    FILES,
    RESEARCH,
    HISTORY,
}

enum class OutputTab {
    CONSOLE,
    STDIN,
    COMPILER,
    PROBLEMS,
}

sealed interface ResearchUiState {
    data object Idle : ResearchUiState
    data class Investigating(val progress: ResearchProgressEvent) : ResearchUiState
    data class Success(val report: ResearchFinalReport) : ResearchUiState
    data class Error(val message: String) : ResearchUiState
}

data class EditorUiState(
    val activeFile: CodeFileEntity? = null,
    val fileName: String = "fibonacci_primes.py",
    val language: CodeLanguage = CodeLanguage.PYTHON,
    val code: String = StarterTemplates.all.first().code,
    val stdin: String = "",
    val hasUnsavedChanges: Boolean = false,
    val isRunning: Boolean = false,
    val executionResult: ExecutionResult? = null,
    val activeOutputTab: OutputTab = OutputTab.CONSOLE,
    val isOutputExpanded: Boolean = true,
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val statusBanner: String? = null,
)

class CodeForgeViewModel(application: Application) : AndroidViewModel(application) {
    private val db = CodeForgeDatabase.getInstance(application)
    val repository = WorkspaceRepository(application, db)
    private val prefsRepo = IdePreferencesRepository(application)
    private val compiler = OnDeviceCompiler(application)
    private val researchService = ResearchAssistantService()

    val folders: StateFlow<List<FolderEntity>> = repository.folders
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val files: StateFlow<List<CodeFileEntity>> = repository.files
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val recentRuns: StateFlow<List<RunHistoryEntity>> = repository.recentRuns
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val savedReports: StateFlow<List<ResearchReportEntity>> = repository.researchReports
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val preferences: StateFlow<IdePreferences> = prefsRepo.preferences
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), IdePreferences())

    private val _activeTab = MutableStateFlow(MainTab.EDITOR)
    val activeTab: StateFlow<MainTab> = _activeTab.asStateFlow()

    private val _editorState = MutableStateFlow(EditorUiState())
    val editorState: StateFlow<EditorUiState> = _editorState.asStateFlow()

    private val _researchState = MutableStateFlow<ResearchUiState>(ResearchUiState.Idle)
    val researchState: StateFlow<ResearchUiState> = _researchState.asStateFlow()

    private val undoStack = ArrayDeque<String>()
    private val redoStack = ArrayDeque<String>()
    private var runJob: Job? = null
    private var researchJob: Job? = null

    init {
        viewModelScope.launch {
            val seededFirst = repository.ensureSeeded()
            if (seededFirst != null) {
                loadFileIntoEditor(seededFirst, switchTab = false)
            } else {
                // Load most recently edited file once flow emits
                files.collect { list ->
                    if (_editorState.value.activeFile == null && list.isNotEmpty()) {
                        loadFileIntoEditor(list.first(), switchTab = false)
                    }
                }
            }
        }
    }

    fun selectTab(tab: MainTab) {
        _activeTab.value = tab
    }

    fun selectOutputTab(tab: OutputTab) {
        _editorState.update { it.copy(activeOutputTab = tab, isOutputExpanded = true) }
    }

    fun toggleOutputExpanded() {
        _editorState.update { it.copy(isOutputExpanded = !it.isOutputExpanded) }
    }

    fun clearStatusBanner() {
        _editorState.update { it.copy(statusBanner = null) }
    }

    fun onCodeChanged(newCode: String) {
        val current = _editorState.value.code
        if (newCode == current) return
        undoStack.addLast(current)
        if (undoStack.size > 60) undoStack.removeFirst()
        redoStack.clear()
        _editorState.update {
            it.copy(
                code = newCode,
                hasUnsavedChanges = true,
                canUndo = undoStack.isNotEmpty(),
                canRedo = false,
            )
        }
    }

    fun onStdinChanged(newStdin: String) {
        _editorState.update { it.copy(stdin = newStdin, hasUnsavedChanges = true) }
    }

    fun undo() {
        val prev = undoStack.removeLastOrNull() ?: return
        redoStack.addLast(_editorState.value.code)
        _editorState.update {
            it.copy(
                code = prev,
                hasUnsavedChanges = true,
                canUndo = undoStack.isNotEmpty(),
                canRedo = redoStack.isNotEmpty(),
            )
        }
    }

    fun redo() {
        val next = redoStack.removeLastOrNull() ?: return
        undoStack.addLast(_editorState.value.code)
        _editorState.update {
            it.copy(
                code = next,
                hasUnsavedChanges = true,
                canUndo = undoStack.isNotEmpty(),
                canRedo = redoStack.isNotEmpty(),
            )
        }
    }

    fun switchLanguage(language: CodeLanguage) {
        val st = _editorState.value
        if (st.language == language) return
        val base = st.fileName.substringBeforeLast('.')
        val newName = "$base${language.extension}"
        val shouldReplaceBoilerplate = st.code.trim().isEmpty()
        _editorState.update {
            it.copy(
                language = language,
                fileName = newName,
                code = if (shouldReplaceBoilerplate) StarterTemplates.boilerplateFor(language, base) else it.code,
                hasUnsavedChanges = true,
                executionResult = null,
            )
        }
    }

    fun runCode() {
        val st = _editorState.value
        runJob?.cancel()
        runJob = viewModelScope.launch {
            _editorState.update { it.copy(isRunning = true, isOutputExpanded = true) }
            try {
                val result = compiler.compileAndRun(st.language, st.code, st.stdin)
                val targetTab = if (!result.success && result.diagnostics.isNotEmpty()) {
                    OutputTab.PROBLEMS
                } else {
                    OutputTab.CONSOLE
                }
                _editorState.update {
                    it.copy(
                        isRunning = false,
                        executionResult = result,
                        activeOutputTab = if (it.activeOutputTab == OutputTab.COMPILER) OutputTab.COMPILER else targetTab,
                    )
                }
                val preview = (result.stdout.ifBlank { result.stderr.ifBlank { result.returnValue ?: "(no output)" } }).take(160)
                repository.logRun(
                    RunHistoryEntity(
                        fileName = st.fileName,
                        languageId = st.language.id,
                        success = result.success,
                        durationMs = result.durationMs,
                        outputPreview = preview,
                        codeSnapshot = st.code,
                    )
                )
            } catch (e: CancellationException) {
                _editorState.update { it.copy(isRunning = false) }
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Execution failed unexpectedly", e)
                _editorState.update {
                    it.copy(
                        isRunning = false,
                        executionResult = ExecutionResult(
                            success = false,
                            stdout = "",
                            stderr = "Internal error: ${e.message}",
                        ),
                    )
                }
            }
        }
    }

    fun stopExecution() {
        runJob?.cancel()
        _editorState.update { it.copy(isRunning = false, statusBanner = "Execution stopped") }
    }

    fun clearConsole() {
        _editorState.update { it.copy(executionResult = null) }
    }

    fun saveCurrentFile() {
        viewModelScope.launch {
            val st = _editorState.value
            val existing = st.activeFile
            val saved = if (existing != null) {
                repository.saveFile(
                    existing.copy(
                        name = st.fileName,
                        languageId = st.language.id,
                        code = st.code,
                        stdin = st.stdin,
                    )
                )
            } else {
                repository.createFile(
                    name = st.fileName,
                    language = st.language,
                    folderId = folders.value.firstOrNull()?.id,
                    code = st.code,
                    stdin = st.stdin,
                )
            }
            _editorState.update {
                it.copy(
                    activeFile = saved,
                    fileName = saved.name,
                    hasUnsavedChanges = false,
                    statusBanner = "Saved to ${saved.relativePath}",
                )
            }
        }
    }

    fun loadFileIntoEditor(file: CodeFileEntity, switchTab: Boolean = true) {
        undoStack.clear()
        redoStack.clear()
        _editorState.value = EditorUiState(
            activeFile = file,
            fileName = file.name,
            language = CodeLanguage.fromId(file.languageId),
            code = file.code,
            stdin = file.stdin,
            hasUnsavedChanges = false,
            executionResult = null,
            isOutputExpanded = true,
        )
        if (switchTab) _activeTab.value = MainTab.EDITOR
    }

    // --- Local Folder & File Management ---

    fun createFolder(name: String, colorTag: String = "cyan") {
        if (name.isBlank()) return
        viewModelScope.launch {
            repository.createFolder(name, colorTag)
        }
    }

    fun renameFolder(folder: FolderEntity, newName: String) {
        if (newName.isBlank()) return
        viewModelScope.launch {
            repository.renameFolder(folder, newName)
        }
    }

    fun deleteFolder(folder: FolderEntity, deleteContainedFiles: Boolean) {
        viewModelScope.launch {
            repository.deleteFolder(folder, deleteContainedFiles)
        }
    }

    fun createNewFile(name: String, language: CodeLanguage, folderId: Long?, initialCode: String? = null) {
        viewModelScope.launch {
            val code = initialCode ?: StarterTemplates.boilerplateFor(language, name.ifBlank { "Snippet" })
            val created = repository.createFile(
                name = name.ifBlank { "main${language.extension}" },
                language = language,
                folderId = folderId,
                code = code,
            )
            loadFileIntoEditor(created, switchTab = true)
            _editorState.update { it.copy(statusBanner = "Created ${created.relativePath}") }
        }
    }

    fun renameFile(file: CodeFileEntity, newName: String) {
        if (newName.isBlank()) return
        viewModelScope.launch {
            val updated = repository.renameFile(file, newName)
            if (_editorState.value.activeFile?.id == file.id) {
                _editorState.update {
                    it.copy(
                        activeFile = updated,
                        fileName = updated.name,
                        statusBanner = "Renamed to ${updated.name}",
                    )
                }
            }
        }
    }

    fun renameActiveFile(newName: String) {
        val active = _editorState.value.activeFile
        if (active != null) {
            renameFile(active, newName)
        } else {
            val lang = _editorState.value.language
            val clean = newName.trim().let { if (it.endsWith(lang.extension)) it else "$it${lang.extension}" }
            _editorState.update { it.copy(fileName = clean, hasUnsavedChanges = true) }
        }
    }

    fun moveFileToFolder(file: CodeFileEntity, targetFolderId: Long?) {
        viewModelScope.launch {
            val updated = repository.moveFileToFolder(file, targetFolderId)
            if (_editorState.value.activeFile?.id == file.id) {
                _editorState.update {
                    it.copy(
                        activeFile = updated,
                        statusBanner = "Moved to ${updated.relativePath}",
                    )
                }
            }
        }
    }

    fun duplicateFile(file: CodeFileEntity) {
        viewModelScope.launch {
            repository.duplicateFile(file)
        }
    }

    fun deleteFile(file: CodeFileEntity) {
        viewModelScope.launch {
            repository.deleteFile(file)
            if (_editorState.value.activeFile?.id == file.id) {
                val remaining = files.value.firstOrNull { it.id != file.id }
                if (remaining != null) loadFileIntoEditor(remaining, switchTab = false)
                else _editorState.update { it.copy(activeFile = null) }
            }
        }
    }

    fun cloneTemplate(template: StarterTemplate, targetFolderId: Long?) {
        viewModelScope.launch {
            val created = repository.createFile(
                name = template.fileName,
                language = template.language,
                folderId = targetFolderId,
                code = template.code,
                stdin = template.stdin,
            )
            loadFileIntoEditor(created, switchTab = true)
            _editorState.update { it.copy(statusBanner = "Opened template ${created.name}") }
        }
    }

    fun loadRunSnapshot(run: RunHistoryEntity) {
        undoStack.clear()
        redoStack.clear()
        _editorState.value = EditorUiState(
            activeFile = null,
            fileName = run.fileName,
            language = CodeLanguage.fromId(run.languageId),
            code = run.codeSnapshot,
            hasUnsavedChanges = true,
            statusBanner = "Loaded code snapshot from run history",
        )
        _activeTab.value = MainTab.EDITOR
    }

    fun clearRunHistory() {
        viewModelScope.launch { repository.clearRunHistory() }
    }

    // --- Autonomous Research Assistant ---

    fun startResearch(question: String, includeActiveCode: Boolean) {
        if (question.isBlank()) return
        researchJob?.cancel()
        researchJob = viewModelScope.launch {
            _researchState.value = ResearchUiState.Investigating(
                ResearchProgressEvent(phaseLabel = "Initializing autonomous research pipeline...")
            )
            try {
                val contextCode = if (includeActiveCode) {
                    "File: ${_editorState.value.fileName} (${_editorState.value.language.displayName})\n${_editorState.value.code}"
                } else null

                val report = researchService.runAutonomousResearch(
                    question = question,
                    codeContext = contextCode,
                ) { progress ->
                    _researchState.value = ResearchUiState.Investigating(progress)
                }
                _researchState.value = ResearchUiState.Success(report)
                repository.saveResearchReport(report)
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Autonomous research timed out after fallback attempt", e)
                _researchState.value = ResearchUiState.Error(
                    "Research request timed out after trying primary and fallback models. Please try a narrower question or retry."
                )
            } catch (e: CancellationException) {
                _researchState.value = ResearchUiState.Idle
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Autonomous research failed", e)
                _researchState.value = ResearchUiState.Error(
                    e.localizedMessage ?: "Research assistant encountered an error."
                )
            }
        }
    }

    fun cancelResearch() {
        researchJob?.cancel()
        _researchState.value = ResearchUiState.Idle
    }

    fun openSavedReport(entity: ResearchReportEntity) {
        val report = ResearchFinalReport(
            title = entity.title,
            question = entity.question,
            markdownBody = entity.markdownBody,
            citations = repository.decodeCitations(entity.citationsJson),
            searchQueries = repository.decodeQueries(entity.queriesJson),
            subQuestions = emptyList(),
        )
        _researchState.value = ResearchUiState.Success(report)
    }

    fun deleteSavedReport(id: Long) {
        viewModelScope.launch { repository.deleteResearchReport(id) }
    }

    fun resetResearchToIdle() {
        _researchState.value = ResearchUiState.Idle
    }

    fun openCodeFromResearch(code: String, languageHint: String?) {
        val lang = when (languageHint?.lowercase()?.trim()) {
            "python", "py" -> CodeLanguage.PYTHON
            "javascript", "js", "ts", "typescript" -> CodeLanguage.JAVASCRIPT
            "cpp", "c++", "c", "cc" -> CodeLanguage.CPP
            "sql", "sqlite" -> CodeLanguage.SQL
            "fs", "forgescript" -> CodeLanguage.FORGESCRIPT
            else -> CodeLanguage.PYTHON
        }
        createNewFile(
            name = "research_snippet${lang.extension}",
            language = lang,
            folderId = folders.value.firstOrNull()?.id,
            initialCode = code.trim(),
        )
    }

    // --- IDE Preferences ---

    fun setFontSize(sizeSp: Float) = viewModelScope.launch { prefsRepo.setFontSize(sizeSp) }
    fun setTabWidth(width: Int) = viewModelScope.launch { prefsRepo.setTabWidth(width) }
    fun setShowLineNumbers(show: Boolean) = viewModelScope.launch { prefsRepo.setShowLineNumbers(show) }
    fun setWordWrap(wrap: Boolean) = viewModelScope.launch { prefsRepo.setWordWrap(wrap) }
    fun setThemeMode(mode: String) = viewModelScope.launch { prefsRepo.setThemeMode(mode) }
}
