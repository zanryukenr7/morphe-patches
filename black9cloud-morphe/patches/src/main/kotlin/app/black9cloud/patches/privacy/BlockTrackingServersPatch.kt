/*
 * Rewrites the tracking and telemetry hostnames an app connects to a loopback address,
 * so the requests fail instead of reporting the user.
 */

package app.black9cloud.patches.privacy

import app.black9cloud.patches.util.B9C
import app.black9cloud.patches.util.b9cLogger
import app.morphe.patcher.StringComparisonType
import app.morphe.patcher.patch.patch
import app.morphe.patcher.patch.replaceStrings
import app.morphe.patcher.string

@Suppress("unused")
val blockTrackingServersPatch = patch(
    name = "Block Tracking Servers",
    description =
        "Rewrites the hostnames of known tracking and telemetry servers to 127.0.0.1, " +
            "so the requests of the app to them fail.",
    default = false,
) {
    execute {
        val replacements = B9C.TRACKER_DOMAINS.map { domain ->
            string(domain, StringComparisonType.CONTAINS) to "127.0.0.1"
        }

        val replaced = replaceStrings(replacements)

        b9cLogger.info("[B9C] Rewrote $replaced tracking server references to 127.0.0.1")
    }
}
