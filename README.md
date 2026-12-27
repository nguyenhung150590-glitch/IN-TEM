# In Tem Giá (Android)

App Android in tem giá nhiệt Wi-Fi (cổng `9100`, lệnh ESC/POS) và in bảng giá **A4 ngang (`297×210 mm`)**, giữ nguyên toàn bộ thông số in gốc (`203 dpi`, `pw=576`, `th=190`, `bold=1`, `gap=12mm`, `cut=ON`).

## Tính năng chính
- **3 loại tem:**
  - **Tem thường (`75×40 mm`):** Giá tách lớn–nhỏ, `Mua Thùng tiết kiệm`, dòng nghiêng giá thùng, mã QR, tên SP và vị trí kệ.
  - **Tem khuyến mãi (`75×50` / `75×40 mm`):** Nhãn `KHUYẾN MẠI`, thông điệp đậm, giá bán, **giá thùng chỉnh sửa được** (`(xxx.000đ/Thùng)` + tùy chọn `Mua Thùng tiết kiệm`), mã QR và dòng vị trí + ngày áp dụng thẳng hàng bên phải QR.
  - **In A4 (`297×210 mm`, ngang):** Thiết kế nền trắng chữ đen tối giản, in trực tiếp qua trình in Android (`PrintManager`) hoặc lưu thành PDF nhiều trang.
- **Copy tem bằng OCR (offline):** Chụp ảnh bằng camera hoặc chọn ảnh từ thư viện, dùng **Google ML Kit Text Recognition + Barcode Scanning** để tách chữ, giá, giá thùng, thông điệp KM, vị trí kệ, ngày áp dụng và mã QR vào ô chỉnh sửa được. Nếu trùng mã SP trong danh sách, app tự lấy đúng tên tiếng Việt có dấu.
- **Hàng đợi in nhiều loại tem:** Gom nhiều tem khác loại (Tem thường, Tem KM, A4), chỉnh riêng số lượng từng tem, tick chọn, lọc, sửa/xóa rồi bấm **In đã chọn** để gửi in 1 lần (gộp ESC/POS cho tem nhiệt + gộp PDF nhiều trang cho A4).

## Lấy file APK
Mỗi lần đẩy code lên nhánh `main`, GitHub Actions tự build và phát hành tại mục **Releases** của repo với tên file **`InTemGia.apk`**.

## Cấu trúc chính
- `app/src/main/assets/index.html` — Toàn bộ giao diện, vẽ tem (canvas), OCR parser, hàng đợi in và lệnh ESC/POS.
- `app/src/main/java/vn/temgia/app/MainActivity.java` — Cầu nối Android cho in nhiệt Wi-Fi, quét mã vạch live, OCR camera/thư viện, đọc QR từ ảnh và in A4 PDF.
