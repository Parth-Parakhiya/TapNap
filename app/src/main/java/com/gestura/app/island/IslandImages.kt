package com.gestura.app.island

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.Icon
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap

/** Pictures for the island, scaled down once so a card never holds a full-size bitmap. */
internal object IslandImages {

    fun px(context: Context, dp: Int) = (dp * context.resources.displayMetrics.density).toInt().coerceAtLeast(1)

    fun scaled(source: Bitmap, size: Int): Bitmap? = runCatching {
        if (source.width <= size && source.height <= size) source.copy(Bitmap.Config.ARGB_8888, false)
        else Bitmap.createScaledBitmap(source, size, size, true)
    }.getOrNull()

    fun of(drawable: Drawable, size: Int): Bitmap? = runCatching {
        if (drawable is BitmapDrawable && drawable.bitmap != null) return scaled(drawable.bitmap, size)
        val b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        drawable.setBounds(0, 0, size, size)
        drawable.draw(Canvas(b))
        b
    }.getOrNull()

    fun of(context: Context, icon: Icon?, size: Int): Bitmap? =
        icon?.let { runCatching { it.loadDrawable(context) }.getOrNull() }?.let { of(it, size) }

    fun appIcon(context: Context, pkg: String, size: Int): Bitmap? = runCatching {
        of(context.packageManager.getApplicationIcon(pkg), size)
    }.getOrNull()

    fun appLabel(context: Context, pkg: String): String = runCatching {
        val pm = context.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
    }.getOrDefault(pkg)

    /** The image's most representative colour, read from a 24 px copy. */
    fun dominant(bitmap: Bitmap): Int? = runCatching {
        val small = Bitmap.createScaledBitmap(bitmap, 24, 24, true)
        val px = IntArray(24 * 24)
        small.getPixels(px, 0, 24, 0, 0, 24, 24)
        dominantColorOrNull(px)
    }.getOrNull()

    fun Bitmap.image(): ImageBitmap = asImageBitmap()

    /**
     * A cheap fingerprint of what [icon] shows, so an unchanged picture isn't scaled again on
     * every update; null when it can't be told cheaply (then it's simply made again).
     */
    fun print(context: Context, icon: Icon): Long? = runCatching {
        when (icon.type) {
            Icon.TYPE_RESOURCE -> icon.resPackage.hashCode().toLong() * 31 + icon.resId
            Icon.TYPE_URI, Icon.TYPE_URI_ADAPTIVE_BITMAP -> icon.uri.toString().hashCode().toLong()
            else -> (icon.loadDrawable(context) as? BitmapDrawable)?.bitmap?.let { bitmapPrint(it) }
        }
    }.getOrNull()

    /** Size plus a 5 x 5 grid of pixels: different pictures differ somewhere in it. */
    private fun bitmapPrint(b: Bitmap): Long {
        var h = (b.width.toLong() shl 20) xor b.height.toLong()
        for (i in 0 until 5) for (j in 0 until 5) {
            h = h * 31 + b.getPixel(b.width * (2 * i + 1) / 10, b.height * (2 * j + 1) / 10)
        }
        return h
    }
}
