package com.temgia.app

// Đọc dữ liệu CSV. Dòng đầu là tên cột: ma, ten, gia, khuyenmai, giathung, ghichu, donvi
object CsvParser {

    fun parse(text: String): List<Product> {
        if (text.isBlank()) return emptyList()
        val firstLine = text.lineSequence().firstOrNull { it.isNotBlank() } ?: return emptyList()
        val delim = when {
            firstLine.contains('\t') -> '\t'
            firstLine.count { it == ';' } > firstLine.count { it == ',' } -> ';'
            else -> ','
        }
        val rows = splitCsv(text, delim)
        if (rows.size < 2) return emptyList()
        val header = rows[0].map { it.trim().lowercase() }
        val result = mutableListOf<Product>()
        for (r in rows.drop(1)) {
            if (r.all { it.isBlank() }) continue
            val map = HashMap<String, String>()
            for (i in header.indices) {
                map[header[i]] = r.getOrElse(i) { "" }.trim()
            }
            val ma = map["ma"] ?: continue
            if (ma.isBlank()) continue
            result.add(
                Product(
                    ma = ma,
                    ten = map["ten"] ?: "",
                    gia = (map["gia"] ?: "0").toDoubleOrNull()?.toLong() ?: 0L,
                    khuyenmai = map["khuyenmai"] ?: "",
                    giathung = map["giathung"] ?: "",
                    ghichu = map["ghichu"] ?: "",
                    donvi = (map["donvi"] ?: "").ifBlank { "Bịch" }
                )
            )
        }
        return result
    }

    private fun splitCsv(text: String, delim: Char): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        var row = mutableListOf<String>()
        val field = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (inQuotes) {
                if (c == '"') {
                    if (i + 1 < text.length && text[i + 1] == '"') {
                        field.append('"'); i++
                    } else inQuotes = false
                } else field.append(c)
            } else {
                when (c) {
                    '"' -> inQuotes = true
                    delim -> { row.add(field.toString()); field.clear() }
                    '\n', '\r' -> {
                        if (c == '\r' && i + 1 < text.length && text[i + 1] == '\n') i++
                        row.add(field.toString()); field.clear()
                        rows.add(row); row = mutableListOf()
                    }
                    else -> field.append(c)
                }
            }
            i++
        }
        row.add(field.toString())
        rows.add(row)
        return rows
    }
}
