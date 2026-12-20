package com.au12.bitting

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.content.IntentCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import com.au12.bitting.data.DebugLog
import com.au12.bitting.data.Folders
import com.au12.bitting.ui.AndroidScreen
import com.au12.bitting.ui.AppStoreScreen
import com.au12.bitting.ui.BittingTheme
import com.au12.bitting.ui.CreateRepoDialog
import com.au12.bitting.ui.DeveloperIdScreen
import com.au12.bitting.ui.HomeScreen
import com.au12.bitting.ui.IncomingDialog
import com.au12.bitting.ui.LockScreen
import com.au12.bitting.ui.RepoPickerScreen
import com.au12.bitting.ui.ReviewDialog
import com.au12.bitting.ui.SettingsScreen
import com.au12.bitting.ui.SignInScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : FragmentActivity() {
    private val vm: AppViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Debug builds only: made-up data for screenshots and the emulator UI test, never touching GitHub.
        if (BuildConfig.DEBUG && intent.getBooleanExtra("demo", false) && !vm.demo) {
            vm.enterDemo()
            intent.getStringExtra("screen")?.let { s -> runCatching { Screen.valueOf(s) }.getOrNull()?.let { if (it != Screen.HOME) vm.open(it) } }
            if (intent.getBooleanExtra("review", false)) vm.startReview()
        }
        if (savedInstanceState == null) receive(intent)
        setContent {
            BittingTheme {
                val secure = vm.secureScreens && !vm.demo
                LaunchedEffect(secure) {
                    if (secure) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE) else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                }
                val locked = AppLock.locked && vm.lockEnabled && !vm.demo
                LaunchedEffect(locked) { if (locked) unlock() }
                if (locked) LockScreen(::unlock) else Root(vm)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        receive(intent)
    }

    /** A .p8, .p12 or keystore opened from Files, Drive or an email ("Open with" or "Share"). */
    private fun receive(intent: Intent?) {
        val uri: Uri = when (intent?.action) {
            Intent.ACTION_VIEW -> intent.data
            Intent.ACTION_SEND -> IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
            else -> null
        } ?: return
        lifecycleScope.launch {
            try {
                val (name, bytes) = withContext(Dispatchers.IO) { (Folders.displayName(this@MainActivity, uri) ?: "file") to Folders.read(this@MainActivity, uri) }
                vm.receiveFile(name, bytes)
            } catch (e: Exception) {
                DebugLog.log("couldn't read an opened file: ${e.javaClass.simpleName}")
                vm.say("Couldn't open that file: ${e.message}")
            }
        }
    }

    private fun unlock() {
        val authenticators = if (Build.VERSION.SDK_INT >= 30) BIOMETRIC_STRONG or DEVICE_CREDENTIAL else BIOMETRIC_WEAK or DEVICE_CREDENTIAL
        if (BiometricManager.from(this).canAuthenticate(authenticators) != BiometricManager.BIOMETRIC_SUCCESS) {
            // No screen lock on the phone: nothing to check against, so don't trap the person outside their own app.
            AppLock.locked = false
            vm.say("Set a screen lock on the phone to use Bitting's lock.")
            return
        }
        val prompt = BiometricPrompt(this, mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) { AppLock.locked = false }
        })
        prompt.authenticate(
            BiometricPrompt.PromptInfo.Builder()
                .setTitle("Unlock Bitting")
                .setSubtitle("Your signing keys are inside")
                .setAllowedAuthenticators(authenticators)
                .build(),
        )
    }
}

@Composable
fun Root(vm: AppViewModel) {
    val snackbar = remember { SnackbarHostState() }
    // Collected once, so clearing the message doesn't cancel the snackbar that's showing it.
    LaunchedEffect(Unit) {
        snapshotFlow { vm.message }.filterNotNull().collect { m ->
            vm.message = null
            snackbar.showSnackbar(m)
        }
    }
    Box(Modifier.fillMaxSize()) {
        if (!vm.signedIn) {
            SignInScreen(vm)
        } else {
            BackHandler(enabled = vm.stack.size > 1) { vm.back() }
            AnimatedContent(
                targetState = vm.stack.toList(),
                transitionSpec = {
                    if (targetState.size >= initialState.size) {
                        (slideInHorizontally { it / 3 } + fadeIn()) togetherWith (slideOutHorizontally { -it / 6 } + fadeOut())
                    } else {
                        (slideInHorizontally { -it / 6 } + fadeIn()) togetherWith (slideOutHorizontally { it / 3 } + fadeOut())
                    }
                },
                label = "screens",
            ) { stack ->
                when (stack.last()) {
                    Screen.HOME -> HomeScreen(vm)
                    Screen.REPOS -> RepoPickerScreen(vm)
                    Screen.ANDROID -> AndroidScreen(vm)
                    Screen.ASC -> AppStoreScreen(vm)
                    Screen.DEVID -> DeveloperIdScreen(vm)
                    Screen.SETTINGS -> SettingsScreen(vm)
                }
            }
            ReviewDialog(vm)
            CreateRepoDialog(vm)
            IncomingDialog(vm)
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 84.dp))
    }
}
