package com.temgia.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

object ProductStore {
    private const val PREFS = "tem_gia_prefs"
    private const val KEY_PRODUCTS = "products_json"
    private const val KEY_RAW_CSV = "products_raw_csv"

    fun save(context: Context, products: List<Product>, rawCsv: String) {
        val arr = JSONArray()
        for (p in products) {
            val o = JSONObject()
            o.put("ma", p.ma); o.put("ten", p.ten); o.put("gia", p.gia)
            o.put("khuyenmai", p.khuyenmai); o.put("giathung", p.giathung)
            o.put("ghichu", p.ghichu); o.put("donvi", p.donvi)
            arr.put(o)
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_PRODUCTS, arr.toString())
            .putString(KEY_RAW_CSV, rawCsv)
            .apply()
    }

    fun loadRawCsv(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_RAW_CSV, "") ?: ""

    fun load(context: Context): List<Product> {
        val s = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_PRODUCTS, null)
            ?: return emptyList()
        val arr = JSONArray(s)
        val list = mutableListOf<Product>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            list.add(
                Product(
                    o.optString("ma"), o.optString("ten"), o.optLong("gia"),
                    o.optString("khuyenmai"), o.optString("giathung"),
                    o.optString("ghichu"),
                    o.optString("donvi").ifBlank { "Bịch" }
                )
            )
        }
        return list
    }

    fun findByCode(context: Context, code: String): Product? =
        load(context).firstOrNull { it.ma.equals(code.trim(), ignoreCase = true) }
}
