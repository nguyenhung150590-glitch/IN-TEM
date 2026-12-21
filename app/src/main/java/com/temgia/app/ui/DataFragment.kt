package com.temgia.app.ui

import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.activity.result.contract.ActivityResultContracts
import androidx.fragment.app.Fragment
import com.temgia.app.CsvParser
import com.temgia.app.ProductStore
import com.temgia.app.databinding.FragmentDataBinding
import java.io.BufferedReader
import java.io.InputStreamReader

class DataFragment : Fragment() {
    private var _b: FragmentDataBinding? = null
    private val b get() = _b!!

    private val pickFile = registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) readUri(uri)
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _b = FragmentDataBinding.inflate(inflater, container, false)
        return b.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        b.csvText.setText(ProductStore.loadRawCsv(requireContext()).ifBlank { SAMPLE })
        b.btnPickFile.setOnClickListener { pickFile.launch("*/*") }
        b.btnLoad.setOnClickListener { load(b.csvText.text.toString()) }
        load(b.csvText.text.toString())
    }

    private fun readUri(uri: Uri) {
        try {
            val input = requireContext().contentResolver.openInputStream(uri) ?: return
            val text = BufferedReader(InputStreamReader(input)).readText()
            b.csvText.setText(text)
            load(text)
        } catch (e: Exception) {
            b.dataMsg.text = "Không đọc được file: ${e.message}"
        }
    }

    private fun load(text: String) {
        val products = CsvParser.parse(text)
        ProductStore.save(requireContext(), products, text)
        b.dataMsg.text = if (products.isNotEmpty())
            "Đã nạp ${products.size} sản phẩm. Mã: ${products.joinToString(", ") { it.ma }}"
        else "Không đọc được dữ liệu. Kiểm tra dòng tên cột (ma, ten, gia, khuyenmai, giathung, ghichu, donvi)."
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _b = null
    }

    companion object {
        private const val SAMPLE = "ma,ten,gia,khuyenmai,giathung,ghichu,donvi\n" +
            "DEMO001,SỮA DINH DƯỠNG DUTCH LADY KĐ BỊCH 180ML,7400,MUA 4 TẶNG 1; 9 TẶNG 3; 1.5 THÙNG TẶNG NỬA THÙNG,(353.000đ/TH48),K46 M3 VT2 TB4 Áp dụng: 31/08/2026 - 31/12/2026,Bịch"
    }
}
