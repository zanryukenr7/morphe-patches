/*
 * Replaces calls of a method of the app with calls of a static method of the extension, so the
 * app uses the extension without its code knowing.
 *
 * The registers of the call stay the same, so the replacement has the same size as the call it
 * replaces and the instruction offsets of the method stay valid.
 */

package app.black9cloud.patches.util

import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.classDefByOrNull
import app.morphe.patcher.patch.classDefForEach
import app.morphe.patcher.patch.mutableClassDefByOrNull
import app.morphe.patcher.util.registersUsed
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

/** The opcodes a call of a method declared by a class uses. */
private val invokeOpcodes = setOf(
    Opcode.INVOKE_VIRTUAL,
    Opcode.INVOKE_VIRTUAL_RANGE,
    Opcode.INVOKE_INTERFACE,
    Opcode.INVOKE_INTERFACE_RANGE,
)

private val rangeOpcodes = setOf(
    Opcode.INVOKE_VIRTUAL_RANGE,
    Opcode.INVOKE_INTERFACE_RANGE,
)

/** Framework classes the app cannot have in its code, that are Contexts. */
private val frameworkContexts = setOf(
    "Landroid/content/Context;",
    "Landroid/content/ContextWrapper;",
    "Landroid/content/ContextThemeWrapper;",
    "Landroid/view/ContextThemeWrapper;",
    "Landroid/app/Application;",
    "Landroid/app/Activity;",
    "Landroid/app/Service;",
    "Landroid/app/IntentService;",
    "Landroid/app/BackupAgent;",
    "Landroid/app/MutableContextWrapper;",
    "Landroid/test/mock/MockContext;",
)

/** Whether a class is a subclass of another, by the type of the subclass. */
private val subclassCache = HashMap<String, Boolean>()

/**
 * Replaces every call of the method named [methodName] with the parameters [parameterTypes],
 * called on a [receiverType] or a subclass of it, by an `invoke-static` of [replacement] passing
 * the same registers.
 *
 * The receiver of the replaced call becomes the first argument of the static call, so
 * [replacement] must declare [receiverType] (or a superclass of it) as its first parameter.
 *
 * Calls in the classes of this bundle are left alone, and so are calls of methods that only
 * share the name but take other parameters or are declared by unrelated classes.
 *
 * @param methodName The name of the method to replace, such as `getSharedPreferences`.
 * @param parameterTypes The parameter types of the method in dex form, such as
 * `listOf("Ljava/lang/String;", "I")`.
 * @param receiverType The class that declares the method in dex form, such as
 * `Landroid/content/Context;`. Only calls on it or on a subclass of it are replaced.
 * @param replacement The static method to call instead, such as
 * `Lapp/black9cloud/extension/B9CCrypto;->wrap(Landroid/content/Context;Ljava/lang/String;I)Landroid/content/SharedPreferences;`.
 * @return The number of calls that were replaced.
 */
internal fun replaceCalls(
    methodName: String,
    parameterTypes: List<String>,
    receiverType: String,
    replacement: String,
): Int {
    // Only the classes that contain a matching call are made mutable, because a mutable class
    // costs memory for the whole patching run.
    val classTypes = mutableListOf<String>()

    classDefForEach { classDef ->
        if (classDef.type.startsWith("Lapp/black9cloud/")) return@classDefForEach

        val hasCall = classDef.methods.any { method ->
            method.implementation?.instructions?.any { instruction ->
                instruction.isCallTo(methodName, parameterTypes, receiverType)
            } == true
        }

        if (hasCall) {
            classTypes += classDef.type
        }
    }

    var replaced = 0

    for (classType in classTypes) {
        val mutableClass = mutableClassDefByOrNull(classType) ?: continue

        for (method in mutableClass.methods.toList()) {
            val instructions = method.implementation?.instructions?.toList() ?: continue

            for (index in instructions.indices) {
                val instruction = instructions[index]
                if (!instruction.isCallTo(methodName, parameterTypes, receiverType)) continue

                val registers = instruction.registersUsed
                if (registers.isEmpty()) continue

                val invoke = if (instruction.opcode in rangeOpcodes) {
                    // The registers of a range call are consecutive and may be above v15,
                    // which only the range form can encode.
                    val start = registers.first()
                    val end = start + registers.size - 1
                    "invoke-static/range {v$start .. v$end}, $replacement"
                } else {
                    val list = registers.joinToString(", ") { register -> "v$register" }
                    "invoke-static {$list}, $replacement"
                }

                method.replaceInstruction(index, invoke)
                replaced++
            }
        }
    }

    return replaced
}

private fun Instruction.isCallTo(
    methodName: String,
    parameterTypes: List<String>,
    receiverType: String,
): Boolean {
    if (opcode !in invokeOpcodes) return false

    val reference = (this as? ReferenceInstruction)?.reference as? MethodReference ?: return false
    if (reference.name != methodName) return false

    // The call names the static type of its receiver, such as an Activity for a Context method.
    if (!isSubclassOf(reference.definingClass.toString(), receiverType)) return false

    val types = reference.parameterTypes
    if (types.size != parameterTypes.size) return false

    for (i in parameterTypes.indices) {
        if (types[i].toString() != parameterTypes[i]) return false
    }

    return true
}

/**
 * @return True if [type] is [superclass] or a subclass of it. Classes that are not in the app
 *         are framework classes; whether they are Contexts is known from a list.
 */
private fun isSubclassOf(type: String, superclass: String): Boolean {
    if (type == superclass) return true

    subclassCache[type]?.let { return it }

    var result = false
    var current: String? = type
    var depth = 0

    while (current != null && current != "Ljava/lang/Object;" && depth++ < 64) {
        if (current == superclass) {
            result = true
            break
        }

        val classDef = classDefByOrNull(current)
        if (classDef == null) {
            // Not in the app: a framework class, whose place under Context is known.
            result = superclass == "Landroid/content/Context;" && current in frameworkContexts
            break
        }

        current = classDef.superclass
    }

    subclassCache[type] = result
    return result
}
