package com.clarklevis.dsh.shared.facade

import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/** HTML 预览只运行随文件提供的内容。两端在文档响应中使用同一策略。 */
object WorkspaceHtmlPreviewSupport {
    fun isSupported(name: String, mediaType: String?): Boolean {
        val extension = name.substringAfterLast('.', missingDelimiterValue = "").lowercase()
        val type = mediaType?.substringBefore(';')?.trim()?.lowercase()
        return extension == "html" || extension == "htm" || type == "text/html"
    }

    val contentSecurityPolicy =
        "default-src 'none'; script-src 'unsafe-inline'; style-src 'unsafe-inline'; " +
            "img-src data: blob:; media-src data: blob:; font-src data:; worker-src blob:; " +
            "base-uri 'none'; form-action 'none'"
}

/** 使用逻辑屏幕单位识别阅读方向，忽略亚像素抖动。 */
class WorkspaceHtmlScrollChrome {
    private var previousOffset: Double? = null
    private var compact = false
    private var lastScrollAfterTap: TimeMark? = null

    fun update(offset: Double): Boolean {
        val position = offset.coerceAtLeast(0.0)
        val delta = position - (previousOffset ?: position)
        when {
            previousOffset == null || position <= 1.0 -> {
                previousOffset = position
                lastScrollAfterTap = null
                compact = false
            }
            delta >= 0.5 || delta <= -0.5 -> {
                previousOffset = position
                // 点击胶囊后，等当前惯性滚动结束再允许收起。
                val lastScroll = lastScrollAfterTap
                if (lastScroll != null && lastScroll.elapsedNow() < 140.milliseconds) {
                    lastScrollAfterTap = TimeSource.Monotonic.markNow()
                    return compact
                }
                lastScrollAfterTap = null
                compact = delta > 0.0
            }
        }
        return compact
    }

    fun expand() {
        compact = false
        lastScrollAfterTap = TimeSource.Monotonic.markNow()
    }
}
