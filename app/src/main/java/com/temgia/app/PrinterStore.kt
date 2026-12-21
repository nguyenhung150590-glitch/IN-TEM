package com.temgia.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class PrinterInfo(val name: String, val ip: String, val port: Int)

object PrinterStore {
    private const val PREFS = "tem_gia_prefs"
    private const val KEY_PRINTERS = "printers_json"
    private const val KEY_SELECTED = "printer_selected"
    private const val KEY_LABEL_H = "label_height_mm"

    fun loadAll(context: Context): List<PrinterInfo> {
        val s = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_PRINTERS, null)
            ?: return emptyList()
        val arr = JSONArray(s)
        val list = mutableListOf<PrinterInfo>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            list.add(PrinterInfo(o.optString("name"), o.optString("ip"), o.optInt("port", 9100)))
        }
        return list
    }

    fun saveAll(context: Context, printers: List<PrinterInfo>) {
        val arr = JSONArray()
        for (p in printers) {
            val o = JSONObject()
            o.put("name", p.name); o.put("ip", p.ip); o.put("port", p.port)
            arr.put(o)
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_PRINTERS, arr.toString()).apply()
    }

    fun selectedIndex(context: Context): Int =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(KEY_SELECTED, -1)

    fun setSelectedIndex(context: Context, index: Int) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt(KEY_SELECTED, index).apply()
    }

    fun selected(context: Context): PrinterInfo? {
        val all = loadAll(context)
        val idx = selectedIndex(context)
        return all.getOrNull(idx)
    }

    fun labelHeightMm(context: Context): Int =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(KEY_LABEL_H, 60)

    fun setLabelHeightMm(context: Context, h: Int) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt(KEY_LABEL_H, h).apply()
    }
}
