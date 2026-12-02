package pl.prawko.app.preview

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.core.app.ActivityOptionsCompat
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import pl.prawko.app.data.media.LocalMediaRepository
import pl.prawko.app.data.media.MediaFolderImport
import pl.prawko.app.ui.settings.MediaFolderScreen
import pl.prawko.app.ui.theme.PrawkoTheme

class MediaFolderNavigationTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun safFolderInstallsTwoPacksAndRejectsADifferentVersion() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val version = "DEMO-fixture-${UUID.randomUUID()}"
        val authority = InstrumentationRegistry.getInstrumentation().context.packageName + ".media-fixtures"
        val selected = Uri.parse("content://$authority/tree/$version")
        var pickerResult = selected
        val picker = object : ActivityResultRegistryOwner {
            override val activityResultRegistry = object : ActivityResultRegistry() {
                override fun <I, O> onLaunch(
                    requestCode: Int,
                    contract: ActivityResultContract<I, O>,
                    input: I,
                    options: ActivityOptionsCompat?,
                ) {
                    assertTrue(contract is ActivityResultContracts.OpenDocumentTree)
                    dispatchResult(requestCode, Activity.RESULT_OK, Intent().setData(pickerResult))
                }
            }
        }
        try {
            val importer = MediaFolderImport(context, LocalMediaRepository(context))
            compose.setContent {
                PrawkoTheme {
                    CompositionLocalProvider(LocalActivityResultRegistryOwner provides picker) {
                        MediaFolderScreen(version, importer) {}
                    }
                }
            }
            waitFor("Wybierz folder")
            compose.onNodeWithText("Wybierz folder").performClick()
            waitFor("0/2 paczek")
            compose.onNode(hasScrollAction()).performScrollToNode(hasText("Zainstaluj wszystkie paczki"))
            compose.onNodeWithText("Zainstaluj wszystkie paczki").performClick()
            compose.onNode(hasScrollAction()).performScrollToIndex(0)
            waitFor("2/2 paczek")
            compose.onNodeWithText("2/2 paczek").assertIsDisplayed()
            compose.onNodeWithText("Pliki w sprawdzonych paczkach · 2").assertIsDisplayed()

            compose.runOnIdle { pickerResult = Uri.parse("content://$authority/tree/DEMO-fixture-inna") }
            compose.onNodeWithText("Zmień folder").performClick()
            waitFor("nie wskazuje paczki aktywnego katalogu", substring = true)

            val reopened = MediaFolderImport(context, LocalMediaRepository(context))
            val plan = runBlocking { reopened.inspect(version, selected) }
            assertTrue(plan.complete)
            assertEquals(2, plan.verifiedFileCount)
        } finally {
            File(context.noBackupFilesDir, "catalog-media/$version").deleteRecursively()
        }
    }

    private fun waitFor(label: String, substring: Boolean = false) {
        compose.waitUntil(60_000) {
            compose.onAllNodesWithText(label, substring = substring).fetchSemanticsNodes().isNotEmpty()
        }
    }
}
