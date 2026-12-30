# In Tem Giá (Android)

App Android in tem giá nhiệt Wi-Fi (cổng `9100`, lệnh ESC/POS) và in bảng giá **A4 ngang (`297×210 mm`)**, giữ nguyên toàn bộ thông số in gốc (`203 dpi`, `pw=576`, `th=190`, `bold=1`, `gap=12mm`, `cut=ON`).

## Tính năng chính
- **3 loại tem chuẩn bố cục BHX (tỷ lệ build 11, số nét sắc gọn):**
  - **Tem thường (`75×40 mm`):** Giá tách 3 phần (`189` đậm + `.000` mảnh + `đ/ĐVT` nhỏ gọn, không tô viền chồng `bold=1`), tùy chọn `Mua Thùng tiết kiệm` và dòng nghiêng giá thùng khi có nhập, mã QR, tên SP và vị trí kệ.
  - **Tem khuyến mãi (`75×50` / `75×40 mm`):** Nhãn `KHUYẾN MẠI`, thông điệp đậm (hỗ trợ 2 dòng), giá gốc gạch ngang nằm sát bên trái giá mới tỷ lệ chuẩn build 11, **giá thùng chỉnh sửa được** (`(xxx.000đ/Thùng)` + tùy chọn `Mua Thùng tiết kiệm`), mã QR và dòng vị trí + ngày áp dụng thẳng hàng.
  - **In A4 (`297×210 mm`, ngang):** Thiết kế nền trắng chữ đen tối giản, in trực tiếp qua trình in Android (`PrintManager`) hoặc lưu thành PDF nhiều trang.
- **Copy tem bằng OCR & Chụp bao bì SP (offline):**
  - **Chế độ Tem giá mẫu:** Dùng **Google ML Kit Text Recognition + Barcode Scanning** để tách chữ, giá (ghép dòng tách kiểu `33` + `.500đ/Lốc`, lọc bỏ năm `2020–2035`), giá gốc, giá thùng, thông điệp KM nhiều dòng, vị trí kệ, ngày áp dụng và mã QR. Giữ trạng thái chờ ảnh qua `SharedPreferences` + `onSaveInstanceState` để không bị văng về Trang chủ nếu Android khởi tạo lại màn hình khi mở Camera.
  - **Chế độ Bao bì SP (khi mất tem mẫu):** Lọc bỏ chữ dọc/rác ở rìa bao bì, chấm điểm ưu tiên từ khóa sản phẩm, chạm chọn chip chữ để ghép tên SP và gợi ý sản phẩm gần giống trong máy.
  - **Nút quét QR/mã vạch ngay cạnh ô `Mã SP / QR`** ở cả màn hình **OCR** và **Chi tiết sản phẩm** để gắn mã nhanh và tự nhớ cho lần sau.
- **In khi chỉ có sản phẩm (không cần tem mẫu):**
  - **Tra giá Bách Hóa Xanh ngay trong app:** Mở trình duyệt tra cứu tích hợp sẵn với 2 tab `Bách Hóa Xanh` (tìm theo tên) và `Google BHX (mã vạch)`, bật cookie/mixed-content để hiển thị đầy đủ; nút **Lấy Tên & Giá trên trang này** tự tách tên, giá bán, giá gốc, đơn vị, giá thùng/SL thùng, khuyến mãi (`ƯU ĐÃI ĐẶC BIỆT` / combo) và `product-code`.
  - **Bảng giá tổng lâu dài (`.xlsx`/`.csv`):** Nạp danh mục giá tổng vào bộ nhớ máy (`tem_master`) kèm liên kết mã vạch – mã SP.
  - **Tự động nhớ giá & mã vạch:** Mỗi khi in, lưu hoặc thêm vào hàng đợi, app tự lưu lại giá/đơn vị/giá thùng/mã vạch để lần sau quét là ra ngay.
- **Hàng đợi in nhiều loại tem:** Gom nhiều tem khác loại (Tem thường, Tem KM, A4), chỉnh riêng số lượng từng tem, tick chọn, lọc, sửa/xóa rồi bấm **In đã chọn** để gửi in 1 lần (gộp ESC/POS cho tem nhiệt + gộp PDF nhiều trang cho A4).

## Lấy file APK
Mỗi lần đẩy code lên nhánh `main`, GitHub Actions tự build và phát hành tại mục **Releases** của repo với tên file **`InTemGia.apk`**.

## Cấu trúc chính
- `app/src/main/assets/index.html` — Toàn bộ giao diện, vẽ tem (canvas), OCR parser (tem mẫu & bao bì), bộ nhớ giá tổng/tự nhớ, hàng đợi in và lệnh ESC/POS.
- `app/src/main/java/vn/temgia/app/MainActivity.java` — Cầu nối Android cho in nhiệt Wi-Fi, quét mã vạch live, OCR camera/thư viện, đọc QR từ ảnh, tra giá Bách Hóa Xanh trong app và in A4 PDF.

