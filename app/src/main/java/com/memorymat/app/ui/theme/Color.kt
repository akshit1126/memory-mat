package com.memorymat.app.ui.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.expressiveLightColorScheme
import androidx.compose.ui.graphics.Color

val MemoryMatLightColorScheme = expressiveLightColorScheme()
val MemoryMatDarkColorScheme = darkColorScheme()

// Realistic self-healing cutting mat green & crisp chalk-white ink
val CuttingMatGreenBase = Color(0xFF0B6342)
val CuttingMatInk = Color(0xFFF4FBF7)

// Terracotta / burnt orange cutting mat palette
val CuttingMatTerracottaBase = Color(0xFFA63D0E)
val CuttingMatTerracottaInk = Color(0xFFFFF4EB)

// Architectural blueprint cobalt blue cutting mat palette
val CuttingMatBlueprintBase = Color(0xFF1651A8)
val CuttingMatBlueprintInk = Color(0xFFEEF6FF)

enum class MatColorScheme(
    val id: String,
    val label: String,
    val matColor: Color,
    val inkColor: Color,
    val shadowColor: Color,
    val sunColor: Color,
) {
    EMERALD(
        id = "emerald",
        label = "Emerald",
        matColor = CuttingMatGreenBase,
        inkColor = CuttingMatInk,
        shadowColor = Color(0xFF01130E),
        sunColor = Color(0xFFF5FFC7),
    ),
    TERRACOTTA(
        id = "terracotta",
        label = "Terracotta",
        matColor = CuttingMatTerracottaBase,
        inkColor = CuttingMatTerracottaInk,
        shadowColor = Color(0xFF280902),
        sunColor = Color(0xFFFFE2B3),
    ),
    BLUEPRINT(
        id = "blueprint",
        label = "Blueprint",
        matColor = CuttingMatBlueprintBase,
        inkColor = CuttingMatBlueprintInk,
        shadowColor = Color(0xFF030D24),
        sunColor = Color(0xFFE0F1FF),
    ),
    ;

    companion object {
        fun fromId(id: String?): MatColorScheme =
            entries.firstOrNull { it.id == id } ?: EMERALD
    }
}

