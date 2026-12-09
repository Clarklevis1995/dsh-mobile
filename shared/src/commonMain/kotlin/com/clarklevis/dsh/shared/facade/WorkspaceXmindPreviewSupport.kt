package com.clarklevis.dsh.shared.facade

/** Options shared by the two hosts of the bundled XMind preview page. */
object WorkspaceXmindPreviewSupport {
    const val maximumArchiveBytes = 16 * 1024 * 1024
    const val resourceDirectory = "workspace-xmind"

    fun isSupported(name: String): Boolean =
        name.substringAfterLast('.', missingDelimiterValue = "").equals("xmind", ignoreCase = true)

    fun document(
        template: String,
        runtime: String,
        viewer: String,
        archiveBase64: String,
        errorMessage: String,
        sheetLabel: String,
        isDark: Boolean
    ): String = template
        .replace("<!--XMIND_SCHEME-->", if (isDark) "dark" else "light")
        .replace("<!--XMIND_ERROR-->", htmlText(errorMessage))
        .replace("<!--XMIND_SHEET_LABEL-->", htmlText(sheetLabel))
        .replace("<!--XMIND_VIEWER-->", viewer)
        .replace("<!--XMIND_RUNTIME-->", runtime)
        .replace("<!--XMIND_ARCHIVE-->", archiveBase64)

    private fun htmlText(value: String): String = value
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
}
