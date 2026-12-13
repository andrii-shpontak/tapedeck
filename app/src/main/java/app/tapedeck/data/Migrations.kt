package app.tapedeck.data

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

object MigrationSql {
    // Rows queued before the format choice existed were all converted to MP3 (or M4A for video audio-only).
    val V1_TO_V2: List<String> = listOf(
        "ALTER TABLE downloads ADD COLUMN audioFormat TEXT",
        "ALTER TABLE downloads ADD COLUMN stage TEXT",
        "UPDATE downloads SET audioFormat = 'MP3' WHERE kind IN ('BOOK_PART', 'MUSIC') OR videoFormat = 'MP3'",
        "UPDATE downloads SET audioFormat = 'M4A' WHERE videoFormat = 'M4A'",
    )
}

val MIGRATION_1_2: Migration = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        MigrationSql.V1_TO_V2.forEach(db::execSQL)
    }
}
