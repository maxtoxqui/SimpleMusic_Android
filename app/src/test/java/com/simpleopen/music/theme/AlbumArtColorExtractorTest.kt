package com.simpleopen.music.theme

import androidx.compose.ui.graphics.Color
import com.simpleopen.music.simpleopen.theme.AlbumArtColorExtractor
import com.simpleopen.music.simpleopen.theme.AmoledBlack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class AlbumArtColorExtractorTest {

    @Test
    fun buildColorSchemeFromSeed_adaptsAccentsAndPreservesPureAmoledBlack() {
        val warmSeed = Color(0xFFD94A38)
        val coolSeed = Color(0xFF1F8A9C)

        val lightWarm = AlbumArtColorExtractor.buildColorSchemeFromSeed(warmSeed, useDark = false, isAmoled = false)
        val lightCool = AlbumArtColorExtractor.buildColorSchemeFromSeed(coolSeed, useDark = false, isAmoled = false)
        assertNotEquals(lightWarm.primary, lightCool.primary)
        assertEquals(Color.White, lightWarm.onPrimary)

        val darkWarm = AlbumArtColorExtractor.buildColorSchemeFromSeed(warmSeed, useDark = true, isAmoled = false)
        assertNotEquals(lightWarm.background, darkWarm.background)
        assertNotEquals(AmoledBlack, darkWarm.background)

        val amoledWarm = AlbumArtColorExtractor.buildColorSchemeFromSeed(warmSeed, useDark = true, isAmoled = true)
        assertEquals(AmoledBlack, amoledWarm.background)
        assertEquals(AmoledBlack, amoledWarm.surface)
        assertEquals(AmoledBlack, amoledWarm.surfaceContainerLowest)
        assertNotEquals(lightWarm.primary, amoledWarm.primary)
    }
}
