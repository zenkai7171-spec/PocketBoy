package com.mgba.android.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RomLibraryPlatformTest {

    @Test
    fun detectsSupportedExtensions() {
        assertEquals(RomPlatform.GBA, RomLibrary.detectPlatformByExtension("emerald.gba"))
        assertEquals(RomPlatform.GBA, RomLibrary.detectPlatformByExtension("homebrew.agb"))
        assertEquals(RomPlatform.GBC, RomLibrary.detectPlatformByExtension("crystal.gbc"))
        assertEquals(RomPlatform.GBC, RomLibrary.detectPlatformByExtension("demo.cgb"))
        assertEquals(RomPlatform.GB, RomLibrary.detectPlatformByExtension("tetris.gb"))
        assertEquals(RomPlatform.GB, RomLibrary.detectPlatformByExtension("classic.dmg"))
    }

    @Test
    fun rejectsUnsupportedExtensions() {
        assertNull(RomLibrary.detectPlatformByExtension("game.zip"))
        assertNull(RomLibrary.detectPlatformByExtension("game.ips"))
        assertNull(RomLibrary.detectPlatformByExtension("game.sav"))
        assertNull(RomLibrary.detectPlatformByExtension("readme.txt"))
    }
}
