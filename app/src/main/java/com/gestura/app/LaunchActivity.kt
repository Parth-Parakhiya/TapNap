package com.gestura.app

import android.annotation.SuppressLint
import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.provider.MediaStore
import android.widget.Toast

/**
 * Invisible trampoline for actions that open another app: the camera, the
 * assistant or an app the user chose. It wakes the screen if needed and shows
 * over the lock screen, then:
 *  - camera: opens the lock-screen-safe camera while locked (like double-pressing
 *    the power button), the normal camera otherwise;
 *  - apps and the assistant: asks Android to unlock first (fingerprint, face or PIN),
 *    then opens them.
 */
@SuppressLint("CustomSplashScreen") // Not a splash screen: it shows nothing and finishes at once.
class LaunchActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        val keyguard = getSystemService(KeyguardManager::class.java)
        val locked = keyguard.isKeyguardLocked

        when (intent.getStringExtra(EXTRA_WHAT)) {
            WHAT_CAMERA -> {
                val action = if (locked && keyguard.isDeviceSecure) {
                    MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA_SECURE
                } else {
                    MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA
                }
                open(Intent(action))
                finish()
            }
            WHAT_APP, WHAT_ASSISTANT -> {
                val target = target() ?: return finish()
                if (!locked) {
                    open(target)
                    finish()
                    return
                }
                keyguard.requestDismissKeyguard(this, object : KeyguardManager.KeyguardDismissCallback() {
                    override fun onDismissSucceeded() {
                        open(target)
                        finish()
                    }

                    override fun onDismissCancelled() = finish()
                    override fun onDismissError() = finish()
                })
            }
            else -> finish()
        }
    }

    private fun target(): Intent? = when (intent.getStringExtra(EXTRA_WHAT)) {
        WHAT_APP -> intent.getStringExtra(EXTRA_PACKAGE)?.let { packageManager.getLaunchIntentForPackage(it) }
            ?: run {
                Toast.makeText(this, R.string.hud_app_missing, Toast.LENGTH_SHORT).show()
                null
            }
        WHAT_ASSISTANT -> listOf(Intent.ACTION_ASSIST, Intent.ACTION_VOICE_COMMAND)
            .map { Intent(it) }
            .firstOrNull { it.resolveActivity(packageManager) != null }
        else -> null
    }

    private fun open(target: Intent) {
        runCatching { startActivity(target.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    override fun finish() {
        super.finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
    }

    companion object {
        private const val EXTRA_WHAT = "what"
        private const val EXTRA_PACKAGE = "package"
        const val WHAT_CAMERA = "camera"
        const val WHAT_APP = "app"
        const val WHAT_ASSISTANT = "assistant"

        fun intent(context: Context, what: String, packageName: String? = null): Intent =
            Intent(context, LaunchActivity::class.java)
                .putExtra(EXTRA_WHAT, what)
                .putExtra(EXTRA_PACKAGE, packageName)
                .addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION or
                        Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS,
                )
    }
}
