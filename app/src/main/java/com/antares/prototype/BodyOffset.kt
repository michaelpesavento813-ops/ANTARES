package com.antares.prototype

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.roundToInt

internal data class BodyOffset(val region: Region, val widthPercent: Int, val heightPercent: Int) {
    init {
        require(widthPercent in -50..50 && heightPercent in -50..50) { "Enter offsets between −50 and +50." }
        require(widthPercent != 0 || heightPercent != 0) { "Enter at least one nonzero offset." }
    }

    val description: String
        get() = "${signed(widthPercent)}% width · ${signed(heightPercent)}% height"

    fun json() = JSONObject().put("region", region.json())
        .put("widthPercent", widthPercent).put("heightPercent", heightPercent)

    // The central half has the requested scale. The perimeter stays fixed.
    fun coordinate(along: Float, across: Float, percent: Int): Float {
        val distance = abs(along - 0.5f)
        val shape = minOf(distance, 0.5f - distance)
        val t = ((0.5f - abs(across - 0.5f)) * 4f).coerceIn(0f, 1f)
        val taper = t * t * (3f - 2f * t)
        val shift = shape * taper * percent / 100f
        return along + if (along < 0.5f) -shift else shift
    }

    companion object {
        const val MAX_REGIONS = 8
        fun read(data: JSONObject) = BodyOffset(Region.read(data.getJSONArray("region")),
            requireNotNull(data.get("widthPercent") as? Int), requireNotNull(data.get("heightPercent") as? Int))
        private fun signed(value: Int) = if (value > 0) "+$value" else value.toString()
    }
}

internal fun drawBodyOffsets(
    canvas: Canvas, layer: Bitmap, destination: RectF, paint: Paint, offsets: List<BodyOffset>
) {
    if (offsets.isEmpty()) {
        canvas.drawBitmap(layer, null, destination, paint)
        return
    }
    val parts = offsets.map { offset ->
        val region = offset.region
        val pixels = Rect((region.left * layer.width).roundToInt(), (region.top * layer.height).roundToInt(),
            (region.right * layer.width).roundToInt(), (region.bottom * layer.height).roundToInt())
        require(pixels.width() >= 2 && pixels.height() >= 2) { "Select a larger body area for this photograph." }
        val scaleX = destination.width() / layer.width
        val scaleY = destination.height() / layer.height
        val target = RectF(destination.left + pixels.left * scaleX, destination.top + pixels.top * scaleY,
            destination.left + pixels.right * scaleX, destination.top + pixels.bottom * scaleY)
        Triple(offset, pixels, target)
    }
    val base = canvas.save()
    try {
        parts.forEach { canvas.clipOutRect(it.third) }
        canvas.drawBitmap(layer, null, destination, paint)
    } finally { canvas.restoreToCount(base) }

    val cells = 16
    val vertices = FloatArray((cells + 1) * (cells + 1) * 2)
    for ((offset, pixels, target) in parts) {
        var index = 0
        for (row in 0..cells) for (column in 0..cells) {
            val x = column.toFloat() / cells
            val y = row.toFloat() / cells
            vertices[index++] = target.left + offset.coordinate(x, y, offset.widthPercent) * target.width()
            vertices[index++] = target.top + offset.coordinate(y, x, offset.heightPercent) * target.height()
        }
        val patch = Bitmap.createBitmap(layer, pixels.left, pixels.top, pixels.width(), pixels.height())
        val clip = canvas.save()
        try {
            canvas.clipRect(target)
            canvas.drawBitmapMesh(patch, cells, cells, vertices, 0, null, 0, paint)
        } finally {
            canvas.restoreToCount(clip)
            if (patch !== layer) patch.recycle()
        }
    }
}
