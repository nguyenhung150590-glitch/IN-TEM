package com.temgia.app

import android.graphics.*
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter

// Vẽ một tem giá thành Bitmap đen trắng, sẵn sàng để gửi cho máy in nhiệt.
object LabelRenderer {
    // Máy in nhiệt phổ biến in ở độ phân giải 203 dpi (~8 chấm/mm).
    // Dùng 576 chấm ngang (khoảng 72mm vùng in thật) để không bị cắt mép trên máy khổ 80mm.
    private const val WIDTH_DOTS = 576
    private const val DOTS_PER_MM_HEIGHT = 8

    fun render(p: Product, labelHeightMm: Int): Bitmap {
        val w = WIDTH_DOTS
        val h = labelHeightMm * DOTS_PER_MM_HEIGHT
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(Color.WHITE)

        val padX = 10f
        var y = 10f
        val maxW = w - padX * 2

        // Cỡ chữ co giãn theo khổ tem, lấy khổ 60mm làm chuẩn.
        val scale = when {
            labelHeightMm <= 40 -> 0.72f
            labelHeightMm <= 50 -> 0.86f
            else -> 1.0f
        }

        fun paint(size: Float, bold: Boolean, color: Int = Color.BLACK): TextPaint {
            val tp = TextPaint(Paint.ANTI_ALIAS_FLAG)
            tp.color = color
            tp.textSize = size * scale
            tp.typeface = Typeface.create(Typeface.SANS_SERIF, if (bold) Typeface.BOLD else Typeface.NORMAL)
            return tp
        }

        // Nhãn "KHUYẾN MẠI" + nội dung khuyến mại
        if (p.khuyenmai.isNotBlank()) {
            val tagPaint = paint(22f, true, Color.WHITE)
            val tagText = "KHUYẾN MẠI"
            val tw = tagPaint.measureText(tagText)
            val pad = 10f
            val tagRect = RectF(padX, y, padX + tw + pad * 2, y + tagPaint.textSize + pad)
            val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK }
            c.drawRoundRect(tagRect, 10f, 10f, bg)
            c.drawText(tagText, tagRect.left + pad, tagRect.bottom - pad / 2 - tagPaint.descent(), tagPaint)
            y = tagRect.bottom + 8f

            val promoPaint = paint(20f, true)
            val promo = p.khuyenmai.uppercase()
            val sl = StaticLayout.Builder.obtain(promo, 0, promo.length, promoPaint, maxW.toInt())
                .setAlignment(Layout.Alignment.ALIGN_CENTER).build()
            c.save(); c.translate(padX, y); sl.draw(c); c.restore()
            y += sl.height + 12f
        }

        // Giá: phần đầu to đậm, phần sau (đơn vị) chữ thường, giống tem gốc
        if (p.gia > 0) {
            val bigPaint = paint(62f, true)
            val smallPaint = paint(26f, false)
            val formatted = formatThousands(p.gia)
            val dot = formatted.indexOf('.')
            val bigText = if (dot < 0) formatted else formatted.substring(0, dot)
            val smallText = (if (dot < 0) "" else formatted.substring(dot)) + "đ/" + p.donvi
            val bigW = bigPaint.measureText(bigText)
            val smallW = smallPaint.measureText(smallText)
            val startX = padX + (maxW - (bigW + smallW)) / 2
            val baseline = y - bigPaint.ascent()
            c.drawText(bigText, startX, baseline, bigPaint)
            c.drawText(smallText, startX + bigW, baseline, smallPaint)
            y = baseline + bigPaint.descent() + 10f
        }

        // Giá thùng / ghi chú giá
        if (p.giathung.isNotBlank()) {
            val csPaint = paint(22f, false)
            val cw = csPaint.measureText(p.giathung)
            c.drawText(p.giathung, padX + (maxW - cw) / 2, y - csPaint.ascent(), csPaint)
            y += (csPaint.descent() - csPaint.ascent()) + 12f
        }

        // Hàng dưới: mã QR + tên sản phẩm + dòng nhỏ
        val qrSize = (13 * 8 * scale).toInt().coerceAtLeast(60)
        val qrTop = (h - qrSize - 10).toFloat().coerceAtLeast(y)
        val qrBmp = if (p.ma.isNotBlank()) makeQr(p.ma, qrSize) else null
        if (qrBmp != null) {
            c.drawBitmap(qrBmp, padX, qrTop, null)
        } else {
            val ph = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.GRAY; style = Paint.Style.STROKE; strokeWidth = 2f
            }
            c.drawRect(padX, qrTop, padX + qrSize, qrTop + qrSize, ph)
        }

        val textLeft = padX + qrSize + 12f
        val textW = (padX + maxW - textLeft).toInt().coerceAtLeast(10)
        val namePaint = paint(20f, false)
        val name = p.ten.uppercase()
        val nameLayout = StaticLayout.Builder.obtain(name, 0, name.length, namePaint, textW)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL).build()
        val notePaint = paint(12f, false)
        val noteLayout = StaticLayout.Builder.obtain(p.ghichu, 0, p.ghichu.length, notePaint, textW)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL).build()

        val blockH = nameLayout.height + 6 + noteLayout.height
        val by = (qrTop + (qrSize - blockH) / 2).coerceAtLeast(qrTop)
        c.save(); c.translate(textLeft, by); nameLayout.draw(c); c.restore()
        c.save(); c.translate(textLeft, by + nameLayout.height + 6); noteLayout.draw(c); c.restore()

        return bmp
    }

    private fun makeQr(text: String, size: Int): Bitmap? {
        return try {
            val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size)
            val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            for (x in 0 until size) for (yy in 0 until size) {
                bmp.setPixel(x, yy, if (matrix.get(x, yy)) Color.BLACK else Color.WHITE)
            }
            bmp
        } catch (e: Exception) {
            null
        }
    }

    // 7400 -> "7.400" (chấm ngăn cách hàng nghìn, kiểu Việt Nam)
    private fun formatThousands(n: Long): String {
        val s = n.toString()
        val sb = StringBuilder()
        for (i in s.indices) {
            if (i > 0 && (s.length - i) % 3 == 0) sb.append('.')
            sb.append(s[i])
        }
        return sb.toString()
    }
}
