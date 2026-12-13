package com.clarklevis.dsh.shared

import com.clarklevis.dsh.shared.facade.WorkspaceSplit
import kotlin.test.Test
import kotlin.test.assertEquals

class WorkspaceSplitTest {
    @Test fun gateAndLimits() {
        fun width(w: Int, ratio: Double = .4) = WorkspaceSplit.filesWidth(w.toDouble(), true, ratio)
        assertEquals(0.0, WorkspaceSplit.filesWidth(932.0, false, .4))
        assertEquals(0.0, width(767))
        assertEquals(336.0, width(768))
        assertEquals(360.0, width(780, .8))
        assertEquals(336.0, width(834))
        assertEquals(480.0, width(1200))
        assertEquals(360.0, width(1200, -.5))
        assertEquals(660.0, width(1200, .9))
    }

    @Test fun separatingHinge() {
        assertEquals(true, WorkspaceSplit.fitsHinge(432.0, 336.0))
        assertEquals(false, WorkspaceSplit.fitsHinge(410.0, 480.0))
        assertEquals(false, WorkspaceSplit.fitsHinge(560.0, 310.0))
    }

    @Test fun panelBreadcrumb() {
        assertEquals("Whaleness / Sources", WorkspaceSplit.breadcrumb("/tmp/Whaleness/Sources/Launch.swift", "/tmp/Whaleness/", "Files"))
        assertEquals("Whaleness", WorkspaceSplit.breadcrumb(".", "/tmp/Whaleness", "Files"))
        assertEquals("Files / a / b", WorkspaceSplit.breadcrumb("a/b/README.md", null, "Files"))
        assertEquals("Files", WorkspaceSplit.breadcrumb("/private/path/doc", null, "Files"))
    }

    @Test fun previewDirectory() {
        assertEquals("Docs", WorkspaceSplit.parent("/repo/Docs/demo.md", "/repo/"))
        assertEquals("src/a", WorkspaceSplit.parent("./src/a/b.kt", null))
        assertEquals(".", WorkspaceSplit.parent("/repo2/Docs/demo.md", "/repo"))
        assertEquals(".", WorkspaceSplit.parent("src/../file", null))
        assertEquals(".", WorkspaceSplit.parent("file", null))
    }
}
