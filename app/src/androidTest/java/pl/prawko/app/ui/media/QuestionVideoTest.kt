package pl.prawko.app.ui.media

import android.content.Context
import android.net.Uri
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.annotation.OptIn
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.AccessibilityManager
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performSemanticsAction
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.PlayerView
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import pl.prawko.app.ui.theme.PrawkoTheme

class QuestionVideoTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun portraitVideoPlaysAndRevealsControlsOnlyWhenRequestedOrPaused() = withClip("demo-video-portrait.mp4", extendControlTimeout = true) {
        waitForRatio(90f / 160f)
        waitForControl("Przewiń film")
        activateControl("Odtwórz film")
        compose.waitUntil(30_000) { controlCount("Wstrzymaj film") == 0 && controlCount("Odtwórz film") == 0 }
        activateControl("Film do pytania")
        waitForControl("Wstrzymaj film")
        activateControl("Wstrzymaj film")
        waitForControl("Odtwórz film")
        val seek = compose.onNodeWithContentDescription("Przewiń film")
        seek.performSemanticsAction(SemanticsActions.SetProgress) { it(0.65f) }
        compose.waitUntil(30_000) {
            seek.fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo].current > 0.55f
        }
    }

    @Test
    @OptIn(UnstableApi::class)
    fun landscapeVideoKeepsItsAspectRatioAndCanBeReplayed() = withClip("demo-video-landscape.mp4") {
        waitForRatio(160f / 90f)
        waitForControl("Przewiń film")
        compose.onNodeWithContentDescription("Przewiń film").performSemanticsAction(SemanticsActions.SetProgress) { it(0.95f) }
        activateControl("Odtwórz film")
        waitForControl("Odtwórz film ponownie")
        val restarted = AtomicBoolean(false)
        val listener = object : Player.Listener {
            override fun onPositionDiscontinuity(old: Player.PositionInfo, new: Player.PositionInfo, reason: Int) {
                if (reason == Player.DISCONTINUITY_REASON_SEEK && new.positionMs == 0L) restarted.set(true)
            }
        }
        val player = compose.runOnIdle {
            requireNotNull(compose.activity.window.decorView.findPlayerView()?.player).also { it.addListener(listener) }
        }
        try {
            activateControl("Odtwórz film ponownie")
            compose.waitUntil(30_000, restarted::get)
            compose.runOnIdle { assertTrue(player.playWhenReady) }
        } finally {
            compose.runOnIdle { player.removeListener(listener) }
        }
    }

    private fun withClip(asset: String, extendControlTimeout: Boolean = false, test: () -> Unit) {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val target = File.createTempFile("prawko-demo-video", ".mp4", context.cacheDir)
        val assets = InstrumentationRegistry.getInstrumentation().context.assets
        assets.open(asset).use { input -> target.outputStream().use { input.copyTo(it) } }
        var failed = false
        try {
            compose.setContent {
                PrawkoTheme {
                    val accessibility = if (extendControlTimeout) TestAccessibilityTimeout else LocalAccessibilityManager.current
                    CompositionLocalProvider(LocalAccessibilityManager provides accessibility) {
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

    private fun activateControl(label: String) {
        compose.onNodeWithContentDescription(label).assertIsDisplayed().performSemanticsAction(SemanticsActions.OnClick) { click ->
            assertTrue(click())
        }
    }

    private fun controlCount(label: String) = compose.onAllNodesWithContentDescription(label).fetchSemanticsNodes().size
}

@OptIn(UnstableApi::class)
private fun View.findPlayerView(): PlayerView? {
    if (this is PlayerView) return this
    if (this is ViewGroup) {
        for (index in 0 until childCount) getChildAt(index).findPlayerView()?.let { return it }
    }
    return null
}

private object TestAccessibilityTimeout : AccessibilityManager {
    override fun calculateRecommendedTimeoutMillis(
        originalTimeoutMillis: Long,
        containsIcons: Boolean,
        containsText: Boolean,
        containsControls: Boolean,
    ): Long = if (containsControls) maxOf(originalTimeoutMillis, 30_000L) else originalTimeoutMillis
}
