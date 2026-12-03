// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.myxomatom.lutrin.core.testing

import io.github.myxomatom.lutrin.core.domain.localcopy.LocalCopyFolders
import java.util.concurrent.CopyOnWriteArrayList

/**
 * In-memory [LocalCopyFolders] for tests (ADR 0033): a folder is usable while it is in [usable],
 * and named after the last segment of its URI.
 */
class FakeLocalCopyFolders : LocalCopyFolders {
    /** Folders whose permission is persisted. */
    val persisted: MutableSet<String> = mutableSetOf()

    /** Folders that still exist and are granted: what [isUsable] answers. */
    val usable: MutableSet<String> = mutableSetOf()

    /** Every folder given back, in order. */
    val released: MutableList<String> = CopyOnWriteArrayList()

    /** Whether [take] succeeds. */
    var persistable: Boolean = true

    /** Persists the folder in memory when [persistable], and makes it usable. */
    override suspend fun take(folder: String): Boolean = persistable.also {
        if (it) {
            persisted += folder
            usable += folder
        }
    }

    /** Records the folder in [released]. */
    override suspend fun release(folder: String) {
        released += folder
        persisted -= folder
    }

    /** Whether [folder] is in [usable]. */
    override suspend fun isUsable(folder: String): Boolean = folder in usable

    /** The last segment of [folder]. */
    override suspend fun name(folder: String): String? = folder.substringAfterLast('/').ifEmpty { null }
}
