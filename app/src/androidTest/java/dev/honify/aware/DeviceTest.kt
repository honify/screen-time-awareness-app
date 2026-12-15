package dev.honify.aware

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.*
import org.junit.Assert.*
import java.io.ByteArrayOutputStream
import java.util.UUID

class DeviceTest {
    @get:Rule val compose = createComposeRule()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val name = "test-${UUID.randomUUID()}.db"
    private fun open() = Room.databaseBuilder(context, AwareDb::class.java, name).build()
    private fun withDb(block: (AwareDb) -> Unit) {
        val db = open()
        try { block(db) } finally { db.close() }
    }
    @After fun cleanup() { context.deleteDatabase(name) }

    @Test fun dashboardHasOneActionAndDismisses() {
        var dismissed = false
        val snap = Snapshot(Summary(listOf(Ranked(PHONE, HOUR, 1))), Summary(listOf(Ranked(PHONE, DAY, 2))),
            null, Coverage(installed = 1, first = 1, synced = DAY+1, zone = "UTC"), false)
        compose.setContent { AwareTheme { DashboardContent(snap) { dismissed = true } } }
        compose.onNodeWithText("What are you opening your phone for right now?").assertIsDisplayed()
        compose.onAllNodesWithText("Continue").assertCountEquals(1)
        compose.onNodeWithText("Continue").performClick()
        compose.runOnIdle { assertTrue(dismissed) }
    }

    private val history = listOf(Entry(1,"ON"),Entry(10,"UNLOCKED"),Entry(12,"RESUME","app"),
        Entry(42,"OFF"),Entry(60,"BOOT"),Entry(70,"ON"),Entry(72,"UNLOCKED"),Entry(80,"OFF"))

    @Test fun importTwiceAndReopenPreservesOnlyOneCopy() {
        withDb { db ->
            val dao = db.journal()
            repeat(2) { dao.append(history); dao.rebuild(0,100) }
            dao.rebuild(65,100)
        }
        withDb { db ->
            val dao = db.journal()
            assertEquals(8,dao.entries(0).size)
            val summary = Summary(dao.rank(0,100))
            assertEquals(40L,summary.screen)
            assertEquals(2,summary.unlocks)
            assertEquals(1,summary.launches)
            assertEquals(30L,summary.apps.single().duration)
        }
    }

    @Test fun backupRoundTripAndTruncatedBackupRollBack() {
        val bytes = ByteArrayOutputStream()
        withDb { db ->
            val dao = db.journal()
            dao.append(history)
            dao.saveCoverage(Coverage(installed = 81, first = 1, synced = 100, zone = "UTC"))
            dao.archive(listOf(Historical("app", 1, 50, 40, 0)))
            dao.backup(bytes)
        }
        context.deleteDatabase(name)
        withDb { db ->
            val data = bytes.toByteArray()
            assertTrue(runCatching { db.restore(data.copyOf(data.size - 6).inputStream()) }.isFailure)
            assertTrue(db.journal().history().isEmpty())
            repeat(2) { db.restore(data.inputStream()) }
            assertEquals(history,db.journal().entries(0))
            assertEquals(1,db.journal().history().size)
            assertEquals(40L,Summary(db.journal().rank(0,100)).screen)
        }
    }
}
