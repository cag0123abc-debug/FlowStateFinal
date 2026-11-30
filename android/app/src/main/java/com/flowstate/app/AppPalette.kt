package com.flowstate.app

import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.graphics.Color

val LocalAppPalette = compositionLocalOf { paletteFor(UiPrefs()) }
val LocalUiPrefs = compositionLocalOf { UiPrefs() }

/** Complete colour set for a theme, before per-user overrides are applied. */
data class AppPalette(
    val canvas: Color,
    val card: Color,
    val ink: Color,
    val muted: Color,
    val primary: Color,
    val rail: Color,
    val dark: Boolean = false
)

private val Classic = AppPalette(
    canvas = Color(0xFFF5E6E1),
    card = Color(0xFFFFFCFA),
    ink = Color(0xFF252B45),
    muted = Color(0xFF66708A),
    primary = Color(0xFF3D5BA9),
    rail = Color(0xFFE8DCD9)
)

private val Oled = AppPalette(
    canvas = Color(0xFF000000),
    card = Color(0xFF111111),
    ink = Color(0xFFF0F2F5),
    muted = Color(0xFFAAAAAA),
    primary = Color(0xFF5E81F4),
    rail = Color(0xFF141419),
    dark = true
)

private val Sunset = AppPalette(
    canvas = Color(0xFFFCEADE),
    card = Color(0xFFFFF6EE),
    ink = Color(0xFF2D1E2F),
    muted = Color(0xFF7A5B62),
    primary = Color(0xFFE05638),
    rail = Color(0xFFF5D9CB)
)

private val Neon = AppPalette(
    canvas = Color(0xFF0D0221),
    card = Color(0xFF19053B),
    ink = Color(0xFF00CCCC),
    muted = Color(0xFF7FB3D5),
    primary = Color(0xFFFF00FF),
    rail = Color(0xFF12042C),
    dark = true
)

private val Forest = AppPalette(
    canvas = Color(0xFFE8F5E9),
    card = Color(0xFFF7FBF7),
    ink = Color(0xFF1C2D27),
    muted = Color(0xFF4A6B5A),
    primary = Color(0xFF2D6A4F),
    rail = Color(0xFFD6EAD8)
)

private val SECTION_HUES = mapOf(
    "home" to Color(0xFFF5E6E1),
    "school" to Color(0xFFF7DEDE),
    "work" to Color(0xFFDFE7F5),
    "deyc" to Color(0xFFDCF2E2),
    "personal" to Color(0xFFE5DCF5)
)

/** Builds the final palette, applying the user's accent, text and section overrides. */
fun paletteFor(prefs: UiPrefs): AppPalette {
    val base = when (prefs.theme) {
        UiPrefs.THEME_OLED -> Oled
        UiPrefs.THEME_SUNSET -> Sunset
        UiPrefs.THEME_NEON -> Neon
        UiPrefs.THEME_FOREST -> Forest
        else -> Classic
    }
    return base.copy(
        primary = Color(prefs.accentColor),
        ink = prefs.textColor?.let { Color(it) } ?: base.ink
    )
}

fun sectionCanvas(prefs: UiPrefs, palette: AppPalette, section: String): Color =
    prefs.sectionColors[section]?.let { Color(it) }
        ?: if (prefs.theme == UiPrefs.THEME_CLASSIC) {
            SECTION_HUES[section] ?: palette.canvas
        } else {
            palette.canvas
        }

val SectionSwatches = listOf(
    Color(0xFFF5E6E1), Color(0xFFF7DEDE), Color(0xFFDFE7F5),
    Color(0xFFDCF2E2), Color(0xFFE5DCF5), Color(0xFF000000),
    Color(0xFF0D0221), Color(0xFFFCEADE)
)

val AccentSwatches = listOf(
    Color(0xFF3D5BA9), Color(0xFFE05638), Color(0xFF2D6A4F),
    Color(0xFFFF00FF), Color(0xFF5E81F4), Color(0xFFB65C78)
)
