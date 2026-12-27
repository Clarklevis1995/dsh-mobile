package com.clarklevis.dsh.shared

import com.clarklevis.dsh.shared.facade.ComputerVideoSession
import kotlin.test.*

class ComputerVideoTest {
    private val video = ComputerVideoSession("a")
    private fun frame(phase: String, extra: String = "") =
        """{"sessionId":"a","id":"1","phase":"$phase","control":true$extra}"""

    @Test fun isolatesSessionAndDropsStaleFrames() {
        assertFalse(video.accept(frame("watch").replace("\"a\"", "\"b\"")).visible)
        assertTrue(video.accept(frame("watch")).acceptsImage)
        assertFalse(video.accept(frame("watch", ""","live":true,"width":20000,"height":1""")).acceptsVideo)
        assertTrue(video.accept(frame("watch", ""","live":true,"width":1280,"height":720""")).acceptsVideo)
        assertFalse(video.accept(frame("unavailable")).acceptsImage)
        assertFalse(video.disconnected().canPause)
        assertNull(video.command("live"))
    }

    @Test fun switchingToLiveKeepsPreviewButAnUnconfirmedPauseDropsEverything() {
        val initial = video.accept(frame("watch"))
        val playing = video.accept(frame("watch", ""","live":true,"width":960,"height":604"""))
        assertEquals(initial.revision, playing.revision)
        assertTrue(playing.acceptsVideo)
        assertNotNull(video.command("pause"))
        val failure = video.accept(frame("unconfirmed"))
        assertEquals("offline", failure.phase)
        assertFalse(failure.canResume)
        assertFalse(failure.acceptsVideo)
        assertTrue(failure.revision > playing.revision)
    }

    @Test fun pendingIsNotPermissionAndReconnectNeverResumes() {
        assertNull(video.command("pause"))
        video.accept(frame("watch"))
        assertNotNull(video.command("pause"))
        assertNull(video.command("pause"))
        assertNull(video.command("resume"))
        video.accept(frame("paused"))
        assertNull(video.command("live"))
        assertFalse(video.disconnected().canResume)
        video.accept(frame("paused").replace("true", "false"))
        assertNull(video.command("resume"))
        video.accept(frame("paused"))
        assertNotNull(video.command("resume"))
        assertNull(video.command("resume"))
        assertFalse(video.accept(frame("ended")).acceptsVideo)
    }
}
