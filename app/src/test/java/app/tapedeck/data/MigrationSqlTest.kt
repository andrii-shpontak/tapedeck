package app.tapedeck.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MigrationSqlTest {
    @Test
    fun addsBothColumnsBeforeBackfilling() {
        val sql = MigrationSql.V1_TO_V2
        val addAudio = sql.indexOfFirst { it == "ALTER TABLE downloads ADD COLUMN audioFormat TEXT" }
        val addStage = sql.indexOfFirst { it == "ALTER TABLE downloads ADD COLUMN stage TEXT" }
        val firstUpdate = sql.indexOfFirst { it.startsWith("UPDATE") }
        assertTrue(addAudio >= 0 && addStage >= 0)
        assertTrue(firstUpdate > addAudio && firstUpdate > addStage)
    }

    @Test
    fun existingAudioRowsKeepTheFormatTheyWereConvertedTo() {
        val updates = MigrationSql.V1_TO_V2.filter { it.startsWith("UPDATE") }
        assertEquals(2, updates.size)
        assertTrue(updates[0].contains("'MP3'") && updates[0].contains("BOOK_PART") && updates[0].contains("MUSIC"))
        assertTrue(updates[1].contains("'M4A'") && updates[1].contains("videoFormat = 'M4A'"))
    }

    @Test
    fun migrationNeverDropsData() {
        assertTrue(MigrationSql.V1_TO_V2.none { it.contains("DROP", ignoreCase = true) || it.startsWith("DELETE") })
    }

    @Test
    fun videoFormatMapsToAudioFormat() {
        assertEquals(null, VideoFormat.MP4.audioFormat)
        assertEquals(null, VideoFormat.WEBM.audioFormat)
        assertEquals(AudioFormat.MP3, VideoFormat.MP3.audioFormat)
        assertEquals(AudioFormat.M4A, VideoFormat.M4A.audioFormat)
    }
}
