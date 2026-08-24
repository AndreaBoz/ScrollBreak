package com.andreabozzali.scrollbreak.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/**
 * Palette verde-acqua su fondo ardesia.
 *
 * Due criteri hanno guidato la scelta. Primo, stare lontani dai colori di
 * Instagram (magenta, viola, arancio): l'app non è di Meta e non deve
 * sembrarlo. Secondo, il colore primario non deve avvicinarsi al rosso,
 * perché qui il rosso ha un significato preciso — avvisi e stati "da
 * verificare" — e due colori simili con significati opposti si leggono male.
 *
 * I colori "on*" sono dichiarati esplicitamente invece di lasciarli dedurre
 * a Material: così il testo dentro pulsanti e superfici resta leggibile in
 * entrambi i temi.
 */
private val TealLight = Color(0xFF4FD1C5)
private val TealDark = Color(0xFF0F766E)
private val TealDeep = Color(0xFF00312C)
private val Sand = Color(0xFFE0B980)

private val SlateBackground = Color(0xFF0E1417)
private val SlateSurface = Color(0xFF182226)
private val SlateOnSurface = Color(0xFFE3EAEA)

private val DarkColors = darkColorScheme(
    primary = TealLight,
    onPrimary = TealDeep,
    primaryContainer = Color(0xFF0B4F49),
    onPrimaryContainer = Color(0xFFB2F1E8),
    secondary = Sand,
    onSecondary = TealDeep,
    // Va dichiarato: è il colore della voce selezionata nel menu laterale.
    // Lasciandolo dedurre, Material usa il suo viola predefinito.
    secondaryContainer = Color(0xFF24403C),
    onSecondaryContainer = Color(0xFFCDE9E3),
    background = SlateBackground,
    onBackground = SlateOnSurface,
    surface = SlateSurface,
    onSurface = SlateOnSurface,
    surfaceVariant = Color(0xFF233035),
    onSurfaceVariant = Color(0xFFBECACB),
    error = Color(0xFFFF8A80),
    onError = Color(0xFF3B0906),
)

private val LightColors = lightColorScheme(
    primary = TealDark,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFB2F1E8),
    onPrimaryContainer = Color(0xFF00201C),
    secondary = Color(0xFF8A6A2F),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFD3E9E4),
    onSecondaryContainer = Color(0xFF16201F),
    background = Color(0xFFFBFCFC),
    onBackground = Color(0xFF16201F),
    surface = Color.White,
    onSurface = Color(0xFF16201F),
    surfaceVariant = Color(0xFFE4EBEA),
    onSurfaceVariant = Color(0xFF3F4948),
    error = Color(0xFFB3261E),
    onError = Color.White,
)

@Composable
fun ScrollBreakTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val colors = if (darkTheme) DarkColors else LightColors
    MaterialTheme(colorScheme = colors, content = content)
}
