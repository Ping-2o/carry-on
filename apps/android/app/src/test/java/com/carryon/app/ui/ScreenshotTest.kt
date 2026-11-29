/*
 * ScreenshotTest.kt — renders every consumer screen (light + dark) on a
 * Pixel 7 profile under Robolectric native graphics and records PNGs with
 * Roborazzi into build/outputs/roborazzi/. Fixtures only — zero JNI, zero engine.
 */
package com.carryon.app.ui

import androidx.compose.runtime.Composable
import com.carryon.app.ui.model.UiFixtures
import com.carryon.app.ui.screens.DevicesContent
import com.carryon.app.ui.screens.HistoryContent
import com.carryon.app.ui.screens.ReceiveContent
import com.carryon.app.ui.screens.StudioContent
import com.carryon.app.ui.theme.CarryOnTheme
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xxhdpi")
class ScreenshotTest {

    private fun shot(name: String, tab: TopDest, content: @Composable () -> Unit) {
        for (dark in listOf(false, true)) {
            val suffix = if (dark) "dark" else "light"
            captureRoboImage("build/outputs/roborazzi/$name-$suffix.png") {
                CarryOnTheme(darkTheme = dark) {
                    AppShell(current = tab, onSelect = {}) { content() }
                }
            }
        }
    }

    @Test fun studio() = shot("studio", TopDest.Studio) {
        StudioContent(state = UiFixtures.studio)
    }

    @Test fun receiveWaiting() = shot("receive-waiting", TopDest.Receive) {
        ReceiveContent(
            state = UiFixtures.receiveWaiting,
            onAccept = {},
            onRearm = {},
            onCopyPin = {},
            onPair = {},
        )
    }

    @Test fun receiveDone() = shot("receive-done", TopDest.Receive) {
        ReceiveContent(
            state = UiFixtures.receiveDone,
            onAccept = {},
            onRearm = {},
            onCopyPin = {},
            onPair = {},
        )
    }

    @Test fun devices() = shot("devices", TopDest.Devices) {
        DevicesContent(state = UiFixtures.devices, onPair = {}, onRevoke = {})
    }

    @Test fun history() = shot("history", TopDest.History) {
        HistoryContent(items = UiFixtures.activity, onOpenStudio = {})
    }
}
