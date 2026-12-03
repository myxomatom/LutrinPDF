// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.myxomatom.lutrin.core.data.db

import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import io.github.myxomatom.lutrin.core.data.recents.AccessGrantConverter
import io.github.myxomatom.lutrin.core.data.recents.RecentDocumentDao
import io.github.myxomatom.lutrin.core.data.recents.RecentDocumentEntity

/**
 * The app's Room database (`SPEC.md` §4.1), in its private storage. Each schema version is
 * exported to `core/data/schemas/` and committed; a new version comes with its migration and a
 * migration test, never with a destructive fallback that would lose the user's recents.
 *
 * Versions:
 * - 1: `recent_documents` (ADR 0015);
 * - 2: column `is_protected`, `false` for the existing entries (ADR 0017). The automatic migration
 *   only adds the column with its default value: no data is lost;
 * - 3: column `rotation`, 0 (not turned) for the existing entries (F27, ADR 0032), by the same kind
 *   of automatic migration;
 * - 4: column `access_grant`, 0 (unknown) for the existing entries: the library tells which of them
 *   are temporary with the permissions the system lists (ADR 0015 amended), by the same kind of
 *   automatic migration;
 * - 5: columns `local_copy_sha256`, `local_copy_uri` and `local_copy_size`, `NULL` (no copy) for the
 *   existing entries, and an index on the digest (ADR 0033), by the same kind of automatic
 *   migration. The new kind of access of a copied entry (code 3) needs no migration.
 */
@Database(
    entities = [RecentDocumentEntity::class],
    version = LutrinDatabase.VERSION,
    exportSchema = true,
    autoMigrations = [
        AutoMigration(from = 1, to = 2),
        AutoMigration(from = 2, to = 3),
        AutoMigration(from = 3, to = 4),
        AutoMigration(from = 4, to = 5),
    ],
)
@TypeConverters(AccessGrantConverter::class)
internal abstract class LutrinDatabase : RoomDatabase() {
    /** Recent documents and reading positions (ADR 0015). */
    abstract fun recentDocumentDao(): RecentDocumentDao

    /** File name of the database. */
    companion object {
        /** Name of the database file, in the app's `databases/` directory. */
        const val NAME: String = "lutrin.db"

        /** Current schema version; the exported schemas and the migration test follow it. */
        const val VERSION: Int = 5
    }
}
