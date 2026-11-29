/*
 * Access to the files this bundle ships inside the patches file, such as the emblem image
 * and the default configuration of the runtime code.
 */

package app.black9cloud.patches.util

import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.resourceFile
import java.io.InputStream

private val classLoader = object {}.javaClass.classLoader

internal object B9CResources {
    /**
     * Copies a file that ships inside the patches file into the app.
     *
     * @param sourceDirectory The directory of the file in the patches file, such as `b9c/drawable`.
     * @param fileName The name of the file, such as `b9c_emblem.png`.
     * @param targetPath The path of the file in the app, such as `res/drawable/b9c_emblem.png`.
     * @throws PatchException If the patches file does not contain the file.
     */
    fun copyToApp(sourceDirectory: String, fileName: String, targetPath: String) {
        val stream: InputStream = classLoader.getResourceAsStream("$sourceDirectory/$fileName")
            ?: throw PatchException("Could not find $sourceDirectory/$fileName in the patches file.")

        val target = resourceFile(targetPath, copy = false)
        target.parentFile?.mkdirs()

        stream.use { input ->
            target.outputStream().use { output -> input.copyTo(output) }
        }
    }

    /**
     * Writes a configuration file the runtime code of this bundle reads with `AssetManager`.
     *
     * @param fileName The name of the file, such as `b9c_proxy.properties`.
     * @param content The content of the file.
     */
    fun writeAsset(fileName: String, content: String) {
        val target = resourceFile("assets/$fileName", copy = false)
        target.parentFile?.mkdirs()
        target.writeText(content)
    }
}
