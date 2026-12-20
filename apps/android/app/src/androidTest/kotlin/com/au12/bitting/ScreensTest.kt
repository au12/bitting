package com.au12.bitting

import android.content.Intent
import android.graphics.Bitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.au12.bitting.data.DebugLog
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Drives the real UI on an emulator: the sign-in screen, then every screen of the demo (made-up data, no GitHub),
 * through a full review-and-add run. Each step checks its screen opened and saves a screenshot for the README;
 * screens.yml pulls them, with the debug log and logcat.
 */
@RunWith(AndroidJUnit4::class)
class ScreensTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val suffix = InstrumentationRegistry.getArguments().getString("suffix").orEmpty()
    private val out = File(context.getExternalFilesDir(null), "screens").apply { mkdirs() }

    private fun shot(name: String) {
        compose.waitForIdle()
        Thread.sleep(900)
        compose.waitForIdle()
        val bitmap = instrumentation.uiAutomation.takeScreenshot() ?: return
        File(out, "$name$suffix.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun back() = compose.onNodeWithTag("back").performClick()

    private fun prepare() {
        context.getSharedPreferences("bitting", 0).edit().putBoolean("secureScreens", false).putBoolean("lock", false).putBoolean("debugLog", true).commit()
        DebugLog.enabled = true
        AppLock.locked = false
    }

    @Test
    fun signInScreen() {
        prepare()
        ActivityScenario.launch<MainActivity>(Intent(context, MainActivity::class.java)).use {
            compose.onNodeWithText("Bitting").assertIsDisplayed()
            if (BuildConfig.GITHUB_CLIENT_ID.isNotEmpty()) {
                compose.onNodeWithTag("signInGitHub").assertIsDisplayed()
                shot("mobile-signin")
                compose.onNodeWithText("Use a fine-grained token instead").performClick()
            }
            compose.onNodeWithTag("tokenField").assertExists()
            shot("mobile-signin-token")
        }
    }

    @Test
    fun everyScreenAndAReviewRun() {
        prepare()
        val intent = Intent(context, MainActivity::class.java).putExtra("demo", true)
        ActivityScenario.launch<MainActivity>(intent).use {
            compose.onNodeWithTag("repoCard").assertIsDisplayed()
            compose.onNodeWithText("au12/Siphon").assertIsDisplayed()
            shot("mobile-home")

            compose.onNodeWithTag("repoCard").performClick()
            compose.onNodeWithTag("repoSearch").assertIsDisplayed()
            compose.onNodeWithTag("repo-au12/Tidepool").assertExists()
            shot("mobile-repos")
            compose.onNodeWithTag("repoSearch").performTextInput("au12/NewThing")
            compose.onNodeWithTag("useTyped").assertIsDisplayed()
            back()

            compose.onNodeWithTag("section-ANDROID").performClick()
            compose.onNodeWithText("New keystore").assertIsDisplayed()
            compose.onNodeWithTag("alias").assertExists()
            shot("mobile-android")
            compose.onNodeWithTag("modeExisting").performClick()
            compose.onNodeWithText("No keystore chosen").assertIsDisplayed()
            compose.onNodeWithTag("modeCreate").performClick()
            back()

            compose.onNodeWithTag("section-APP_STORE_CONNECT").performClick()
            compose.onNodeWithTag("teamId").assertExists()
            shot("mobile-appstore")
            back()

            compose.onNodeWithTag("section-DEVELOPER_ID").performClick()
            compose.onNodeWithTag("p12Password").assertExists()
            shot("mobile-devid")
            back()

            compose.onNodeWithTag("settings").performClick()
            compose.onNodeWithTag("lockToggle").assertExists()
            shot("mobile-settings")
            back()

            compose.onNodeWithTag("review").performClick()
            compose.onNodeWithTag("addSecrets").assertIsDisplayed()
            shot("mobile-review")
            compose.onNodeWithTag("addSecrets").performClick()
            compose.waitUntil(15_000) { compose.onAllNodesWithTag("done").fetchSemanticsNodes().isNotEmpty() }
            shot("mobile-review-done")
            compose.onNodeWithTag("done").performClick()
            compose.onNodeWithTag("repoCard").assertIsDisplayed()
        }
        // The debug log the run wrote, for the screens branch.
        File(context.filesDir, "logs/bitting-debug.log").takeIf { it.exists() }?.copyTo(File(out, "debug-log$suffix.txt"), overwrite = true)
    }
}
