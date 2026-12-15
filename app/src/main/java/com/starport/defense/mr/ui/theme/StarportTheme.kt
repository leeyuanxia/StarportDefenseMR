package com.starport.defense.mr.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.systemColorScheme

/**
 * Kepler-7B warm industrial sci-fi named application colors from design-doc.md.
 * Kept strictly separate from native PicoTheme ColorScheme roles.
 */
object AppColors {
    val keplerAmber = Color(0xFFF2A93B)       // design-style: fixed-figma-color design-doc.md brandAmber=#F2A93B
    val amberBright = Color(0xFFFFD166)       // design-style: fixed-figma-color design-doc.md amberBright=#FFD166
    val amberInk = Color(0xFF1A1205)          // design-style: fixed-figma-color design-doc.md amberInk=#1A1205
    val titanium = Color(0xFFEAE6DC)          // design-style: fixed-figma-color design-doc.md titanium=#EAE6DC
    val terracotta = Color(0xFF8C6248)        // design-style: fixed-figma-color design-doc.md terracotta=#8C6248

    // Warm translucent frosted-glass tokens calibrated directly to ui-gallery mockups
    val glassScrim = Color(0x7823252C)        // warm frosted obsidian glass matching 01-sortie-campaign.png
    val navCapsuleBg = Color(0x883A3B40)      // airy floating top tab capsule glass
    val navActiveBg = Color(0xEB0E1015)       // pitch-dark active icon circle matching mockup
    val segTrackBg = Color(0x45FFFFFF)        // sleek compact frosted segmented pill track
    val segActiveBg = Color(0xD6E4E8EF)       // crisp bright frosted white active segment pill
    val cardDark = Color(0xD8151923)          // deep charcoal inner card matching mockup
    val cardDarkAlt = Color(0xC81B2130)       // elevated inner stage row
    val cardSelected = Color(0x38F2A93B)      // warm amber glow wash on selected row
    val cardBorder = Color(0x33FFFFFF)        // hairline frosted border
    val pillDark = Color(0xDC0C0F16)          // pitch-dark header resource pills matching mockup
    val holoCardBg = Color(0xCC121926)        // translucent dark holographic draft card base
    val warmWhite = Color(0xFFFFFBF2)         // design-style: fixed-figma-color design-doc.md labelPrimaryLight=#FFFBF2
    val mutedText = Color(0xCCE6ECF6)         // design-style: fixed-figma-color design-doc.md mutedText
    val hintText = Color(0xB0C7D2E6)          // design-style: fixed-figma-color design-doc.md hintText
    val darkInk = Color(0xFF141821)           // design-style: fixed-figma-color design-doc.md darkInk

    // Semantic status colors
    val danger = Color(0xFFFF4D5A)            // design-style: fixed-figma-color design-doc.md error=#FF4D5A
    val warning = Color(0xFFF5A623)           // design-style: fixed-figma-color design-doc.md alert=#F5A623
    val success = Color(0xFF7EE04A)           // design-style: fixed-figma-color design-doc.md passable=#7EE04A
    val accentBlue = Color(0xFF3B82F6)        // design-style: fixed-figma-color design-doc.md interaction=#3B82F6
    val shieldCyan = Color(0xFF4CC9F0)        // design-style: fixed-figma-color design-doc.md shieldCyan=#4CC9F0

    // 4 Alien Faction Ecological Colors
    val factionSwarm = Color(0xFF8CE02C)      // design-style: fixed-figma-color design-doc.md factionSwarm
    val factionSilica = Color(0xFF7B5CFF)     // design-style: fixed-figma-color design-doc.md factionSilica
    val factionAegis = Color(0xFF60A5FA)      // design-style: fixed-figma-color design-doc.md factionAegis
    val factionVoid = Color(0xFFF72585)       // design-style: fixed-figma-color design-doc.md factionVoid

    // 6 Element Colors
    val elemPhysical = Color(0xFFCBD5E1)      // design-style: fixed-figma-color design-doc.md elemPhysical
    val elemFire = Color(0xFFFF6B35)          // design-style: fixed-figma-color design-doc.md elemFire
    val elemIce = Color(0xFF4CC9F0)           // design-style: fixed-figma-color design-doc.md elemIce
    val elemElectric = Color(0xFFA78BFA)      // design-style: fixed-figma-color design-doc.md elemElectric
    val elemWind = Color(0xFF2DD4BF)          // design-style: fixed-figma-color design-doc.md elemWind
    val elemEnergy = Color(0xFFFDE047)        // design-style: fixed-figma-color design-doc.md elemEnergy

    // 7 Rarity Tiers + 0 = Unforged (Lv.1 fresh starter)
    fun rarityColor(tier: Int): Color = when (tier) {
        0 -> Color(0xFF64748B) // unequipped/unforged slate
        1 -> Color(0xFFCBD5E1) // design-style: fixed-figma-color rarity1
        2 -> Color(0xFF4ADE80) // design-style: fixed-figma-color rarity2
        3 -> Color(0xFF38BDF8) // design-style: fixed-figma-color rarity3
        4 -> Color(0xFFA855F7) // design-style: fixed-figma-color rarity4
        5 -> Color(0xFFFB923C) // design-style: fixed-figma-color rarity5
        6 -> Color(0xFFEF4444) // design-style: fixed-figma-color rarity6
        else -> Color(0xFFFACC15) // design-style: fixed-figma-color rarity7
    }

    fun rarityInk(tier: Int): Color = when (tier) {
        0, 4, 6 -> warmWhite
        else -> darkInk
    }

    fun rarityName(tier: Int): String = when (tier) {
        0 -> "未锻造"
        1 -> "普通"
        2 -> "精良"
        3 -> "卓越"
        4 -> "完美"
        5 -> "传说"
        6 -> "绝世"
        else -> "至尊"
    }
}

/**
 * Complete 16-role explicit ColorScheme built on SpatialUI systemColorScheme baseline.
 * Keeps readable warm-light labels against translucent MR passthrough glass.
 */
@Composable
fun StarportTheme(content: @Composable () -> Unit) {
    val base = systemColorScheme(LocalContext.current)
    val scheme = base.copy(
        fillPrimary = Color(0xFF1F2738),          // design-style: fixed-figma-color design-doc.md fillPrimary
        fillSecondary = Color(0x38FFFFFF),        // design-style: fixed-figma-color design-doc.md fillSecondary
        fillTertiary = Color(0x24FFFFFF),         // design-style: fixed-figma-color design-doc.md fillTertiary
        fillLight = Color(0x18FFFFFF),            // design-style: fixed-figma-color design-doc.md fillLight
        labelPrimaryLight = AppColors.warmWhite,  // design-style: fixed-figma-color design-doc.md labelPrimaryLight
        labelPrimary = AppColors.warmWhite,       // design-style: fixed-figma-color design-doc.md labelPrimary
        labelSecondary = Color(0xDCEAF0FA),       // design-style: fixed-figma-color design-doc.md labelSecondary
        labelTertiary = Color(0xB3CBD6EA),        // design-style: fixed-figma-color design-doc.md labelTertiary
        labelQuaternary = Color(0x889BAAC4),      // design-style: fixed-figma-color design-doc.md labelQuaternary
        lightenHover = Color(0x24FFFFFF),         // design-style: fixed-figma-color design-doc.md lightenHover
        lightenPressed = Color(0x38FFFFFF),       // design-style: fixed-figma-color design-doc.md lightenPressed
        error = AppColors.danger,                 // design-style: fixed-figma-color design-doc.md error
        alert = AppColors.warning,                // design-style: fixed-figma-color design-doc.md alert
        passable = AppColors.success,             // design-style: fixed-figma-color design-doc.md passable
        interaction = AppColors.accentBlue,       // design-style: fixed-figma-color design-doc.md interaction
        dividerLine = Color(0x29FFFFFF),          // design-style: fixed-figma-color design-doc.md dividerLine
    )
    PicoTheme(colorScheme = scheme, content = content)
}
