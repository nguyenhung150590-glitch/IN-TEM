package com.temgia.app.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.fragment.app.Fragment
import com.temgia.app.PrinterInfo
import com.temgia.app.PrinterStore
import com.temgia.app.databinding.FragmentSettingsBinding

class SettingsFragment : Fragment() {
    private var _b: FragmentSettingsBinding? = null
    private val b get() = _b!!

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _b = FragmentSettingsBinding.inflate(inflater, container, false)
        return b.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        b.sizeGroup.setOnCheckedChangeListener { _, checkedId ->
            val h = when (checkedId) {
                b.size40.id -> 40
                b.size50.id -> 50
                else -> 60
            }
            PrinterStore.setLabelHeightMm(requireContext(), h)
        }
        when (PrinterStore.labelHeightMm(requireContext())) {
            40 -> b.size40.isChecked = true
            50 -> b.size50.isChecked = true
            else -> b.size60.isChecked = true
        }

        b.btnAddPrinter.setOnClickListener { addPrinter() }
        renderPrinters()
    }

    private fun addPrinter() {
        val name = b.inputName.text.toString().trim()
            .ifBlank { "Máy in ${PrinterStore.loadAll(requireContext()).size + 1}" }
        val ip = b.inputIp.text.toString().trim()
        val port = b.inputPort.text.toString().trim().toIntOrNull() ?: 9100
        if (!ip.matches(Regex("^\\d{1,3}(\\.\\d{1,3}){3}$"))) {
            b.settingsMsg.text = "IP chưa hợp lệ. Ví dụ đúng: 192.168.1.100"
            return
        }
        val list = PrinterStore.loadAll(requireContext()).toMutableList()
        list.add(PrinterInfo(name, ip, port))
        PrinterStore.saveAll(requireContext(), list)
        PrinterStore.setSelectedIndex(requireContext(), list.size - 1)
        b.inputName.text.clear(); b.inputIp.text.clear(); b.inputPort.setText("9100")
        b.settingsMsg.text = "Đã thêm máy in \"$name\"."
        renderPrinters()
    }

    private fun renderPrinters() {
        b.printerList.removeAllViews()
        val list = PrinterStore.loadAll(requireContext())
        val selected = PrinterStore.selectedIndex(requireContext())
        if (list.isEmpty()) {
            val tv = TextView(requireContext())
            tv.text = "Chưa có máy in nào."
            b.printerList.addView(tv)
            return
        }
        list.forEachIndexed { index, p ->
            val row = LinearLayout(requireContext())
            row.orientation = LinearLayout.HORIZONTAL
            row.setPadding(0, 12, 0, 12)

            val tv = TextView(requireContext())
            tv.text = (if (index == selected) "✓ " else "") + "${p.name} — ${p.ip}:${p.port}"
            tv.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            row.addView(tv)

            val btnSelect = Button(requireContext())
            btnSelect.text = "Chọn"
            btnSelect.setOnClickListener {
                PrinterStore.setSelectedIndex(requireContext(), index)
                renderPrinters()
            }
            row.addView(btnSelect)

            val btnDel = Button(requireContext())
            btnDel.text = "Xóa"
            btnDel.setOnClickListener {
                val mutable = PrinterStore.loadAll(requireContext()).toMutableList()
                mutable.removeAt(index)
                PrinterStore.saveAll(requireContext(), mutable)
                if (PrinterStore.selectedIndex(requireContext()) == index) {
                    PrinterStore.setSelectedIndex(requireContext(), -1)
                }
                renderPrinters()
            }
            row.addView(btnDel)

            b.printerList.addView(row)
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _b = null
    }
}
