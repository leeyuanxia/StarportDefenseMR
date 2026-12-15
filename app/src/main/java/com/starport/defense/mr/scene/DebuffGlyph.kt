package com.starport.defense.mr.scene

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import com.starport.defense.mr.domain.model.EnemyDebuff

/** Drawn once per kind for all enemies. Durations and stacks live on the status
 * ribbon so existing tabletop textures never have to be re-uploaded. */
internal fun debuffGlyph(kind: EnemyDebuff): Bitmap {
    val bitmap = Bitmap.createBitmap(128, 76, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    paint.color = 0xFA090F20.toInt()
    canvas.drawRoundRect(2f, 2f, 126f, 74f, 15f, 15f, paint)
    paint.style = Paint.Style.STROKE
    paint.strokeWidth = 3f
    paint.color = kind.tint.toInt()
    canvas.drawRoundRect(2f, 2f, 126f, 74f, 15f, 15f, paint)
    paint.style = Paint.Style.FILL
    paint.typeface = Typeface.DEFAULT_BOLD
    paint.textAlign = Paint.Align.CENTER
    paint.textSize = 52f
    canvas.drawText(kind.label, 64f, 38f - (paint.ascent() + paint.descent()) * 0.5f, paint)
    return bitmap
}
