/*
 * Hardens in-app WebView browsers by neutralizing the WebSettings methods that enable
 * app cache, DOM storage, file access and other privacy weakening features.
 */

package app.black9cloud.patches.privacy

import app.black9cloud.patches.util.B9C
import app.black9cloud.patches.util.b9cLogger
import app.black9cloud.patches.util.neutralize
import app.morphe.patcher.patch.classDefForEach
import app.morphe.patcher.patch.mutableClassDefByOrNull
import app.morphe.patcher.patch.patch

@Suppress("unused")
val webViewPrivacyPatch = patch(
    name = "WebView Privacy Hardening",
    description =
        "Neutralizes the WebSettings calls that enable app cache, DOM storage, file access and " +
            "form data saving in in-app WebView browsers.",
    default = false,
) {
    execute {
        var hardened = 0

        classDefForEach { classDef ->
            if (classDef.type.startsWith("Lapp/black9cloud/")) return@classDefForEach

            val matches = classDef.methods.any { it.name in B9C.WEBVIEW_HARDENING_METHODS }
            if (!matches) return@classDefForEach

            val mutableClass = mutableClassDefByOrNull(classDef.type) ?: return@classDefForEach

            mutableClass.methods.toList().forEach { method ->
                if (method.name !in B9C.WEBVIEW_HARDENING_METHODS) return@forEach

                method.neutralize()
                hardened++
            }
        }

        b9cLogger.info("[B9C] Neutralized $hardened WebView settings calls")
    }
}
