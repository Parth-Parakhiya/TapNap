package com.gestura.app

import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import kotlin.math.roundToInt

/**
 * Flashlight toggle. setTorchMode needs no camera permission. On Android 13+
 * phones whose flash supports it, the brightness can be set, and it can turn
 * itself off after a while (like Motorola's chop-chop flashlight).
 */
class Torch(context: Context) {

    private val cameras = context.getSystemService(CameraManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private val cameraId: String? = findCamera(cameras)

    /** Brightness steps the flash supports; 1 means on/off only. */
    val maxLevel: Int = maxLevel(cameras, cameraId)

    var isOn = false
        private set

    private val callback = object : CameraManager.TorchCallback() {
        override fun onTorchModeChanged(id: String, enabled: Boolean) {
            if (id != cameraId) return
            isOn = enabled
            if (!enabled) handler.removeCallbacksAndMessages(null)
        }
    }

    init {
        cameras.registerTorchCallback(callback, handler)
    }

    /**
     * @param levelPercent brightness 1–100 (ignored where not supported)
     * @param autoOffMinutes 0 = stay on
     */
    fun toggle(levelPercent: Int = 100, autoOffMinutes: Int = 0): Boolean {
        val id = cameraId ?: return false
        if (isOn) return runCatching { cameras.setTorchMode(id, false) }.isSuccess
        val ok = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && maxLevel > 1 && levelPercent < 100) {
                val level = (levelPercent / 100f * maxLevel).roundToInt().coerceIn(1, maxLevel)
                cameras.turnOnTorchWithStrengthLevel(id, level)
            } else {
                cameras.setTorchMode(id, true)
            }
        }.isSuccess
        handler.removeCallbacksAndMessages(null)
        if (ok && autoOffMinutes > 0) {
            handler.postDelayed({ runCatching { cameras.setTorchMode(id, false) } }, autoOffMinutes * 60_000L)
        }
        return ok
    }

    fun release() {
        handler.removeCallbacksAndMessages(null)
        cameras.unregisterTorchCallback(callback)
    }

    companion object {
        private fun findCamera(cameras: CameraManager): String? = runCatching {
            cameras.cameraIdList.firstOrNull { id ->
                val c = cameras.getCameraCharacteristics(id)
                c.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true &&
                    c.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
            }
        }.getOrNull()

        private fun maxLevel(cameras: CameraManager, id: String?): Int {
            if (id == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return 1
            return runCatching {
                cameras.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_STRENGTH_MAXIMUM_LEVEL)
            }.getOrNull() ?: 1
        }

        /** For the settings page: can this phone dim its flashlight? */
        fun supportsLevels(context: Context): Boolean {
            val cameras = context.getSystemService(CameraManager::class.java)
            return maxLevel(cameras, findCamera(cameras)) > 1
        }
    }
}
