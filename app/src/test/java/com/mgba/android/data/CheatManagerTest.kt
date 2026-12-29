package com.mgba.android.data

import android.content.Context
import android.content.ContextWrapper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class CheatManagerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun testContext(): Context {
        val dir = tempFolder.root
        return object : ContextWrapper(null) {
            override fun getFilesDir(): File = dir
        }
    }

    @Test
    fun addToggleDeleteAndPersistCheats() {
        val ctx = testContext()
        val mgr = CheatManager(ctx)
        val rom = "Pokemon (USA) / Special"

        assertTrue(mgr.listCheats(rom).isEmpty())

        val afterAdd = mgr.addCheat(rom, "  Max Gold  ", " 820257BC 423F ", CheatType.GAMESHARK)
        assertEquals(1, afterAdd.size)
        val added = afterAdd.first()
        assertEquals("Max Gold", added.name)
        assertEquals("820257BC 423F", added.code)
        assertEquals(CheatType.GAMESHARK, added.type)
        assertTrue(added.enabled)

        // Fresh instance reads persisted JSON cleanly.
        val reloaded = CheatManager(ctx).listCheats(rom)
        assertEquals(1, reloaded.size)
        assertEquals(added.id, reloaded.first().id)

        val afterToggle = mgr.toggleCheat(rom, added.id, enabled = false)
        assertFalse(afterToggle.first().enabled)

        val afterDelete = mgr.deleteCheat(rom, added.id)
        assertTrue(afterDelete.isEmpty())
        assertTrue(CheatManager(ctx).listCheats(rom).isEmpty())
    }

    @Test
    fun blankCodeIsIgnoredAndBlankNameDefaults() {
        val mgr = CheatManager(testContext())
        assertTrue(mgr.addCheat("test", "Empty", "   ", CheatType.AUTO).isEmpty())

        val entries = mgr.addCheat("test", "   ", "0102-0304", CheatType.GAME_GENIE)
        assertEquals(1, entries.size)
        assertEquals("Cheat", entries.first().name)
        assertEquals(CheatType.GAME_GENIE, entries.first().type)
    }

    @Test
    fun cheatTypeFromNameFallsBackToAuto() {
        assertEquals(CheatType.CODEBREAKER, CheatType.fromName("CODEBREAKER"))
        assertEquals(CheatType.AUTO, CheatType.fromName("UNKNOWN"))
        assertEquals(CheatType.AUTO, CheatType.fromName(null))
    }
}
