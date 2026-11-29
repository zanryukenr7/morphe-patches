/*
 * Routes the traffic of the app through a configurable HTTP, HTTPS or SOCKS5 proxy.
 *
 * The proxy host, port and type are patch options. A username or password is never baked
 * into the app: they are entered in the app at runtime, if the proxy needs them.
 */

package app.black9cloud.patches.proxy

import app.black9cloud.patches.util.EXTENSION_PACKAGE
import app.black9cloud.patches.util.B9CResources
import app.black9cloud.patches.util.b9cLogger
import app.black9cloud.patches.util.injectAtApplicationOnCreate
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.booleanOption
import app.morphe.patcher.patch.intOption
import app.morphe.patcher.patch.patch
import app.morphe.patcher.patch.stringOption

@Suppress("unused")
val proxyPatch = patch(
    name = "Universal Proxy",
    description =
        "Routes the traffic of the app through a configurable HTTP, HTTPS or SOCKS5 proxy. " +
            "A username and password are never stored in the app.",
    default = false,
) {
    extendWith("extensions/b9c.mpe")

    val proxyEnabled by booleanOption(
        key = "proxyEnabled",
        default = false,
        title = "Enable Proxy",
        description = "Master switch. Off means a direct connection.",
    )

    val proxyType by stringOption(
        key = "proxyType",
        default = "SOCKS5",
        title = "Proxy Type",
        description = "HTTP, HTTPS or SOCKS5.",
    )

    val proxyHost by stringOption(
        key = "proxyHost",
        default = "",
        title = "Proxy Host",
        description = "IP address or host name of the proxy, such as 192.168.1.10. Empty disables the proxy.",
    )

    val proxyPort by intOption(
        key = "proxyPort",
        default = 1080,
        title = "Proxy Port",
        description = "Port of the proxy, from 1 to 65535.",
        validator = { it == null || it in 1..65535 },
    )

    val failClosed by booleanOption(
        key = "failClosed",
        default = true,
        title = "Fail Closed",
        description = "Block the traffic when the proxy is unreachable, instead of connecting directly.",
    )

    execute {
        val host = (proxyHost ?: "").trim()

        if (proxyEnabled != true || host.isEmpty()) {
            b9cLogger.info("[B9C] Proxy is disabled or has no host, nothing patched")
            return@execute
        }

        val port = proxyPort
        if (port == null || port !in 1..65535) {
            throw PatchException("The proxy port must be from 1 to 65535.")
        }

        B9CResources.writeAsset(
            "b9c_proxy.properties",
            buildString {
                appendLine("type=${(proxyType ?: "SOCKS5").uppercase()}")
                appendLine("host=$host")
                appendLine("port=$port")
                appendLine("failClosed=${failClosed ?: true}")
            },
        )

        injectAtApplicationOnCreate(
            """
            invoke-static {p0}, L$EXTENSION_PACKAGE/ProxyConfig;->applyFromAssets(Landroid/content/Context;)V
            """.trimIndent(),
        )

        b9cLogger.info("[B9C] Proxy $proxyType $host:$port installed at app start (failClosed=$failClosed)")
    }
}
