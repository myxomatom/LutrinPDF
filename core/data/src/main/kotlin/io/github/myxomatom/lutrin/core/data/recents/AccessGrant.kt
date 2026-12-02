// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.myxomatom.lutrin.core.data.recents

import androidx.room.TypeConverter

/**
 * How this app was allowed to read the document of a recent entry, as seen when the entry was last
 * recorded (schema version 4, ADR 0015 amended). Stored as [code], so the codes are never changed
 * or reused.
 *
 * @property code the value of the `access_grant` column.
 */
internal enum class AccessGrant(val code: Int) {
    /**
     * Not recorded: the entry comes from a schema older than version 4. The library decides with
     * the permissions the system lists, then stores the answer.
     */
    UNKNOWN(0),

    /** The read permission is persisted (system picker): it survives the end of the process. */
    PERSISTENT(1),

    /**
     * Temporary grant of « Ouvrir avec » or « Partager »: it lasts as long as the system keeps it
     * for the receiving task, and the entry is removed from the list once it is gone.
     */
    TEMPORARY(2),
}

/** Room's conversion of [AccessGrant] to the `access_grant` column. */
internal class AccessGrantConverter {
    /** @return the code stored for [grant]. */
    @TypeConverter
    fun toCode(grant: AccessGrant): Int = grant.code

    /** @return the grant stored as [code]; an unknown code reads as [AccessGrant.UNKNOWN]. */
    @TypeConverter
    fun fromCode(code: Int): AccessGrant = AccessGrant.entries.firstOrNull { it.code == code } ?: AccessGrant.UNKNOWN
}
