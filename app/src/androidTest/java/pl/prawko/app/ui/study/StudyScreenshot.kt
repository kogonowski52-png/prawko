package pl.prawko.app.ui.study

import android.graphics.Bitmap
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File

internal fun ComposeTestRule.captureStudyScreenshot(name: String) {
    val output = InstrumentationRegistry.getArguments().getString("additionalTestOutputDir") ?: return
    val folder = File(output, "zdajko-1-8")
    check(folder.isDirectory || folder.mkdirs())
    waitForIdle()
    val screenshot = requireNotNull(InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot())
    File(folder, "$name.png").outputStream().use { stream ->
        check(screenshot.compress(Bitmap.CompressFormat.PNG, 100, stream))
    }
}
