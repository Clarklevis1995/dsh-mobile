package com.clarklevis.dsh.shared.facade

/** All measurements are logical units, after window insets. A zero width disables both entry points. */
object WorkspaceSplit {
    const val DEFAULT_SHARE = .40
    private const val MIN_CHAT = 420.0
    private const val MIN_FILES = 336.0

    fun fitsHinge(left: Double, right: Double): Boolean =
        left >= MIN_CHAT && right >= MIN_FILES && left + right >= 768

    fun filesWidth(width: Double, largeDisplay: Boolean, share: Double): Double {
        if (!largeDisplay || !width.isFinite() || width < 768) return 0.0
        val minimum = maxOf(MIN_FILES, width * .30)
        val maximum = minOf(width - MIN_CHAT, width * .55)
        return (width * (share.takeIf { it.isFinite() } ?: DEFAULT_SHARE)).coerceIn(minimum, maximum)
    }

    /** Only expose the workspace name and relative directories in the panel. */
    fun breadcrumb(path: String, root: String?, fallback: String): String {
        val name = root?.replace('\\', '/')?.trimEnd('/')?.substringAfterLast('/')
            ?.takeIf { it.isNotBlank() && it != "." } ?: fallback
        val directory = parent(path, root)
        return if (directory == ".") name else name + " / " + directory.replace("/", " / ")
    }

    /** Do not send an absolute path, an attachment identifier or traversal segments to directory.list. */
    fun parent(path: String, root: String?): String {
        val normalized = path.replace('\\', '/').trimEnd('/')
        val base = root?.replace('\\', '/')?.trimEnd('/')
        val relative = when {
            !base.isNullOrEmpty() && normalized.startsWith("$base/") -> normalized.removePrefix("$base/")
            normalized.startsWith('/') || normalized.getOrNull(1) == ':' -> return "."
            else -> normalized.removePrefix("./")
        }
        val parent = relative.substringBeforeLast('/', ".")
        return runCatching { normalizeRelativePath(parent, allowRoot = true) }.getOrDefault(".")
    }
}
