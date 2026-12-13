package com.example.ui.theme

import androidx.compose.ui.graphics.Color

// Precision Obsidian Dark IDE Palette
val ObsidianBg = Color(0xFF0B101B)
val ObsidianSurface = Color(0xFF111827)
val ObsidianSurfaceContainer = Color(0xFF161F30)
val ObsidianSurfaceHigh = Color(0xFF1E293B)
val ObsidianOutline = Color(0xFF2B384F)
val ObsidianTextPrimary = Color(0xFFE2E8F0)
val ObsidianTextMuted = Color(0xFF94A3B8)

val CyanElectric = Color(0xFF38BDF8)
val CyanOnPrimary = Color(0xFF041C2C)
val CyanContainer = Color(0xFF0C3651)
val CyanOnContainer = Color(0xFFBAE6FD)

val EmeraldRun = Color(0xFF34D399)
val EmeraldOnSecondary = Color(0xFF04261B)
val EmeraldContainer = Color(0xFF0A3A2B)
val EmeraldOnContainer = Color(0xFFA7F3D0)

val AmberForge = Color(0xFFF59E0B)
val AmberOnTertiary = Color(0xFF2E1A00)
val AmberContainer = Color(0xFF422805)
val AmberOnContainer = Color(0xFFFDE68A)

val CoralError = Color(0xFFFB7185)
val CoralContainer = Color(0xFF4C1120)
val CoralOnContainer = Color(0xFFFFE4E6)

// Crisp Paper Light IDE Palette
val PaperBg = Color(0xFFF4F7FB)
val PaperSurface = Color(0xFFFFFFFF)
val PaperSurfaceContainer = Color(0xFFEBF0F7)
val PaperSurfaceHigh = Color(0xFFE2E8F0)
val PaperOutline = Color(0xFFCBD5E1)
val PaperTextPrimary = Color(0xFF0F172A)
val PaperTextMuted = Color(0xFF475569)

val SkyPrimaryLight = Color(0xFF0284C7)
val SkyContainerLight = Color(0xFFE0F2FE)
val SkyOnContainerLight = Color(0xFF0C4A6E)

val EmeraldLight = Color(0xFF059669)
val EmeraldContainerLight = Color(0xFFD1FAE5)
val EmeraldOnContainerLight = Color(0xFF064E3B)

val AmberLight = Color(0xFFD97706)
val AmberContainerLight = Color(0xFFFEF3C7)
val AmberOnContainerLight = Color(0xFF78350F)

val RoseErrorLight = Color(0xFFE11D48)
val RoseContainerLight = Color(0xFFFFE4E6)

// Syntax Highlighting Palettes
data class SyntaxPalette(
    val plain: Color,
    val keyword: Color,
    val typeName: Color,
    val string: Color,
    val number: Color,
    val comment: Color,
    val function: Color,
    val preprocessor: Color,
    val operator: Color,
    val lineNumber: Color,
    val activeLineBg: Color,
    val errorLineBg: Color,
    val editorBg: Color,
    val gutterBg: Color,
)

val DarkSyntaxPalette = SyntaxPalette(
    plain = Color(0xFFE2E8F0),
    keyword = Color(0xFFC084FC),
    typeName = Color(0xFF38BDF8),
    string = Color(0xFF34D399),
    number = Color(0xFFFBBF24),
    comment = Color(0xFF64748B),
    function = Color(0xFF60A5FA),
    preprocessor = Color(0xFFF472B6),
    operator = Color(0xFF94A3B8),
    lineNumber = Color(0xFF475569),
    activeLineBg = Color(0xFF1A2438),
    errorLineBg = Color(0x38FB7185),
    editorBg = Color(0xFF0E1420),
    gutterBg = Color(0xFF0B101B),
)

val LightSyntaxPalette = SyntaxPalette(
    plain = Color(0xFF0F172A),
    keyword = Color(0xFF7C3AED),
    typeName = Color(0xFF0284C7),
    string = Color(0xFF059669),
    number = Color(0xFFD97706),
    comment = Color(0xFF94A3B8),
    function = Color(0xFF2563EB),
    preprocessor = Color(0xFFDB2777),
    operator = Color(0xFF64748B),
    lineNumber = Color(0xFF94A3B8),
    activeLineBg = Color(0xFFF1F5F9),
    errorLineBg = Color(0x28E11D48),
    editorBg = Color(0xFFFFFFFF),
    gutterBg = Color(0xFFF8FAFC),
)
