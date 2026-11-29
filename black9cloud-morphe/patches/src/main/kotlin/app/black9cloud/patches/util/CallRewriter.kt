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

/**
 * Replaces every `new` of a class by a `new` of its replacement, and the constructor call that
 * follows, so the app gets an instance of a subclass of the class it asked for.
 *
 * Only constructors whose parameters are one of [parameterTypes] are replaced, so a constructor
 * the replacement class does not have keeps working as it did.
 *
 * @param type The class the app constructs, in dex form, such as `Ljava/io/FileOutputStream;`.
 * @param replacement The subclass to construct instead, in dex form, such as
 * `Lapp/black9cloud/extension/B9CFileOutputStream;`. It must declare every constructor that is
 * replaced, with the same parameters.
 * @param parameterTypes The constructor parameters that are replaced, each in dex form, such as
 * `setOf(listOf("Ljava/io/File;"), listOf("Ljava/io/File;", "Z"))`.
 * @return The number of constructions that were replaced.
 */
internal fun replaceConstructorCalls(
    type: String,
    replacement: String,
    parameterTypes: Set<List<String>>,
): Int {
    val classTypes = mutableListOf<String>()

    classDefForEach { classDef ->
        if (classDef.type.startsWith("Lapp/black9cloud/")) return@classDefForEach

        val constructs = classDef.methods.any { method ->
            method.implementation?.instructions?.any { it.isNewInstanceOf(type) } == true
        }

        if (constructs) {
            classTypes += classDef.type
        }
    }

    var replaced = 0

    for (classType in classTypes) {
        val mutableClass = mutableClassDefByOrNull(classType) ?: continue

        for (method in mutableClass.methods.toList()) {
            val instructions = method.implementation?.instructions?.toList() ?: continue

            // The register a new instance is in, and the index of the instruction that created it.
            val pending = HashMap<Int, Int>()

            for (index in instructions.indices) {
                val instruction = instructions[index]

                if (instruction.isNewInstanceOf(type)) {
                    val register = instruction.registersUsed.firstOrNull() ?: continue
                    pending[register] = index
                    continue
                }

                if (instruction.opcode !in directInvokeOpcodes) continue

                val reference = (instruction as? ReferenceInstruction)?.reference as? MethodReference
                    ?: continue
                if (reference.name != "<init>" || reference.definingClass.toString() != type) continue

                val types = reference.parameterTypes.map { it.toString() }
                if (types !in parameterTypes) continue

                val registers = instruction.registersUsed
                if (registers.isEmpty()) continue

                val instance = registers.first()
                val newIndex = pending.remove(instance) ?: continue

                method.replaceInstruction(newIndex, "new-instance v$instance, $replacement")
                method.replaceInstruction(
                    index,
                    invokeSmali(
                        instruction,
                        registers,
                        "$replacement-><init>(${types.joinToString("")})V",
                        "invoke-direct",
                    ),
                )
                replaced++
            }
        }
    }

    return replaced
}

/**
 * Replaces every static call of a method by a static call of another class with the same
 * parameters, such as `Files.newOutputStream` by the stream of the extension.
 *
 * @param ownerType The class that declares the method, in dex form, such as
 * `Ljava/nio/file/Files;`.
 * @param methodName The name of the method, such as `newOutputStream`.
 * @param parameterTypes The parameters of the method in dex form, such as
 * `listOf("Ljava/nio/file/Path;", "[Ljava/nio/file/OpenOption;")`.
 * @param replacement The static method to call instead, which takes the same registers.
 * @return The number of calls that were replaced.
 */
internal fun replaceStaticCalls(
    ownerType: String,
    methodName: String,
    parameterTypes: List<String>,
    replacement: String,
): Int {
    val classTypes = mutableListOf<String>()

    classDefForEach { classDef ->
        if (classDef.type.startsWith("Lapp/black9cloud/")) return@classDefForEach

        val hasCall = classDef.methods.any { method ->
            method.implementation?.instructions?.any { instruction ->
                instruction.isStaticCallTo(ownerType, methodName, parameterTypes)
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
                if (!instruction.isStaticCallTo(ownerType, methodName, parameterTypes)) continue

                method.replaceInstruction(
                    index,
                    invokeSmali(instruction, instruction.registersUsed, replacement, "invoke-static"),
                )
                replaced++
            }
        }
    }

    return replaced
}

/** The opcodes a constructor call uses. */
private val directInvokeOpcodes = setOf(
    Opcode.INVOKE_DIRECT,
    Opcode.INVOKE_DIRECT_RANGE,
)

/** The opcodes a static call uses. */
private val staticInvokeOpcodes = setOf(
    Opcode.INVOKE_STATIC,
    Opcode.INVOKE_STATIC_RANGE,
)

/**
 * @param opcodeName The kind of call, such as `invoke-direct` or `invoke-static`.
 * @return The smali of an invocation of [reference] on the registers of [instruction], in the
 *         range form when the replaced call was in the range form, because its registers may be
 *         above v15 then.
 */
private fun invokeSmali(
    instruction: Instruction,
    registers: List<Int>,
    reference: String,
    opcodeName: String,
): String {
    if (instruction.opcode.name.endsWith("_RANGE")) {
        val start = registers.first()
        val end = start + registers.size - 1
        return "$opcodeName/range {v$start .. v$end}, $reference"
    }

    if (registers.isEmpty()) {
        return "$opcodeName {}, $reference"
    }

    val list = registers.joinToString(", ") { register -> "v$register" }
    return "$opcodeName {$list}, $reference"
}

/** @return True if this instruction creates an instance of [type]. */
private fun Instruction.isNewInstanceOf(type: String): Boolean {
    if (opcode != Opcode.NEW_INSTANCE) return false
    val reference = (this as? ReferenceInstruction)?.reference ?: return false
    return reference.toString() == type
}

private fun Instruction.isStaticCallTo(
    ownerType: String,
    methodName: String,
    parameterTypes: List<String>,
): Boolean {
    if (opcode !in staticInvokeOpcodes) return false

    val reference = (this as? ReferenceInstruction)?.reference as? MethodReference ?: return false
    if (reference.name != methodName) return false
    if (reference.definingClass.toString() != ownerType) return false

    val types = reference.parameterTypes
    if (types.size != parameterTypes.size) return false

    for (i in parameterTypes.indices) {
        if (types[i].toString() != parameterTypes[i]) return false
    }

    return true
}
