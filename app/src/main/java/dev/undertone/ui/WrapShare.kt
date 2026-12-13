package dev.undertone.ui

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.core.content.FileProvider
import dev.undertone.R
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal suspend fun shareWrap(context: Context, year: Int, lines: List<String>) {
    val uri = withContext(Dispatchers.IO) {
        val folder = File(context.cacheDir, "wrap-share").apply { mkdirs() }
        val expiry = System.currentTimeMillis() - 24 * 60 * 60 * 1000
        folder.listFiles()?.filter { it.lastModified() < expiry }?.forEach { it.delete() }
        val file = File.createTempFile("undertone-$year-", ".png", folder)
        val bitmap = Bitmap.createBitmap(864, 1080, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(bitmap)
            canvas.drawColor(Color.rgb(19, 45, 37))
            context.getDrawable(R.drawable.undertone_wrap_rings)?.apply {
                alpha = 110
                setBounds(80, 120, 1010, 1050)
                draw(canvas)
            }
            context.getDrawable(R.drawable.ic_undertone_mark)?.apply {
                setBounds(31, 20, 200, 189)
                draw(canvas)
            }
            var y = 165f
            lines.forEachIndexed { index, line ->
                val paint = TextPaint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                    color = if (index == 0) Color.WHITE else Color.rgb(220, 236, 207)
                    textSize = if (index == 0) 76f else 40f
                    typeface = if (index == 0) Typeface.create("serif", Typeface.BOLD) else Typeface.DEFAULT
                }
                val layout = StaticLayout.Builder.obtain(line, 0, line.length, paint, 736)
                    .setAlignment(Layout.Alignment.ALIGN_NORMAL).setMaxLines(2)
                    .setEllipsize(android.text.TextUtils.TruncateAt.END).build()
                canvas.save()
                canvas.translate(64f, y)
                layout.draw(canvas)
                canvas.restore()
                y += layout.height + 24f
            }
            file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        } catch (error: Exception) {
            file.delete()
            throw error
        } finally {
            bitmap.recycle()
        }
        FileProvider.getUriForFile(context, "${context.packageName}.updates", file)
    }
    val intent = Intent(Intent.ACTION_SEND).setType("image/png")
        .putExtra(Intent.EXTRA_STREAM, uri)
        .putExtra(Intent.EXTRA_TEXT, lines.joinToString("\n"))
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    intent.clipData = ClipData.newUri(context.contentResolver, "Undertone Wrap", uri)
    context.startActivity(Intent.createChooser(intent, "Share Undertone Wrap"))
}
