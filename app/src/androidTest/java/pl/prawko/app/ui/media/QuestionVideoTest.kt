package pl.prawko.app.ui.media

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.AccessibilityManager
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import pl.prawko.app.ui.theme.PrawkoTheme

class QuestionVideoTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun portraitVideoPlaysAndRevealsControlsOnlyWhenRequestedOrPaused() = withClip("demo-video-portrait.mp4") {
        waitForRatio(90f / 160f)
        waitForControl("Przewiń film")
        compose.onNodeWithContentDescription("Odtwórz film").assertIsDisplayed().performClick()
        compose.waitUntil(30_000) { controlCount("Wstrzymaj film") == 0 && controlCount("Odtwórz film") == 0 }
        compose.onNodeWithContentDescription("Film do pytania").performTouchInput { click(center) }
        waitForControl("Wstrzymaj film")
        compose.onNodeWithContentDescription("Wstrzymaj film").performClick()
        waitForControl("Odtwórz film")
        val seek = compose.onNodeWithContentDescription("Przewiń film")
        seek.performSemanticsAction(SemanticsActions.SetProgress) { it(0.65f) }
        compose.waitUntil(30_000) {
            seek.fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo].current > 0.55f
        }
    }

    @Test
    fun landscapeVideoKeepsItsAspectRatioAndCanBeReplayed() = withClip("demo-video-landscape.mp4") {
        waitForRatio(160f / 90f)
        waitForControl("Przewiń film")
        compose.onNodeWithContentDescription("Przewiń film").performSemanticsAction(SemanticsActions.SetProgress) { it(0.95f) }
        compose.onNodeWithContentDescription("Odtwórz film").performClick()
        waitForControl("Odtwórz film ponownie")
        compose.onNodeWithContentDescription("Odtwórz film ponownie").performClick()
        compose.waitUntil(30_000) { controlCount("Odtwórz film ponownie") == 0 }
    }

    private fun withClip(asset: String, test: () -> Unit) {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val target = File.createTempFile("prawko-demo-video", ".mp4", context.cacheDir)
        val assets = InstrumentationRegistry.getInstrumentation().context.assets
        assets.open(asset).use { input -> target.outputStream().use { input.copyTo(it) } }
        var failed = false
        try {
            compose.setContent {
                PrawkoTheme {
                    CompositionLocalProvider(LocalAccessibilityManager provides TestAccessibilityTimeout) {
                        QuestionVideo(Uri.fromFile(target).toString(), controls = true, playing = false, startPositionMs = 0) {
                            failed = true
                        }
                    }
                }
            }
            test()
            compose.runOnIdle { assertTrue("Syntetyczny klip powinien działać bez błędu", !failed) }
        } finally {
            target.delete()
        }
    }

    private fun waitForRatio(expected: Float) = compose.waitUntil(60_000) {
        val frame = compose.onNodeWithContentDescription("Film do pytania").fetchSemanticsNode().boundsInRoot
        frame.height > 0 && kotlin.math.abs(frame.width / frame.height - expected) < 0.03f
    }

    private fun waitForControl(label: String) = compose.waitUntil(60_000) { controlCount(label) == 1 }

    private fun controlCount(label: String) = compose.onAllNodesWithContentDescription(label).fetchSemanticsNodes().size
}

private object TestAccessibilityTimeout : AccessibilityManager {
    override fun calculateRecommendedTimeoutMillis(
        originalTimeoutMillis: Long,
        containsIcons: Boolean,
        containsText: Boolean,
        containsControls: Boolean,
    ): Long = if (containsControls) maxOf(originalTimeoutMillis, 30_000L) else originalTimeoutMillis
}
