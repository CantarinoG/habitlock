package com.habitlock.app.ui

import androidx.compose.foundation.LocalIndication
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.sp

object Colors {
    val Black = Color(0xFF000000)
    val Ink = Color(0xFFFFFFFF)
    val Mute = Color(0xFFAAA098)
    val Champagne = Color(0xFFCDAC8C)
    val OnChampagne = Color(0xFF15100C)
    val Hair = Color(0x40CDAC8C)
    val Pill = Color(0xFF1C1A19)
    val Fail = Color(0xFFE58A78)
}

/** Colours a category can have. The names are stored in the database. */
val PALETTE: Map<String, Color> = linkedMapOf(
    "Champagne" to Colors.Champagne,
    "Brass" to Color(0xFFCDB968),
    "Copper" to Color(0xFFCF8C62),
    "Rose" to Color(0xFFD69A9F),
    "Mauve" to Color(0xFFBD94BF),
    "Iris" to Color(0xFFA2A1DA),
    "Mist" to Color(0xFF8FB4D3),
    "Lagoon" to Color(0xFF7DBAB2),
    "Sage" to Color(0xFFA4BD8F),
    "Pearl" to Color(0xFFD9D4CD),
)

fun tint(name: String?) = PALETTE[name] ?: Colors.Champagne

@Composable
fun HabitlockTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Colors.Champagne, onPrimary = Colors.OnChampagne,
            primaryContainer = Color(0xFF4A3C2F), onPrimaryContainer = Colors.Ink,
            secondary = Colors.Champagne, onSecondary = Colors.OnChampagne,
            secondaryContainer = Color(0xFF4A3C2F), onSecondaryContainer = Colors.Ink,
            tertiary = Colors.Champagne, tertiaryContainer = Color(0xFF4A3C2F), onTertiaryContainer = Colors.Ink,
            background = Colors.Black, onBackground = Colors.Ink, surface = Colors.Black, onSurface = Colors.Ink,
            onSurfaceVariant = Colors.Mute, surfaceVariant = Colors.Pill, outline = Colors.Hair, error = Colors.Fail,
            surfaceContainer = Colors.Pill, surfaceContainerHigh = Colors.Pill, surfaceContainerHighest = Color(0xFF2A2725),
        ),
    ) {
        CompositionLocalProvider(
            LocalContentColor provides Colors.Ink,
            LocalTextStyle provides TextStyle(fontSize = 16.sp, lineHeight = 23.sp),
            LocalIndication provides ripple(color = Colors.Champagne),
            content = content,
        )
    }
}
