package com.starport.defense.mr

import com.starport.defense.mr.domain.catalog.StarportCatalog
import com.starport.defense.mr.domain.model.CosmeticCategory
import com.starport.defense.mr.scene.SkillGlyph
import java.io.File
import java.io.DataInputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SkillArtTest {
    @Test
    fun everySkillHasDistinctTransparentArtwork() {
        val glyphs = SkillGlyph.entries
        assertEquals(StarportCatalog.skillMap.keys, glyphs.map { it.id }.toSet())
        assertEquals(glyphs.size, glyphs.distinctBy { it.texture }.size)
        for (glyph in glyphs) {
            // Android unit tests use the platform boot classpath. Inspect PNG
            // IHDR directly so the check needs neither BitmapFactory nor AWT.
            val asset = File("src/main/assets", glyph.texture)
            DataInputStream(asset.inputStream().buffered()).use { png ->
                assertEquals(glyph.id, 0x89504E47.toInt(), png.readInt())
                assertEquals(glyph.id, 0x0D0A1A0A, png.readInt())
                assertEquals(glyph.id, 13, png.readInt())
                assertEquals(glyph.id, 0x49484452, png.readInt())
                assertEquals(glyph.id, 256, png.readInt())
                assertEquals(glyph.id, 256, png.readInt())
                assertEquals(glyph.id, 8, png.readUnsignedByte())
                assertEquals(glyph.id, 6, png.readUnsignedByte()) // RGBA
            }
        }
    }

    @Test
    fun eachCommanderAndCoreResolvesToASealAndModel() {
        val glyphIds = SkillGlyph.entries.map { it.id }.toSet()
        val items = StarportCatalog.cosmetics.filter {
            it.category == CosmeticCategory.CORE || it.category == CosmeticCategory.COMMANDER
        }
        for (item in items) {
            assertTrue(item.id, item.coreSkillId in glyphIds)
            assertTrue(item.id, File("src/main/assets/models", "${item.modelId}.glb").isFile)
        }
    }
}
