/*
 * Disables crash reporting and debug log SDKs by replacing the body of their methods with
 * neutral returns, so no crash report or log queue is written or sent.
 */

package app.black9cloud.patches.privacy

import app.black9cloud.patches.util.B9C
import app.black9cloud.patches.util.b9cLogger
import app.black9cloud.patches.util.forEachMethodOfClassWithPrefix
import app.black9cloud.patches.util.neutralize
import app.morphe.patcher.patch.patch

@Suppress("unused")
val disableCrashLogsPatch = patch(
    name = "Disable Crash Reports & Debug Logs",
    description =
        "Neutralizes crash reporting SDKs (Crashlytics, Bugsnag, New Relic, Sentry, App Center), " +
            "so no crash report or debug log is written or uploaded.",
    default = false,
) {
    execute {
        val neutralized = forEachMethodOfClassWithPrefix(B9C.CRASH_SDK_PREFIXES) { method ->
            method.neutralize()
        }

        b9cLogger.info("[B9C] Neutralized $neutralized crash reporting methods")
    }
}
