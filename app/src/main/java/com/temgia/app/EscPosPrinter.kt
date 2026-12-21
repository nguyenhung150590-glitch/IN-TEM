package com.temgia.app

import android.graphics.Bitmap
import java.io.ByteArrayOutputStream
import java.net.InetSocketAddress
import java.net.Socket

// Gửi ảnh tem tới máy in nhiệt Epson (hoặc tương thích ESC/POS) qua mạng.
// PHẢI chạy trong luồng nền (không chạy trên luồng giao diện).
object EscPosPrinter {

    // Chỉ thử kết nối tới máy in, không gửi lệnh in gì cả.
    fun testConnection(ip: String, port: Int, timeoutMs: Int = 3000) {
        Socket().use { socket ->
            socket.connect(InetSocketAddress(ip, port), timeoutMs)
        }
    }

    // In thử một dòng chữ đơn giản (chỉ dùng chữ không dấu để chắc chắn máy in nào cũng hiển thị đúng).
    fun printTestLine(ip: String, port: Int, text: String = "KET NOI OK - TEM GIA APP", timeoutMs: Int = 5000) {
        Socket().use { socket ->
            socket.connect(InetSocketAddress(ip, port), timeoutMs)
            socket.soTimeout = timeoutMs
            val out = socket.getOutputStream()
            out.write(byteArrayOf(0x1B, 0x40)) // ESC @
            out.write(text.toByteArray(Charsets.US_ASCII))
            out.write(byteArrayOf(0x0A, 0x0A, 0x0A))
            out.write(byteArrayOf(0x1D, 0x56, 0x42, 0x00)) // cắt giấy
            out.flush()
        }
    }

    fun printBitmap(ip: String, port: Int, bitmap: Bitmap, copies: Int = 1, threshold: Int = 200, timeoutMs: Int = 5000) {
        Socket().use { socket ->
            socket.connect(InetSocketAddress(ip, port), timeoutMs)
            socket.soTimeout = timeoutMs
            val out = socket.getOutputStream()
            out.write(byteArrayOf(0x1B, 0x40)) // ESC @ : khởi động lại máy in
            val data = rasterBytes(bitmap, threshold)
            repeat(copies.coerceAtLeast(1)) {
                out.write(data)
                out.write(byteArrayOf(0x0A, 0x0A)) // chừa khoảng trống giữa các tem
            }
            out.write(byteArrayOf(0x1D, 0x56, 0x42, 0x00)) // GS V 66 0 : cuộn giấy rồi cắt
            out.flush()
        }
    }

    private fun rasterBytes(bitmap: Bitmap, threshold: Int): ByteArray {
        val w = bitmap.width
        val h = bitmap.height
        val widthBytes = (w + 7) / 8
        val out = ByteArrayOutputStream()
        // GS v 0 : lệnh in ảnh raster chuẩn ESC/POS
        out.write(byteArrayOf(0x1D, 0x76, 0x30, 0x00))
        out.write(widthBytes and 0xFF)
        out.write((widthBytes shr 8) and 0xFF)
        out.write(h and 0xFF)
        out.write((h shr 8) and 0xFF)
        val row = ByteArray(widthBytes)
        for (y in 0 until h) {
            row.fill(0)
            for (x in 0 until w) {
                val pixel = bitmap.getPixel(x, y)
                val r = (pixel shr 16) and 0xFF
                val g = (pixel shr 8) and 0xFF
                val b = pixel and 0xFF
                val lum = (r * 299 + g * 587 + b * 114) / 1000
                if (lum < threshold) {
                    row[x / 8] = (row[x / 8].toInt() or (0x80 shr (x % 8))).toByte()
                }
            }
            out.write(row)
        }
        return out.toByteArray()
    }
}
