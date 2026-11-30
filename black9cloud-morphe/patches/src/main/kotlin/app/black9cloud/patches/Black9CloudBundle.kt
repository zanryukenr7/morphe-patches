/*
 * BLACK 9 CLOUD Morphe bundle index.
 *
 * Every patch of this bundle is a top level `val` declared with `patch(...)`, which the Morphe
 * patcher discovers when it loads the patches file. This file only documents the bundle.
 *
 * BUNDLE: BLACK 9 CLOUD
 *
 * UNIVERSAL PATCHES (default ON):
 *   Privacy:
 *     - Strip Sensitive Permissions
 *     - Remove Tracking SDKs
 *     - Neutralize Device Identifiers
 *     - Block Tracking Servers
 *     - Disable Crash Reports & Debug Logs
 *     - Block In-App Self-Updaters
 *     - Disable Cloud Backup
 *     - Block Notification Pre-Cache
 *     - WebView Privacy Hardening
 *   Space reduction:
 *     - Strip Unused Languages
 *     - Strip Unused Architectures
 *     - Strip Unused Screen Densities
 *     - Compress Resources
 *   Storage isolation:
 *     - Strip External Storage Permissions
 *     - Block MediaStore _data Leakage
 *     - Block Bulk MediaStore Scans
 *   Branding:
 *     - Secure Entry Screen Customization
 *
 * OPT-IN PATCHES (default OFF):
 *   - Universal Proxy
 *   - Strip Debug Symbols (Beta)
 *   - Embedded Encrypted Storage (Beta)
 */

package app.black9cloud.patches

object Black9CloudBundle {
    const val NAME = "BLACK 9 CLOUD"
    const val VERSION = "1.0.0"
    const val DESCRIPTION =
        "Universal privacy + space reduction + storage isolation + intro screen + optional per-app encrypted storage."
}
