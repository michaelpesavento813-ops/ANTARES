package com.antares.prototype

import android.graphics.Bitmap
import android.graphics.Rect
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.framework.image.MPImage

/** Give MediaPipe a disposable bitmap. A full-size crop can alias the caller's bitmap. */
internal inline fun <T> Bitmap.withInferenceImage(area: Rect? = null, run: (MPImage) -> T): T {
    val crop = area?.let { Bitmap.createBitmap(this, it.left, it.top, it.width(), it.height()) } ?: this
    val owned = if (crop === this) checkNotNull(copy(Bitmap.Config.ARGB_8888, false)) else crop
    try {
        return BitmapImageBuilder(owned).build().use(run)
    } finally {
        if (!owned.isRecycled) owned.recycle()
    }
}
