// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.myxomatom.lutrin.core.data.recents

import android.content.Context
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject

/**
 * [PrivateCopyUris] of the app's `FileProvider` declared in the manifest of `core:data` (authority
 * `<application id>.localcopies`, root `local_copies` in `res/xml/local_copy_paths.xml`). The
 * provider is not exported: only this app reads the copies, and another app only through a grant
 * that the app gives, when the user shares the document (ADR 0027, 0033).
 *
 * @param context the application context, whose package names the authority.
 * @param directories where the copies are.
 */
internal class FileProviderCopyUris @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val directories: LocalCopyDirectories,
) : PrivateCopyUris {
    private val authority get() = context.packageName + AUTHORITY_SUFFIX

    override fun uriFor(file: File): String = FileProvider.getUriForFile(context, authority, file).toString()

    override fun fileFor(uri: String): File? = privateCopyFile(uri, authority, directories.copies)

    /** Names shared with the manifest and `res/xml/local_copy_paths.xml`. */
    companion object {
        /** Added to the application id to make the authority of the provider. */
        const val AUTHORITY_SUFFIX: String = ".localcopies"

        /** First segment of the path of every URI of a copy (`name` of `<files-path>`). */
        const val ROOT_NAME: String = "local_copies"
    }
}

/**
 * The file under [copies] that [uri] designates when it is a URI of the provider of [authority],
 * or `null`. A path that would leave [copies] (`..`) designates nothing.
 */
internal fun privateCopyFile(uri: String, authority: String, copies: File): File? {
    val parsed = uri.toUri()
    val segments = parsed.pathSegments
    val ours =
        parsed.scheme == "content" &&
            parsed.authority == authority &&
            segments.size > 1 &&
            segments.first() == FileProviderCopyUris.ROOT_NAME
    return File(copies, segments.drop(1).joinToString(File.separator))
        .takeIf { ours && it.canonicalPath.startsWith(copies.canonicalPath + File.separator) }
}
