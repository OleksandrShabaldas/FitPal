package com.fitpal.app.ui.component

import android.app.WallpaperManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.os.Build
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.res.ResourcesCompat
import com.fitpal.app.R
import com.fitpal.app.ui.theme.Cream
import com.fitpal.app.ui.theme.CreamMuted
import com.fitpal.app.ui.theme.GoldLight
import com.fitpal.app.ui.theme.LookState

/**
 * The lock-screen picture (spec 21; the user's rule: suggested rarely and only as an option, when the coach picked a phone
 * cue). Drawn on the phone in the current look's colours — the habit in the middle, a small "Your new habit · FitPal"
 * under it — and set as the lock screen only after the person confirms. Nothing online.
 */
object HabitLockScreen {

    fun render(context: Context, text: String): Bitmap {
        val dm = context.resources.displayMetrics
        val w = dm.widthPixels.coerceAtLeast(720)
        val h = dm.heightPixels.coerceAtLeast(1280)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val light = LookState.look.isLight
        val top = if (light) 0xFFF6EEE3.toInt() else 0xFF2C1D15.toInt()
        val bottom = if (light) 0xFFE9DCCB.toInt() else 0xFF120D0A.toInt()
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), Paint().apply { shader = LinearGradient(0f, 0f, 0f, h.toFloat(), top, bottom, Shader.TileMode.CLAMP) })
        val glow = GoldLight.toArgb()
        c.drawCircle(w * 0.85f, h * 0.05f, w * 0.9f, Paint().apply {
            shader = RadialGradient(w * 0.85f, h * 0.05f, w * 0.9f, (glow and 0x00FFFFFF) or (0x4D shl 24), glow and 0x00FFFFFF, Shader.TileMode.CLAMP)
        })
        val serif = runCatching { ResourcesCompat.getFont(context, R.font.fraunces_variable) }.getOrNull()
        val body = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Cream.toArgb(); textSize = w * 0.062f; typeface = serif
        }
        val margin = (w * 0.14f).toInt()
        val width = w - 2 * margin
        val layout = if (Build.VERSION.SDK_INT >= 23) {
            StaticLayout.Builder.obtain(text, 0, text.length, body, width).setAlignment(Layout.Alignment.ALIGN_CENTER).setLineSpacing(0f, 1.15f).build()
        } else {
            @Suppress("DEPRECATION") StaticLayout(text, body, width, Layout.Alignment.ALIGN_CENTER, 1.15f, 0f, false)
        }
        // Below the clock, above the unlock area.
        val y = h * 0.56f - layout.height / 2f
        c.save(); c.translate(margin.toFloat(), y); layout.draw(c); c.restore()
        val small = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = CreamMuted.toArgb(); textSize = w * 0.03f; textAlign = Paint.Align.CENTER; letterSpacing = 0.08f
        }
        c.drawText("YOUR NEW HABIT · FITPAL", w / 2f, y + layout.height + w * 0.08f, small)
        return bmp
    }

    /** Sets [bitmap] as the lock screen only. False when the phone refused. */
    fun apply(context: Context, bitmap: Bitmap): Boolean = runCatching {
        val wm = WallpaperManager.getInstance(context)
        if (Build.VERSION.SDK_INT >= 24) wm.setBitmap(bitmap, null, true, WallpaperManager.FLAG_LOCK) else wm.setBitmap(bitmap)
        true
    }.getOrDefault(false)
}
