package com.temgia.app.ui

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import com.temgia.app.LabelRenderer
import com.temgia.app.ScanActivity
import com.temgia.app.PrinterInfo
import com.temgia.app.PrinterStore
import com.temgia.app.EscPosPrinter
import com.temgia.app.Product
import com.temgia.app.ProductStore
import com.temgia.app.databinding.FragmentPrintBinding
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class PrintFragment : Fragment() {
    private var _b: FragmentPrintBinding? = null
    private val b get() = _b!!
    private var current: Product? = null
    private val historyLines = mutableListOf<String>()

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _b = FragmentPrintBinding.inflate(inflater, container, false)
        return b.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        b.btnFind.setOnClickListener { find() }
        b.btnScan.setOnClickListener { startScan() }
        b.btnPrint.setOnClickListener { doPrint() }
        b.btnChoosePrinter.setOnClickListener { showPrinterPicker() }
        b.btnTestConn.setOnClickListener { testConnection() }
        b.btnTestPrint.setOnClickListener { testPrint() }
        updateHistory()
        refreshPrinterCard()
    }

    override fun onResume() {
        super.onResume()
        refreshPrinterCard()
    }

    private fun refreshPrinterCard() {
        val p = PrinterStore.selected(requireContext())
        b.printerCurrent.text = if (p == null) "Chưa chọn máy in."
        else "${p.name} — ${p.ip}:${p.port}"
        b.printerStatusMsg.text = ""
    }

    // Hiện danh sách máy in đã lưu để chọn nhanh, hoặc thêm máy in mới.
    private fun showPrinterPicker() {
        val printers = PrinterStore.loadAll(requireContext())
        val items = printers.map { "${it.name} — ${it.ip}:${it.port}" }.toMutableList()
        items.add("+ Máy khác (nhập IP mới)")
        AlertDialog.Builder(requireContext())
            .setTitle("Chọn máy in")
            .setItems(items.toTypedArray()) { dialog, which ->
                dialog.dismiss()
                if (which == items.size - 1) {
                    showAddPrinterDialog()
                } else {
                    PrinterStore.setSelectedIndex(requireContext(), which)
                    refreshPrinterCard()
                }
            }
            .setNegativeButton("Đóng", null)
            .show()
    }

    // Hộp thoại thêm một máy in mới (tên, IP, cổng), sau đó tự chọn luôn máy vừa thêm.
    private fun showAddPrinterDialog() {
        val ctx = requireContext()
        val layout = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 24, 48, 0)
        }
        val inputName = EditText(ctx).apply { hint = "Tên máy in, ví dụ: Máy in quầy 1" }
        val inputIp = EditText(ctx).apply { hint = "IP máy in, ví dụ 192.168.1.100" }
        val inputPort = EditText(ctx).apply { hint = "Cổng (mặc định 9100)"; setText("9100") }
        layout.addView(inputName); layout.addView(inputIp); layout.addView(inputPort)

        AlertDialog.Builder(ctx)
            .setTitle("Thêm máy in mới")
            .setView(layout)
            .setPositiveButton("Thêm") { dialog, _ ->
                val name = inputName.text.toString().trim()
                    .ifBlank { "Máy in ${PrinterStore.loadAll(ctx).size + 1}" }
                val ip = inputIp.text.toString().trim()
                val port = inputPort.text.toString().trim().toIntOrNull() ?: 9100
                if (!ip.matches(Regex("^\\d{1,3}(\\.\\d{1,3}){3}$"))) {
                    b.printerStatusMsg.text = "IP chưa hợp lệ, chưa thêm được máy in."
                    dialog.dismiss()
                    return@setPositiveButton
                }
                val list = PrinterStore.loadAll(ctx).toMutableList()
                list.add(PrinterInfo(name, ip, port))
                PrinterStore.saveAll(ctx, list)
                PrinterStore.setSelectedIndex(ctx, list.size - 1)
                refreshPrinterCard()
                dialog.dismiss()
            }
            .setNegativeButton("Hủy", null)
            .show()
    }

    private fun testConnection() {
        val printer = PrinterStore.selected(requireContext())
        if (printer == null) { b.printerStatusMsg.text = "Chưa chọn máy in."; return }
        b.printerStatusMsg.text = "Đang kiểm tra..."
        CoroutineScope(Dispatchers.Main).launch {
            var error: String? = null
            withContext(Dispatchers.IO) {
                try { EscPosPrinter.testConnection(printer.ip, printer.port) }
                catch (e: Exception) { error = e.message ?: "Lỗi không xác định" }
            }
            if (_b == null) return@launch
            b.printerStatusMsg.text = if (error == null)
                "Kết nối được máy in ${printer.ip}."
            else "Không kết nối được: $error"
        }
    }

    private fun testPrint() {
        val printer = PrinterStore.selected(requireContext())
        if (printer == null) { b.printerStatusMsg.text = "Chưa chọn máy in."; return }
        b.printerStatusMsg.text = "Đang gửi..."
        CoroutineScope(Dispatchers.Main).launch {
            var error: String? = null
            withContext(Dispatchers.IO) {
                try { EscPosPrinter.printTestLine(printer.ip, printer.port) }
                catch (e: Exception) { error = e.message ?: "Lỗi không xác định" }
            }
            if (_b == null) return@launch
            b.printerStatusMsg.text = if (error == null)
                "Đã in thử tới ${printer.ip}."
            else "Không in được: $error"
        }
    }

    private val scanLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val value = result.data?.getStringExtra(ScanActivity.EXTRA_RESULT)
            if (!value.isNullOrBlank() && _b != null) {
                b.inputCode.setText(value)
                find()
            }
        }
    }

    private val cameraPermLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) scanLauncher.launch(Intent(requireContext(), ScanActivity::class.java))
        else if (_b != null) b.msg.text = "Cần cho phép dùng camera để quét mã."
    }

    private fun startScan() {
        val ctx = requireContext()
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            scanLauncher.launch(Intent(ctx, ScanActivity::class.java))
        } else {
            cameraPermLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    private fun find() {
        val code = b.inputCode.text.toString().trim()
        if (code.isBlank()) {
            b.msg.text = "Hãy nhập hoặc quét mã."
            return
        }
        val p = ProductStore.findByCode(requireContext(), code)
        if (p == null) {
            b.msg.text = "Không tìm thấy mã này trong dữ liệu."
            b.resultCard.visibility = View.GONE
            current = null
            return
        }
        b.msg.text = ""
        current = p
        showPreview(p)
    }

    private fun showPreview(p: Product) {
        b.resultCard.visibility = View.VISIBLE
        val h = PrinterStore.labelHeightMm(requireContext())
        val bmp: Bitmap = LabelRenderer.render(p, h)
        b.labelPreview.setImageBitmap(bmp)
        b.printMsg.text = ""
    }

    private fun doPrint() {
        val p = current ?: return
        val printer = PrinterStore.selected(requireContext())
        if (printer == null || printer.ip.isBlank()) {
            b.printMsg.text = "Chưa chọn máy in có IP ở tab Cài đặt."
            return
        }
        val qty = b.inputQty.text.toString().toIntOrNull()?.coerceAtLeast(1) ?: 1
        val h = PrinterStore.labelHeightMm(requireContext())
        val bmp = LabelRenderer.render(p, h)
        b.printMsg.text = "Đang gửi..."
        CoroutineScope(Dispatchers.Main).launch {
            var error: String? = null
            withContext(Dispatchers.IO) {
                try {
                    EscPosPrinter.printBitmap(printer.ip, printer.port, bmp, qty)
                } catch (e: Exception) {
                    error = e.message ?: "Lỗi không xác định"
                }
            }
            if (_b == null) return@launch
            if (error == null) {
                b.printMsg.text = "Đã in $qty tem tới ${printer.name} (${printer.ip})."
                historyLines.add(0, "$qty tem – ${p.ten} → ${printer.name}")
                updateHistory()
            } else {
                b.printMsg.text = "Không in được: $error"
            }
        }
    }

    private fun updateHistory() {
        b.history.text = if (historyLines.isEmpty()) "Chưa in tem nào." else historyLines.joinToString("\n")
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _b = null
    }
}
