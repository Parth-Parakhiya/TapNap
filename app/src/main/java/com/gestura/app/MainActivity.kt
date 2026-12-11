package com.gestura.app

import android.Manifest
import android.app.StatusBarManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Icon
import android.os.Build
import android.database.ContentObserver
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.accessibility.AccessibilityManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.getValue
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.google.android.play.core.review.ReviewManagerFactory

private const val REVIEW_AFTER_SUCCESSES = 20
private const val ISSUES_URL = "https://github.com/Parth-Parakhiya/TapNap/issues/new"
private const val SUPPORT_EMAIL = "parthparakhiya.dev@gmail.com"
private const val KEY_SCREEN = "screen"
private const val KEY_FEATURE = "feature"
private const val EXTRA_FEATURE = "com.gestura.app.FEATURE"

/** Everything the screen needs to know about the outside world, refreshed on resume. */
data class AppStatus(
    val serviceOn: Boolean = false,
    val serviceStopped: Boolean = false,
    val conflict: Boolean = false,
    val homeChecked: Boolean = false,
    val lockScreenChecked: Boolean = false,
    val drawerChecked: Boolean = false,
    val checksDismissed: Boolean = false,
    /** TalkBack (touch exploration) intercepts touches, so tap detection can't work. */
    val touchExploration: Boolean = false,
    /** Special access some gestures and actions need. */
    val dndAccess: Boolean = false,
    val writeSettings: Boolean = false,
    /** The island's notification access and the Nearby devices permission (both optional). */
    val islandListener: Boolean = false,
    val bluetooth: Boolean = false,
)

class MainActivity : ComponentActivity() {

    /** [depth] orders screens for the slide direction: deeper screens come in from the right. */
    private enum class Screen(val depth: Int) { ONBOARDING(0), MAIN(0), GESTURE(1), EXCLUSIONS(2) }

    private var status by mutableStateOf(AppStatus())
    private var screen by mutableStateOf(Screen.MAIN)
    private var exclusionsFrom = Screen.MAIN
    private var feature by mutableStateOf(Feature.CHOP)

    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        Watchdog.schedule(this)

        val serviceOn = AccessibilityStatus.isGesturaEnabled(this)
        if (serviceOn && !Prefs.onboarded(this)) markOnboarded() // existing users skip the intro
        // Keep the current screen across rotation and theme changes.
        val saved = savedInstanceState?.getString(KEY_SCREEN)?.let { name ->
            Screen.entries.firstOrNull { it.name == name }
        }
        screen = saved ?: if (Prefs.onboarded(this)) Screen.MAIN else Screen.ONBOARDING
        savedInstanceState?.getString(KEY_FEATURE)?.let { name ->
            Feature.entries.firstOrNull { it.name == name }?.let { feature = it }
        }
        if (savedInstanceState == null) openFeatureFrom(intent)

        setContent {
            GesturaTheme {
                val openAccessibility = {
                    startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                }
                // Held here, outside the screen switch, so going back to the list
                // lands where you left it.
                val homeScroll = rememberScrollState()
                @OptIn(ExperimentalMaterial3Api::class)
                val homeBar = rememberTopAppBarState()
                AnimatedContent(
                    targetState = screen to feature,
                    transitionSpec = {
                        // The new page pushes the old one aside (forward goes left). No fading:
                        // a fade-through leaves the screen blank for a moment, which flashes.
                        val forward = targetState.first.depth > initialState.first.depth
                        val dir = if (forward) 1 else -1
                        slideInHorizontally(tween(280)) { dir * it }
                            .togetherWith(slideOutHorizontally(tween(280)) { -dir * it })
                    },
                    label = "screen",
                ) { (shown, shownFeature) ->
                when (shown) {
                    Screen.ONBOARDING -> OnboardingScreen(
                        serviceOn = status.serviceOn,
                        onOpenAccessibility = openAccessibility,
                        onFinish = { completed ->
                            markOnboarded()
                            screen = Screen.MAIN
                            // Only someone who finished setup gets asked about reminders.
                            if (completed && Prefs.remind(this@MainActivity)) askForNotifications()
                        },
                    )
                    Screen.MAIN -> HomeScreen(
                        scroll = homeScroll,
                        appBar = homeBar,
                        status = status,
                        onOpenAccessibility = openAccessibility,
                        onAddTile = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            { addTile() }
                        } else {
                            null
                        },
                        onLockNow = { GesturaService.lockOrPrompt(this@MainActivity) },
                        onRemindChanged = { on ->
                            if (on) askForNotifications() else Watchdog.check(this@MainActivity) // clears it
                        },
                        onDismissChecks = {
                            QuickChecks.dismiss(this@MainActivity)
                            refreshStatus()
                        },
                        onOpenExclusions = {
                            exclusionsFrom = Screen.MAIN
                            screen = Screen.EXCLUSIONS
                        },
                        onOpenFeature = {
                            feature = it
                            screen = Screen.GESTURE
                        },
                        onReportByEmail = { reportByEmail() },
                        onReportOnGitHub = { reportOnGitHub() },
                    )
                    Screen.EXCLUSIONS -> ExclusionsScreen(onBack = { screen = exclusionsFrom })
                    Screen.GESTURE -> GestureScreen(
                        feature = shownFeature,
                        status = status,
                        onOpenExclusions = {
                            exclusionsFrom = Screen.GESTURE
                            screen = Screen.EXCLUSIONS
                        },
                        onBack = { screen = Screen.MAIN },
                    )
                }
                }
            }
        }
        if (savedInstanceState == null && Prefs.onboarded(this) && Prefs.everEnabled(this) && Prefs.remind(this)) {
            askForNotifications()
        }
    }

    override fun onResume() {
        super.onResume()
        refreshStatusSoon()
        Watchdog.check(this)
        maybeAskForReview()
    }

    private val mainHandler = Handler(Looper.getMainLooper())

    /**
     * Refresh now, and again shortly after: Android binds the service a moment
     * after the setting flips, and until then it would look "stopped".
     */
    private fun refreshStatusSoon() {
        refreshStatus()
        mainHandler.removeCallbacksAndMessages(null)
        mainHandler.postDelayed({ refreshStatus() }, 1_200)
    }

    /** Refresh as soon as the accessibility setting changes, even while Gestura is open. */
    private val accessibilityObserver = object : ContentObserver(mainHandler) {
        override fun onChange(selfChange: Boolean) = refreshStatusSoon()
    }

    override fun onStart() {
        super.onStart()
        contentResolver.registerContentObserver(
            Settings.Secure.getUriFor(Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES),
            false,
            accessibilityObserver,
        )
    }

    override fun onStop() {
        contentResolver.unregisterContentObserver(accessibilityObserver)
        mainHandler.removeCallbacksAndMessages(null)
        super.onStop()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(KEY_SCREEN, screen.name)
        outState.putString(KEY_FEATURE, feature.name)
    }

    @Deprecated("AppWidgetHost only reports a widget's setup screen through onActivityResult")
    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (!IslandWidgetSetup.onResult(this, requestCode, resultCode)) super.onActivityResult(requestCode, resultCode, data)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        openFeatureFrom(intent)
    }

    /** Opened from the shortcuts panel's Edit button (or similar): go straight to that page. */
    private fun openFeatureFrom(intent: Intent?) {
        val name = intent?.getStringExtra(EXTRA_FEATURE) ?: return
        val f = Feature.entries.firstOrNull { it.name == name } ?: return
        if (!Prefs.onboarded(this)) return
        feature = f
        screen = Screen.GESTURE
    }

    /** Phone and app details that make a problem report reproducible. Nothing personal. */
    private fun diagnostics(): String {
        val version = packageManager.getPackageInfo(packageName, 0).versionName
        val home = packageManager.resolveActivity(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),
            PackageManager.MATCH_DEFAULT_ONLY,
        )?.activityInfo?.packageName
        return """
            Phone: ${Build.MANUFACTURER} ${Build.MODEL}
            Android: ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})
            Gestura: $version
            Launcher: $home
            Status bar in apps: ${Prefs.statusBar(this)}, tap speed: ${Prefs.timeout(this)} ms
        """.trimIndent()
    }

    /**
     * Opens the user's email app with a pre-filled report. Gestura itself has no
     * internet access; nothing is sent unless the user sends the email.
     */
    private fun reportByEmail() {
        val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:"))
            .putExtra(Intent.EXTRA_EMAIL, arrayOf(SUPPORT_EMAIL))
            .putExtra(Intent.EXTRA_SUBJECT, getString(R.string.feedback_email_subject))
            .putExtra(Intent.EXTRA_TEXT, getString(R.string.feedback_email_body) + "\n\n---\n" + diagnostics())
        runCatching { startActivity(intent) }
            .onFailure {
                Toast.makeText(
                    this, getString(R.string.feedback_no_email, SUPPORT_EMAIL), Toast.LENGTH_LONG,
                ).show()
            }
    }

    /** Opens a pre-filled public GitHub issue in the browser. */
    private fun reportOnGitHub() {
        val body = "**What happened?**\n\n\n**What did you expect?**\n\n\n---\n" + diagnostics()
        val url = Uri.parse(ISSUES_URL).buildUpon()
            .appendQueryParameter("labels", "bug")
            .appendQueryParameter("body", body)
            .build()
        runCatching { startActivity(Intent(Intent.ACTION_VIEW, url)) }
            .onFailure { Toast.makeText(this, ISSUES_URL, Toast.LENGTH_LONG).show() }
    }

    private fun markOnboarded() {
        Prefs.state(this).edit().putBoolean(Prefs.KEY_ONBOARDED, true).apply()
    }

    /**
     * Ask for a Play rating once, after Gestura has proven itself (20 successful
     * taps). Google decides whether the dialog actually appears; this is a
     * no-op for builds not installed from Google Play.
     */
    private fun maybeAskForReview() {
        val prefs = Prefs.state(this)
        if (screen != Screen.MAIN || prefs.getBoolean(Prefs.KEY_REVIEW_ASKED, false)) return
        if (prefs.getInt(Prefs.KEY_SUCCESS_COUNT, 0) < REVIEW_AFTER_SUCCESSES) return
        prefs.edit().putBoolean(Prefs.KEY_REVIEW_ASKED, true).apply()
        val manager = ReviewManagerFactory.create(this)
        manager.requestReviewFlow().addOnCompleteListener { task ->
            if (task.isSuccessful && !isFinishing) manager.launchReviewFlow(this, task.result)
        }
    }

    private fun refreshStatus() {
        val on = AccessibilityStatus.isGesturaEnabled(this)
        status = AppStatus(
            serviceOn = on,
            serviceStopped = on && Watchdog.state(this) == Watchdog.State.STOPPED,
            conflict = AccessibilityStatus.hasConflict(this),
            homeChecked = QuickChecks.isDone(this, QuickChecks.Item.HOME),
            lockScreenChecked = QuickChecks.isDone(this, QuickChecks.Item.LOCK_SCREEN),
            drawerChecked = QuickChecks.isDone(this, QuickChecks.Item.DRAWER),
            checksDismissed = QuickChecks.isDismissed(this),
            touchExploration = getSystemService(AccessibilityManager::class.java).isTouchExplorationEnabled,
            dndAccess = ActionRunner.hasAccess(this, TapAction.Needs.DND_ACCESS),
            writeSettings = ActionRunner.hasAccess(this, TapAction.Needs.WRITE_SETTINGS),
            islandListener = com.gestura.app.island.IslandListener.granted(this),
            bluetooth = com.gestura.app.island.SystemEvents.bluetoothGranted(this),
        )
    }

    private fun askForNotifications() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        ) return
        notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    companion object {
        /** Opens Gestura on a gesture's settings page. */
        fun intentFor(context: android.content.Context, feature: Feature): Intent =
            Intent(context, MainActivity::class.java)
                .putExtra(EXTRA_FEATURE, feature.name)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    }

    private fun addTile() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        getSystemService(StatusBarManager::class.java).requestAddTileService(
            ComponentName(this, GesturaTile::class.java),
            getString(R.string.tile_label),
            Icon.createWithResource(this, R.drawable.ic_tile_lock),
            mainExecutor,
        ) { }
    }
}
