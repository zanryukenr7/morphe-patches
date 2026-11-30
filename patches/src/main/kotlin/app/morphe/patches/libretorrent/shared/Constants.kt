/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-patches
 *
 * File-Specific License Notice (GPLv3 Section 7 Terms)
 *
 * This file is part of the Morphe project and is licensed under
 * the GNU General Public License version 3 (GPLv3), with the Additional
 * Terms under Section 7 described in the LICENSE file.
 *
 * https://www.gnu.org/licenses/gpl-3.0.html
 *
 * Section 7b: Notice Preservation
 * -------------------------------
 * This entire comment block must be preserved in all copies,
 * distributions, and derivative works of this file, in both
 * original and modified source forms.
 *
 * Portions of this software are provided "AS IS" by the Morphe software project.
 * Any express or implied warranties, including the implied warranties of
 * merchantability and fitness for a particular purpose, are disclaimed.
 */

package app.morphe.patches.libretorrent.shared

import app.morphe.patcher.patch.ApkFileType
import app.morphe.patcher.patch.AppTarget
import app.morphe.patcher.patch.Compatibility

internal object Constants {
    val COMPATIBILITY_LIBRETORRENT = Compatibility(
        name = "LibreTorrent",
        packageName = "org.proninyaroslav.libretorrent",
        apkFileType = ApkFileType.APK_REQUIRED,
        appIconColor = 0x2196F3,
        signatures = setOf(
            // GitHub release APK, LibreTorrent 4.1.1 universal.
            "b088d472a98018645cdeef8e93338d58b3f23892187fdf63f73958381e27e583"
        ),
        targets = listOf(
            AppTarget(
                version = "4.1.1",
                minSdk = 24,
            )
        )
    )
}
