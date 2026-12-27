package com.clarklevis.dsh.android.ui

import android.app.UiAutomation
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Bitmap
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.Density
import androidx.test.platform.app.InstrumentationRegistry
import com.clarklevis.dsh.android.BotDesignTestActivity
import com.clarklevis.dsh.android.platform.devicetools.AndroidDeviceConnectors
import kotlinx.coroutines.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.util.Locale
import java.util.UUID

class ComputerConnectorDeviceTest {
    @get:Rule val compose = createAndroidComposeRule<BotDesignTestActivity>()

    @Test fun computerPermissionsFollowGatewayWithoutLocalGrants() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val frames = mutableListOf<JSONObject>()
        val model = AndroidDeviceConnectors(context, UUID.randomUUID().toString(), scope) {
            frames += JSONObject(it)
            true
        }
        val args = InstrumentationRegistry.getArguments()
        val landscape = args.getString("landscape") == "1"
        val large = args.getString("large") == "1"
        val previous = Locale.getDefault()
        var rotated = false
        fun shot(name: String) {
            val image = compose.onRoot().captureToImage().asAndroidBitmap()
            File(context.cacheDir, "connector-$name.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        fun acknowledge(preview: Boolean, handoff: Boolean) = compose.runOnIdle {
            val register = frames.last()
            model.receive(JSONObject().put("kind", "device-tools-registered").put("version", 1)
                .put("requestId", register.getString("requestId")).put("capabilityRevision", register.getInt("capabilityRevision"))
                .put("modules", register.getJSONArray("modules")).put("connectionLeaseId", "current").put("permissionSync", true)
                .put("permissions", JSONObject().put("computerPreview", preview).put("computerHandoff", handoff)).toString())
        }
        try {
            compose.runOnUiThread {
                compose.activity.requestedOrientation = if (landscape) ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
                    else ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            }
            val config = compose.activity.resources.configuration
            if (config.smallestScreenWidthDp >= 600 && (config.orientation == Configuration.ORIENTATION_LANDSCAPE) != landscape) {
                val current = compose.activity.windowManager.defaultDisplay.rotation
                rotated = instrumentation.uiAutomation.setRotation((current + 1) % 4)
            }
            compose.runOnIdle {
                if (large) Locale.setDefault(Locale.US)
                model.connection(true, listOf("device-tools-v1", "computer-video-v1", "computer-video-permissions-v1"))
            }
            assertFalse(frames.single().has("permissionChanges"))
            assertTrue(model.allowsComputerPreview)
            acknowledge(true, true)
            compose.setContent {
                DshTheme {
                    CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, if (large) 1.7f else 1f)) {
                        ConnectorsContent(model, {}, {})
                    }
                }
            }
            compose.onNodeWithTag("connector-toggle-computerPreview").assertDoesNotExist()
            compose.onNodeWithTag("connector-toggle-computerHandoff").assertDoesNotExist()
            compose.onNodeWithText(if (large) "Computer use" else "电脑操作").assertDoesNotExist()
            compose.onNodeWithTag("connector-toggle-calendar").assertExists()
            shot("automatic")
            compose.runOnIdle {
                val count = frames.size
                for (key in listOf("computerPreview", "computerHandoff")) {
                    model.setEnabled(key, false)
                    assertFalse(model.enabled.containsKey(key))
                    assertFalse(model.supported(key))
                }
                assertEquals(count, frames.size)
                fun push(lease: String, enabled: Boolean) = model.receive(JSONObject().put("kind", "device-tools-permissions").put("version", 1)
                    .put("connectionLeaseId", lease).put("permissions", JSONObject().put("computerPreview", enabled)).toString())
                push("stale", false)
                assertTrue(model.allowsComputerPreview)
                push("current", false)
                assertFalse(model.allowsComputerPreview)
                push("current", true)
                assertTrue(model.allowsComputerPreview)
                model.connection(false)
                assertFalse(model.allowsComputerPreview)
            }
        } finally {
            scope.cancel()
            if (rotated) instrumentation.uiAutomation.setRotation(UiAutomation.ROTATION_UNFREEZE)
            Locale.setDefault(previous)
        }
    }
}
