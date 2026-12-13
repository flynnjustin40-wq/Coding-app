package com.example.ui.editor

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.compiler.CodeLanguage
import com.example.compiler.ExecutionResult
import com.example.compiler.SqlTableResult
import com.example.data.IdePreferences
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LocalSyntaxPalette
import com.example.viewmodel.EditorUiState
import com.example.viewmodel.OutputTab

@Composable
fun EditorScreen(
    state: EditorUiState,
    preferences: IdePreferences,
    onCodeChanged: (String) -> Unit,
    onStdinChanged: (String) -> Unit,
    onRunClick: () -> Unit,
    onStopClick: () -> Unit,
    onSaveClick: () -> Unit,
    onRenameFile: (String) -> Unit,
    onLanguageSelected: (CodeLanguage) -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onSelectOutputTab: (OutputTab) -> Unit,
    onToggleOutput: () -> Unit,
    onClearConsole: () -> Unit,
    onDismissBanner: () -> Unit,
) {
    val syntaxPalette = LocalSyntaxPalette.current
    val clipboard = LocalClipboardManager.current
    var showLanguageMenu by remember { mutableStateOf(false) }
    var showRenameDialog by remember { mutableStateOf(false) }

    var textFieldValue by remember(state.activeFile?.id) {
        mutableStateOf(TextFieldValue(state.code, TextRange(state.code.length)))
    }

    LaunchedEffect(state.code) {
        if (textFieldValue.text != state.code) {
            val safeCursor = textFieldValue.selection.start.coerceIn(0, state.code.length)
            textFieldValue = TextFieldValue(state.code, TextRange(safeCursor))
        }
    }

    val errorLines = remember(state.executionResult) {
        state.executionResult?.diagnostics?.map { it.line }?.toSet() ?: emptySet()
    }

    val insertSnippetAtCursor: (String) -> Unit = { token ->
        val sel = textFieldValue.selection
        val start = minOf(sel.start, sel.end).coerceIn(0, textFieldValue.text.length)
        val end = maxOf(sel.start, sel.end).coerceIn(0, textFieldValue.text.length)
        val updated = textFieldValue.text.substring(0, start) + token + textFieldValue.text.substring(end)
        val nextCursor = start + token.length
        textFieldValue = TextFieldValue(updated, TextRange(nextCursor))
        onCodeChanged(updated)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        // --- IDE Top Toolbar ---
        Surface(
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 2.dp,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    // File title pill (tap to rename)
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { showRenameDialog = true }
                            .testTag("active_file_pill"),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Code,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(16.dp),
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = state.fileName,
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false),
                                    )
                                    if (state.hasUnsavedChanges) {
                                        Spacer(Modifier.width(6.dp))
                                        Box(
                                            modifier = Modifier
                                                .size(7.dp)
                                                .clip(CircleShape)
                                                .background(MaterialTheme.colorScheme.tertiary),
                                        )
                                    }
                                }
                                Text(
                                    text = state.activeFile?.relativePath?.ifBlank { "Local workspace" }
                                        ?: "Unsaved scratchpad",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Icon(
                                imageVector = Icons.Rounded.Edit,
                                contentDescription = "Rename file",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(14.dp),
                            )
                        }
                    }

                    // Language Selector Badge
                    Box {
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { showLanguageMenu = true }
                                .testTag("language_selector_button"),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(
                                    text = state.language.shortLabel,
                                    style = MaterialTheme.typography.labelLarge.copy(fontFamily = JetBrainsMonoFamily),
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                )
                                Icon(
                                    imageVector = Icons.Rounded.KeyboardArrowDown,
                                    contentDescription = stringResource(R.string.cd_select_language),
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }

                        DropdownMenu(
                            expanded = showLanguageMenu,
                            onDismissRequest = { showLanguageMenu = false },
                        ) {
                            CodeLanguage.entries.forEach { lang ->
                                DropdownMenuItem(
                                    text = {
                                        Column {
                                            Text(
                                                text = "${lang.displayName} (${lang.extension})",
                                                style = MaterialTheme.typography.titleSmall,
                                            )
                                            Text(
                                                text = lang.engineLabel,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    },
                                    trailingIcon = if (lang == state.language) {
                                        {
                                            Icon(
                                                imageVector = Icons.Rounded.CheckCircle,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.secondary,
                                                modifier = Modifier.size(18.dp),
                                            )
                                        }
                                    } else null,
                                    onClick = {
                                        showLanguageMenu = false
                                        onLanguageSelected(lang)
                                    },
                                )
                            }
                        }
                    }

                    // Run / Stop CTA
                    if (state.isRunning) {
                        Button(
                            onClick = onStopClick,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.error,
                                contentColor = MaterialTheme.colorScheme.onError,
                            ),
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                            modifier = Modifier.testTag("stop_button"),
                        ) {
                            Icon(Icons.Rounded.Stop, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(stringResource(R.string.action_stop), style = MaterialTheme.typography.labelLarge)
                        }
                    } else {
                        Button(
                            onClick = onRunClick,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.secondary,
                                contentColor = MaterialTheme.colorScheme.onSecondary,
                            ),
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                            modifier = Modifier.testTag("run_code_button"),
                        ) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = stringResource(R.string.cd_run_code), modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(2.dp))
                            Text(stringResource(R.string.action_run), style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }

                // Secondary quick actions + runtime pill
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp)
                        .padding(bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            shape = RoundedCornerShape(6.dp),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Memory,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.secondary,
                                    modifier = Modifier.size(12.dp),
                                )
                                Text(
                                    text = state.language.engineLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        Text(
                            text = "${state.code.lines().size} lines",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = onUndo,
                            enabled = state.canUndo,
                            modifier = Modifier
                                .size(36.dp)
                                .testTag("undo_button"),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.Undo,
                                contentDescription = stringResource(R.string.action_undo),
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        IconButton(
                            onClick = onRedo,
                            enabled = state.canRedo,
                            modifier = Modifier
                                .size(36.dp)
                                .testTag("redo_button"),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.Redo,
                                contentDescription = stringResource(R.string.action_redo),
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        IconButton(
                            onClick = onSaveClick,
                            modifier = Modifier
                                .size(36.dp)
                                .testTag("save_file_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Save,
                                contentDescription = stringResource(R.string.cd_save_snippet),
                                tint = if (state.hasUnsavedChanges) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }

                AnimatedVisibility(visible = state.statusBanner != null) {
                    state.statusBanner?.let { banner ->
                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onDismissBanner() },
                        ) {
                            Text(
                                text = banner,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                            )
                        }
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
        }

        // --- Code Editor Surface (Synchronized Gutter + Syntax-Highlighted Input) ---
        val verticalScroll = rememberScrollState()
        val horizontalScroll = rememberScrollState()
        val lineCount = remember(textFieldValue.text) {
            maxOf(1, textFieldValue.text.count { it == '\n' } + 1)
        }
        val codeLineHeightSp = (preferences.fontSizeSp * 1.48f).sp
        val visualTransformation = remember(state.language, syntaxPalette) {
            SyntaxHighlightTransformation(state.language, syntaxPalette)
        }

        Row(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .background(syntaxPalette.editorBg)
                .verticalScroll(verticalScroll),
        ) {
            if (preferences.showLineNumbers) {
                Column(
                    modifier = Modifier
                        .background(syntaxPalette.gutterBg)
                        .padding(vertical = 12.dp, horizontal = 8.dp),
                    horizontalAlignment = Alignment.End,
                ) {
                    for (lineNum in 1..lineCount) {
                        val hasErr = lineNum in errorLines
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(if (hasErr) syntaxPalette.errorLineBg else Color.Transparent)
                                .padding(horizontal = 4.dp),
                        ) {
                            Text(
                                text = lineNum.toString(),
                                style = TextStyle(
                                    fontFamily = JetBrainsMonoFamily,
                                    fontSize = preferences.fontSizeSp.sp,
                                    lineHeight = codeLineHeightSp,
                                    color = if (hasErr) MaterialTheme.colorScheme.error else syntaxPalette.lineNumber,
                                    fontWeight = if (hasErr) FontWeight.Bold else FontWeight.Normal,
                                ),
                            )
                        }
                    }
                }
                Box(
                    modifier = Modifier
                        .width(1.dp)
                        .fillMaxHeight()
                        .background(MaterialTheme.colorScheme.outlineVariant),
                )
            }

            val editorModifier = if (preferences.wordWrap) {
                Modifier
                    .weight(1f)
                    .padding(horizontal = 12.dp, vertical = 12.dp)
            } else {
                Modifier
                    .weight(1f)
                    .horizontalScroll(horizontalScroll)
                    .padding(horizontal = 12.dp, vertical = 12.dp)
            }

            BasicTextField(
                value = textFieldValue,
                onValueChange = { updated ->
                    textFieldValue = updated
                    if (updated.text != state.code) {
                        onCodeChanged(updated.text)
                    }
                },
                textStyle = TextStyle(
                    fontFamily = JetBrainsMonoFamily,
                    fontSize = preferences.fontSizeSp.sp,
                    lineHeight = codeLineHeightSp,
                    color = syntaxPalette.plain,
                ),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                visualTransformation = visualTransformation,
                modifier = editorModifier.testTag("code_editor_input"),
            )
        }

        // --- Quick Symbol Accessory Strip ---
        val tabString = " ".repeat(preferences.tabWidth)
        val quickSymbols = remember(state.language, preferences.tabWidth) {
            listOf(
                "Tab" to tabString,
                "(" to "()",
                ")" to ")",
                "{" to "{}",
                "}" to "}",
                "[" to "[]",
                "]" to "]",
                "=" to " = ",
                ";" to ";",
                ":" to ":",
                "\"" to "\"\"",
                "'" to "''",
                "<<" to " << ",
                "->" to " -> ",
                "//" to "${state.language.commentPrefix} ",
            )
        }

        Surface(
            color = MaterialTheme.colorScheme.surfaceContainer,
            tonalElevation = 1.dp,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                LazyRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    items(quickSymbols) { (label, insertText) ->
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            shape = RoundedCornerShape(6.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable { insertSnippetAtCursor(insertText) },
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFamily),
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            )
                        }
                    }
                }
            }
        }

        // --- Collapsible Output, Stdin, Compiler & Problems Panel ---
        OutputConsoleDrawer(
            state = state,
            onSelectTab = onSelectOutputTab,
            onToggleExpanded = onToggleOutput,
            onStdinChanged = onStdinChanged,
            onClearConsole = onClearConsole,
            onCopyOutput = { text ->
                clipboard.setText(AnnotatedString(text))
            },
        )
    }

    if (showRenameDialog) {
        var nameInput by remember(state.fileName) { mutableStateOf(state.fileName) }
        AlertDialog(
            onDismissRequest = { showRenameDialog = false },
            title = { Text("Rename File") },
            text = {
                OutlinedTextField(
                    value = nameInput,
                    onValueChange = { nameInput = it },
                    label = { Text("Filename (${state.language.extension})") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (nameInput.isNotBlank()) onRenameFile(nameInput)
                        showRenameDialog = false
                    },
                ) { Text("Rename") }
            },
            dismissButton = {
                TextButton(onClick = { showRenameDialog = false }) { Text("Cancel") }
            },
        )
    }
}

@Composable
private fun OutputConsoleDrawer(
    state: EditorUiState,
    onSelectTab: (OutputTab) -> Unit,
    onToggleExpanded: () -> Unit,
    onStdinChanged: (String) -> Unit,
    onClearConsole: () -> Unit,
    onCopyOutput: (String) -> Unit,
) {
    val result = state.executionResult
    val problemCount = result?.diagnostics?.size ?: 0

    Surface(
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 4.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column {
            HorizontalDivider(color = MaterialTheme.colorScheme.outline)

            // Tab & Status Header Row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutputTabPill(
                        label = stringResource(R.string.tab_console),
                        selected = state.activeOutputTab == OutputTab.CONSOLE,
                        onClick = { onSelectTab(OutputTab.CONSOLE) },
                        testTag = "output_tab_console",
                    )
                    OutputTabPill(
                        label = stringResource(R.string.tab_stdin),
                        selected = state.activeOutputTab == OutputTab.STDIN,
                        badge = if (state.stdin.isNotBlank()) "•" else null,
                        onClick = { onSelectTab(OutputTab.STDIN) },
                        testTag = "output_tab_stdin",
                    )
                    OutputTabPill(
                        label = stringResource(R.string.tab_inspector),
                        selected = state.activeOutputTab == OutputTab.COMPILER,
                        onClick = { onSelectTab(OutputTab.COMPILER) },
                        testTag = "output_tab_compiler",
                    )
                    OutputTabPill(
                        label = stringResource(R.string.tab_problems),
                        selected = state.activeOutputTab == OutputTab.PROBLEMS,
                        badge = if (problemCount > 0) problemCount.toString() else null,
                        isErrorBadge = problemCount > 0,
                        onClick = { onSelectTab(OutputTab.PROBLEMS) },
                        testTag = "output_tab_problems",
                    )
                }

                if (state.isRunning) {
                    CircularProgressIndicator(
                        modifier = Modifier
                            .padding(horizontal = 6.dp)
                            .size(16.dp),
                        strokeWidth = 2.dp,
                    )
                } else if (result != null) {
                    Surface(
                        color = if (result.success) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.errorContainer,
                        shape = RoundedCornerShape(6.dp),
                    ) {
                        Text(
                            text = if (result.success) "OK · ${result.durationMs}ms" else "ERR",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (result.success) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp),
                        )
                    }
                }

                IconButton(
                    onClick = {
                        val copyText = buildString {
                            result?.stdout?.takeIf { it.isNotBlank() }?.let { appendLine(it) }
                            result?.stderr?.takeIf { it.isNotBlank() }?.let { appendLine(it) }
                        }.trim()
                        if (copyText.isNotEmpty()) onCopyOutput(copyText)
                    },
                    modifier = Modifier.size(36.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ContentCopy,
                        contentDescription = stringResource(R.string.cd_copy_output),
                        modifier = Modifier.size(16.dp),
                    )
                }

                IconButton(
                    onClick = onClearConsole,
                    modifier = Modifier.size(36.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteSweep,
                        contentDescription = stringResource(R.string.cd_clear_output),
                        modifier = Modifier.size(16.dp),
                    )
                }

                IconButton(
                    onClick = onToggleExpanded,
                    modifier = Modifier
                        .size(36.dp)
                        .testTag("toggle_output_panel_button"),
                ) {
                    Icon(
                        imageVector = if (state.isOutputExpanded) Icons.Rounded.KeyboardArrowDown else Icons.Rounded.KeyboardArrowUp,
                        contentDescription = stringResource(R.string.cd_toggle_panel),
                        modifier = Modifier.size(18.dp),
                    )
                }
            }

            AnimatedVisibility(visible = state.isOutputExpanded) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 140.dp, max = 220.dp)
                        .background(MaterialTheme.colorScheme.surfaceContainerLowest)
                        .padding(12.dp),
                ) {
                    when (state.activeOutputTab) {
                        OutputTab.CONSOLE -> ConsoleOutputContent(result = result, isRunning = state.isRunning)
                        OutputTab.STDIN -> StdinPanelContent(stdin = state.stdin, onStdinChanged = onStdinChanged)
                        OutputTab.COMPILER -> CompilerInspectorContent(result = result)
                        OutputTab.PROBLEMS -> ProblemsPanelContent(result = result)
                    }
                }
            }
        }
    }
}

@Composable
private fun OutputTabPill(
    label: String,
    selected: Boolean,
    badge: String? = null,
    isErrorBadge: Boolean = false,
    onClick: () -> Unit,
    testTag: String,
) {
    Surface(
        color = if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
        shape = RoundedCornerShape(8.dp),
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .testTag(testTag),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (badge != null) {
                Surface(
                    color = if (isErrorBadge) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.secondary,
                    shape = CircleShape,
                ) {
                    Text(
                        text = badge,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isErrorBadge) MaterialTheme.colorScheme.onError else MaterialTheme.colorScheme.onSecondary,
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun ConsoleOutputContent(result: ExecutionResult?, isRunning: Boolean) {
    val scroll = rememberScrollState()
    if (isRunning) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
            Text(
                text = "Compiling and executing on device...",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        return
    }

    if (result == null) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.Terminal,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = "Tap Run to compile and execute directly on your device.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        return
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(scroll)
            .testTag("console_output_text"),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (result.sqlTables.isNotEmpty()) {
            result.sqlTables.forEach { table ->
                SqlResultTableCard(table)
            }
        } else if (result.stdout.isNotBlank()) {
            Text(
                text = result.stdout,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontFamily = JetBrainsMonoFamily,
                    fontSize = 12.5.sp,
                    lineHeight = 18.sp,
                ),
                color = MaterialTheme.colorScheme.onSurface,
            )
        }

        if (result.stderr.isNotBlank()) {
            Surface(
                color = MaterialTheme.colorScheme.errorContainer,
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = result.stderr,
                    style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFamily),
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.padding(10.dp),
                )
            }
        }

        if (result.stdout.isBlank() && result.stderr.isBlank() && result.sqlTables.isEmpty()) {
            Text(
                text = if (result.returnValue != null) "Returned: ${result.returnValue}" else "(Program exited with no output)",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else if (result.returnValue != null && result.success) {
            Text(
                text = "↳ exit / return: ${result.returnValue}  (compile ${result.compileDurationMs}ms · run ${result.durationMs}ms)",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.secondary,
            )
        }
    }
}

@Composable
private fun SqlResultTableCard(table: SqlTableResult) {
    val hScroll = rememberScrollState()
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(8.dp)) {
            Text(
                text = table.title,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(bottom = 6.dp),
            )
            Column(modifier = Modifier.horizontalScroll(hScroll)) {
                Row(
                    modifier = Modifier
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                        .padding(vertical = 4.dp),
                ) {
                    table.columns.forEach { col ->
                        Text(
                            text = col,
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier
                                .width(110.dp)
                                .padding(horizontal = 6.dp),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                table.rows.forEach { row ->
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Row(modifier = Modifier.padding(vertical = 4.dp)) {
                        row.forEach { cell ->
                            Text(
                                text = cell,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier
                                    .width(110.dp)
                                    .padding(horizontal = 6.dp),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StdinPanelContent(stdin: String, onStdinChanged: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = "Standard Input (consumed by Python input(), C++ cin, JS prompt(), ForgeScript readLine())",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedTextField(
            value = stdin,
            onValueChange = onStdinChanged,
            placeholder = { Text("Enter input lines or space-separated values...", style = MaterialTheme.typography.labelMedium) },
            textStyle = TextStyle(fontFamily = JetBrainsMonoFamily, fontSize = 13.sp),
            modifier = Modifier
                .fillMaxWidth()
                .height(92.dp)
                .testTag("stdin_input_field"),
        )
    }
}

@Composable
private fun CompilerInspectorContent(result: ExecutionResult?) {
    val scroll = rememberScrollState()
    if (result == null) {
        Text(
            text = "Run a snippet to inspect lexical tokens, AST structure, and compiled VM bytecode / IR.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        return
    }
    val insp = result.inspection
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(scroll),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MetricBadge("Tokens", insp.tokenCount.toString())
            MetricBadge("Steps", insp.instructionCount.toString())
            if (insp.peakStackDepth > 0) MetricBadge("Stack", insp.peakStackDepth.toString())
            MetricBadge("Compile", "${result.compileDurationMs}ms")
        }
        if (insp.bytecodeDisassembly.isNotEmpty()) {
            Text("Bytecode / Runtime IR", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.tertiary)
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainer,
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = insp.bytecodeDisassembly.take(120).joinToString("\n"),
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily, lineHeight = 16.sp),
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(10.dp),
                )
            }
        }
        if (insp.astSummary.isNotBlank()) {
            Text("AST Structure", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainer,
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = insp.astSummary,
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily, lineHeight = 16.sp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(10.dp),
                )
            }
        }
    }
}

@Composable
private fun MetricBadge(label: String, value: String) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = RoundedCornerShape(6.dp),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
        }
    }
}

@Composable
private fun ProblemsPanelContent(result: ExecutionResult?) {
    val diagnostics = result?.diagnostics.orEmpty()
    if (diagnostics.isEmpty()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.CheckCircle,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.secondary,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = "No compiler or runtime diagnostics.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        return
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        diagnostics.forEach { d ->
            Surface(
                color = MaterialTheme.colorScheme.errorContainer,
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ErrorOutline,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(18.dp),
                    )
                    Column {
                        Text(
                            text = "${d.stage} · Line ${d.line}:${d.column}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.error,
                        )
                        Text(
                            text = d.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                        )
                    }
                }
            }
        }
    }
}
