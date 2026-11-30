/*
 * Neutralizes tracking, ad and analytics SDKs by replacing the body of their methods with
 * neutral returns. The SDK classes stay in the app, so references to them still resolve,
 * but the SDKs do nothing.
 */

package app.black9cloud.patches.privacy

import app.black9cloud.patches.util.B9C
import app.black9cloud.patches.util.b9cLogger
import app.black9cloud.patches.util.forEachMethodOfClassWithPrefix
import app.black9cloud.patches.util.neutralize
import app.morphe.patcher.patch.patch

@Suppress("unused")
val removeTrackingSdksPatch = patch(
    name = "Remove Tracking SDKs",
    description =
        "Neutralizes known tracking, ad and analytics SDKs (Adjust, AppsFlyer, Firebase Analytics, " +
            "Branch, Segment, Mixpanel, Amplitude, Facebook App Events, ...) by replacing their " +
            "method bodies with neutral returns.",
    default = false,
) {
    execute {
        val neutralized = forEachMethodOfClassWithPrefix(B9C.TRACKER_SDK_PREFIXES) { method ->
            method.neutralize()
        }

        b9cLogger.info("[B9C] Neutralized $neutralized methods of tracking SDK classes")
    }
}
