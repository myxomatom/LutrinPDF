// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.myxomatom.lutrin.core.data.db

import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.driver.AndroidSQLiteDriver
import androidx.sqlite.execSQL
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.common.truth.Truth.assertThat
import io.github.myxomatom.lutrin.core.data.recents.AccessGrant
import java.io.File
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment

/**
 * Migrations of `lutrin.db`, against the schemas exported in `core/data/schemas/` (ADR 0015,
 * 0017): every version is reached from the previous one without losing an entry.
 *
 * The helper opens the database through an [AndroidSQLiteDriver] and a file: its default,
 * name-based driver compares file names with `/` and fails on Windows paths.
 */
@RunWith(AndroidJUnit4::class)
class LutrinDatabaseMigrationTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    /** In the sandbox of the test, removed with it. */
    private val databaseFile: File = instrumentation.targetContext.getDatabasePath("migration-test.db")

    @get:Rule
    val helper = MigrationTestHelper(instrumentation, databaseFile, AndroidSQLiteDriver(), LutrinDatabase::class)

    private fun SQLiteConnection.insertVersion1Entry(documentId: String, thumbnail: String?) {
        val thumbnailFile = thumbnail?.let { "'$it'" } ?: "NULL"
        val drawnAt = thumbnail?.let { "2000" } ?: "NULL"
        execSQL(
            "INSERT INTO recent_documents (document_id, uri, display_name, size_bytes, page_count, " +
                "last_opened_at, last_page, thumbnail_file, thumbnail_drawn_at) VALUES ('$documentId', " +
                "'content://com.example.files/document/$documentId', 'Contrat de location', 2048, 8, 1000, 3, " +
                "$thumbnailFile, $drawnAt)",
        )
    }

    /** Rows of `recent_documents` as (identifier, display name, last page, thumbnail, protected). */
    private fun SQLiteConnection.entries(): List<List<Any?>> = prepare(
        "SELECT document_id, display_name, last_page, thumbnail_file, is_protected FROM recent_documents " +
            "ORDER BY document_id",
    ).use { statement ->
        buildList {
            while (statement.step()) {
                add(
                    listOf(
                        statement.getText(0),
                        statement.getText(1),
                        statement.getInt(2),
                        if (statement.isNull(3)) null else statement.getText(3),
                        statement.getInt(4),
                    ),
                )
            }
        }
    }

    private fun SQLiteConnection.rotations(): List<Int> =
        prepare("SELECT rotation FROM recent_documents ORDER BY document_id").use { statement ->
            buildList { while (statement.step()) add(statement.getInt(0)) }
        }

    private fun SQLiteConnection.accessGrants(): List<Int> =
        prepare("SELECT access_grant FROM recent_documents ORDER BY document_id").use { statement ->
            buildList { while (statement.step()) add(statement.getInt(0)) }
        }

    @Test
    fun `version 2 keeps every entry of version 1, none of them protected`() {
        helper.createDatabase(1).apply {
            insertVersion1Entry("a", thumbnail = "a-2000.png")
            insertVersion1Entry("b", thumbnail = null)
            close()
        }

        val migrated = helper.runMigrationsAndValidate(2)

        assertThat(migrated.entries())
            .containsExactly(
                listOf("a", "Contrat de location", 3, "a-2000.png", 0),
                listOf("b", "Contrat de location", 3, null, 0),
            ).inOrder()
        migrated.close()
    }

    @Test
    fun `version 3 keeps every entry of version 2, none of them turned`() {
        helper.createDatabase(2).apply {
            insertVersion1Entry("a", thumbnail = "a-2000.png")
            execSQL("UPDATE recent_documents SET is_protected = 1 WHERE document_id = 'a'")
            insertVersion1Entry("b", thumbnail = null)
            close()
        }

        val migrated = helper.runMigrationsAndValidate(3)

        assertThat(migrated.entries())
            .containsExactly(
                listOf("a", "Contrat de location", 3, "a-2000.png", 1),
                listOf("b", "Contrat de location", 3, null, 0),
            ).inOrder()
        assertThat(migrated.rotations()).containsExactly(0, 0)
        migrated.close()
    }

    @Test
    fun `version 4 keeps every entry of version 3 with an unknown access`() {
        helper.createDatabase(3).apply {
            insertVersion1Entry("a", thumbnail = "a-2000.png")
            execSQL("UPDATE recent_documents SET rotation = 90, last_page = 5 WHERE document_id = 'a'")
            insertVersion1Entry("b", thumbnail = null)
            close()
        }

        val migrated = helper.runMigrationsAndValidate(4)

        assertThat(migrated.entries())
            .containsExactly(
                listOf("a", "Contrat de location", 5, "a-2000.png", 0),
                listOf("b", "Contrat de location", 3, null, 0),
            ).inOrder()
        assertThat(migrated.rotations()).containsExactly(90, 0).inOrder()
        assertThat(migrated.accessGrants()).containsExactly(0, 0)
        migrated.close()
    }

    @Test
    fun `version 5 keeps every entry of version 4, none of them with a local copy`() {
        helper.createDatabase(4).apply {
            insertVersion1Entry("a", thumbnail = "a-2000.png")
            execSQL(
                "UPDATE recent_documents SET rotation = 90, last_page = 5, access_grant = 2 WHERE document_id = 'a'",
            )
            insertVersion1Entry("b", thumbnail = null)
            execSQL("UPDATE recent_documents SET access_grant = 1 WHERE document_id = 'b'")
            close()
        }

        val migrated = helper.runMigrationsAndValidate(5)

        assertThat(migrated.entries())
            .containsExactly(
                listOf("a", "Contrat de location", 5, "a-2000.png", 0),
                listOf("b", "Contrat de location", 3, null, 0),
            ).inOrder()
        assertThat(migrated.rotations()).containsExactly(90, 0).inOrder()
        assertThat(migrated.accessGrants()).containsExactly(2, 1).inOrder()
        val copies =
            migrated.prepare(
                "SELECT COUNT(*) FROM recent_documents WHERE local_copy_sha256 IS NULL AND local_copy_uri IS NULL " +
                    "AND local_copy_size IS NULL",
            ).use { statement -> statement.step().let { statement.getInt(0) } }
        assertThat(copies).isEqualTo(2)
        migrated.close()
    }

    @Test
    fun `a database of version 1 reaches the current version`() {
        helper.createDatabase(1).apply {
            insertVersion1Entry("a", thumbnail = null)
            close()
        }

        val migrated = helper.runMigrationsAndValidate(LutrinDatabase.VERSION)

        assertThat(migrated.entries()).containsExactly(listOf("a", "Contrat de location", 3, null, 0))
        assertThat(migrated.rotations()).containsExactly(0)
        assertThat(migrated.accessGrants()).containsExactly(0)
        migrated.close()
    }

    @Test
    fun `Room opens a migrated database and reads its entries`() = runTest {
        helper.createDatabase(1).apply {
            insertVersion1Entry("a", thumbnail = null)
            close()
        }
        helper.runMigrationsAndValidate(LutrinDatabase.VERSION).close()

        val database =
            Room
                .databaseBuilder(RuntimeEnvironment.getApplication(), LutrinDatabase::class.java, databaseFile.path)
                .setDriver(AndroidSQLiteDriver())
                .build()
        try {
            val entry = database.recentDocumentDao().findById("a")

            assertThat(entry?.lastPage).isEqualTo(3)
            assertThat(entry?.isProtected).isFalse()
            assertThat(entry?.rotation).isEqualTo(0)
            assertThat(entry?.accessGrant).isEqualTo(AccessGrant.UNKNOWN)
        } finally {
            database.close()
        }
    }

    @Test
    fun `every version up to the current one has its exported schema`() {
        val assets = instrumentation.context.assets
        val exported = assets.list(LutrinDatabase::class.java.name).orEmpty().toSet()

        assertThat(exported).containsExactlyElementsIn((1..LutrinDatabase.VERSION).map { "$it.json" })
    }
}
