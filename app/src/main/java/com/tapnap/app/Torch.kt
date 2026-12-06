package com.tapnap.app

import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.os.Handler
import android.os.Looper

/** Flashlight toggle. setTorchMode needs no camera permission. */
class Torch(context: Context) {

    private val cameras = context.getSystemService(CameraManager::class.java)
    private val cameraId: String? = runCatching {
        cameras.cameraIdList.firstOrNull { id ->
            val c = cameras.getCameraCharacteristics(id)
            c.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true &&
                c.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
        }
    }.getOrNull()

    private var isOn = false

    private val callback = object : CameraManager.TorchCallback() {
        override fun onTorchModeChanged(id: String, enabled: Boolean) {
            if (id == cameraId) isOn = enabled
        }
    }

    init {
        cameras.registerTorchCallback(callback, Handler(Looper.getMainLooper()))
    }

    fun toggle(): Boolean {
        val id = cameraId ?: return false
        return runCatching { cameras.setTorchMode(id, !isOn) }.isSuccess
    }

    fun release() {
        cameras.unregisterTorchCallback(callback)
    }
}
