// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.myxomatom.lutrin.core.data.recents

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Row of the `recent_documents` table: one recent document (F11) and its reading position (F12),
 * schema version 5 (ADR 0015, 0017, 0032, 0033).
 *
 * @property documentId identifier derived from [uri] (`documentIdFor`), primary key.
 * @property uri the `content://` URI the document was opened from; unique.
 * @property displayName name shown in the library.
 * @property sizeBytes file size given by the provider, or `null`.
 * @property pageCount number of pages at the last opening.
 * @property lastOpenedAt date of the last successful opening, in milliseconds since the epoch.
 * @property lastPage zero-based page the user was on.
 * @property thumbnailFile name of the thumbnail file in the thumbnail directory, or `null` when
 *   none was drawn yet.
 * @property thumbnailDrawnAt when the thumbnail was drawn, in milliseconds since the epoch, or
 *   `null`; a thumbnail older than [lastOpenedAt] is drawn again.
 * @property isProtected whether the document needed a user password at its last opening (F10,
 *   ADR 0017): it never gets a thumbnail. Added by schema version 2; `false` for the entries of
 *   version 1, which could not hold a protected document.
 * @property rotation rotation of the display chosen for the document, in degrees clockwise (0,
 *   90, 180 or 270; F27, ADR 0032); 0 for the entries of version 2 and older.
 * @property accessGrant how the read access to the document was obtained when it was last opened
 *   (ADR 0015 amended): [AccessGrant.UNKNOWN] for the entries of version 3 and older, until the
 *   library has checked them.
 * @property localCopySha256 SHA-256 of the content of the local copy, in lowercase hexadecimal, or
 *   `null` when the entry has no copy (ADR 0033). Entries with the same digest share one copy: it
 *   is deleted only when the last of them leaves the list. Added by schema version 5.
 * @property localCopyUri URI the local copy is read from: a `content://` URI of the app's own
 *   provider for the private storage, or a document of the folder chosen by the user; `null`
 *   without a copy.
 * @property localCopySize size of the local copy in bytes, or `null` without a copy.
 */
@Entity(
    tableName = "recent_documents",
    indices = [
        Index(value = ["uri"], unique = true),
        Index(value = ["last_opened_at"]),
        Index(value = ["local_copy_sha256"]),
    ],
)
internal data class RecentDocumentEntity(
    @PrimaryKey
    @ColumnInfo(name = "document_id")
    val documentId: String,
    @ColumnInfo(name = "uri")
    val uri: String,
    @ColumnInfo(name = "display_name")
    val displayName: String,
    @ColumnInfo(name = "size_bytes")
    val sizeBytes: Long?,
    @ColumnInfo(name = "page_count")
    val pageCount: Int,
    @ColumnInfo(name = "last_opened_at")
    val lastOpenedAt: Long,
    @ColumnInfo(name = "last_page")
    val lastPage: Int,
    @ColumnInfo(name = "thumbnail_file")
    val thumbnailFile: String?,
    @ColumnInfo(name = "thumbnail_drawn_at")
    val thumbnailDrawnAt: Long?,
    @ColumnInfo(name = "is_protected", defaultValue = "0")
    val isProtected: Boolean = false,
    @ColumnInfo(name = "rotation", defaultValue = "0")
    val rotation: Int = 0,
    @ColumnInfo(name = "access_grant", defaultValue = "0")
    val accessGrant: AccessGrant = AccessGrant.UNKNOWN,
    @ColumnInfo(name = "local_copy_sha256")
    val localCopySha256: String? = null,
    @ColumnInfo(name = "local_copy_uri")
    val localCopyUri: String? = null,
    @ColumnInfo(name = "local_copy_size")
    val localCopySize: Long? = null,
)
