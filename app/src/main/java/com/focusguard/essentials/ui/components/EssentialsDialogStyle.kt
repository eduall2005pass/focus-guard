package com.focusguard.essentials.ui.components

import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.TextFieldColors
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import com.focusguard.essentials.ui.theme.DarkForestText
import com.focusguard.essentials.ui.theme.DeepEmerald
import com.focusguard.essentials.ui.theme.MutedSlateText
import com.focusguard.essentials.ui.theme.SubtleGrayText

/**
 * Shared look for Daily Essentials dialogs.
 *
 * The Daily Essentials screens are not wrapped in a dark MaterialTheme, so Material 3 falls back to
 * its light defaults: dark typed text on a dark dialog (unreadable), and a dialog surface that is
 * identical to the card behind it (edges blend together). These tokens fix both.
 */

/** One step lighter than the card surface (0xFF13161B) so a dialog never melts into the card behind it. */
val EssentialsDialogSurface = Color(0xFF1C222B)

/** Slightly darker than the dialog surface so fields read as inset. */
val EssentialsFieldContainer = Color(0xFF14181E)

val EssentialsFieldBorder = Color(0xFF3A4352)

@Composable
fun essentialsFieldColors(): TextFieldColors = OutlinedTextFieldDefaults.colors(
    focusedTextColor = DarkForestText,
    unfocusedTextColor = DarkForestText,
    disabledTextColor = SubtleGrayText,
    focusedContainerColor = EssentialsFieldContainer,
    unfocusedContainerColor = EssentialsFieldContainer,
    disabledContainerColor = EssentialsFieldContainer,
    cursorColor = DeepEmerald,
    focusedBorderColor = DeepEmerald,
    unfocusedBorderColor = EssentialsFieldBorder,
    focusedLabelColor = DeepEmerald,
    unfocusedLabelColor = MutedSlateText,
    focusedPlaceholderColor = SubtleGrayText,
    unfocusedPlaceholderColor = SubtleGrayText
)
