/*
 * Neutralizes device and hardware identifier getters (Android ID, IMEI, advertising ID,
 * serial number, MAC address), so apps cannot fingerprint the device with them.
 */

package app.black9cloud.patches.privacy

import app.black9cloud.patches.util.B9C
import app.black9cloud.patches.util.b9cLogger
import app.black9cloud.patches.util.neutralize
import app.morphe.patcher.patch.classDefForEach
import app.morphe.patcher.patch.mutableClassDefByOrNull
import app.morphe.patcher.patch.patch
import com.android.tools.smali.dexlib2.iface.Method

@Suppress("unused")
val telemetryNeutralizerPatch = patch(
    name = "Neutralize Device Identifiers",
    description =
        "Returns neutral values for Android ID, IMEI, advertising ID, serial number, MAC address " +
            "and other hardware identifier getters.",
    default = false,
) {
    execute {
        var neutralized = 0

        classDefForEach { classDef ->
            // The methods of the extension are not device identifier getters.
            if (classDef.type.startsWith("Lapp/black9cloud/")) return@classDefForEach

            val matches = classDef.methods.any { it.isDeviceIdGetter() }
            if (!matches) return@classDefForEach

            val mutableClass = mutableClassDefByOrNull(classDef.type) ?: return@classDefForEach

            mutableClass.methods.toList().forEach { method ->
                if (!method.isDeviceIdGetter()) return@forEach

                method.neutralize()
                neutralized++
            }
        }

        b9cLogger.info("[B9C] Neutralized $neutralized device identifier getters")
    }
}

private fun Method.isDeviceIdGetter(): Boolean {
    if (name !in B9C.DEVICE_ID_GETTERS) return false
    if (parameterTypes.isNotEmpty()) return false

    return when (returnType.toString()) {
        "Ljava/lang/String;", "Ljava/lang/CharSequence;", "J", "I", "Ljava/util/UUID;" -> true
        else -> false
    }
}
