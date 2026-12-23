# DocScan Pro

Ứng dụng quét tài liệu Android native (Kotlin + Jetpack Compose + Material 3) theo phong cách **Adobe Scan**, hoạt động **100% offline** với AI nhận diện 4 góc tài liệu (`DocAligner LCNet-100` ONNX), chụp hàng loạt & khôi phục phiên đang dở, 9 bộ lọc hậu kỳ kèm căn thẳng chữ nghiêng, soát chữ OCR Tiếng Việt + Tiếng Anh, xuất PDF đa mức PPI / Searchable PDF / Microsoft Word (`.docx`), bộ công cụ Ghép·Tách·Xoay·Nhập PDF không suy hao và đồng bộ nhanh lên Google Drive.

## Tải APK (Bản Release đã kiểm thử CI)

- **Tải trực tiếp APK v3.3.0:** [DocScanPro-v3.3.0-release.apk](https://github.com/cuongnm221094-a11y/DocScanPro/releases/download/v3.3.0/DocScanPro-v3.3.0-release.apk)
- **Trang phát hành (Releases):** [v3.3.0 (Latest)](https://github.com/cuongnm221094-a11y/DocScanPro/releases/latest)
- **Thông số:** `com.docscan.pro` • Android 8.0+ (`minSdk 26` → `targetSdk 35`, `arm64-v8a` & `armeabi-v7a`) • `90.00 MB` (đã tích hợp sẵn model ONNX + OCR Tiếng Việt/Anh, ký APK Signature v2/v3)
- **SHA-256:** `59db8e815fc633edbdb1752a5fd82f28ce5c73a949a4c9944b54c03de13bad27`

## Tính năng chính (v3.3.0)

- **AI nhận diện 4 góc tài liệu offline (`DocAligner LCNet-100` ONNX)**:
  - Chạy trực tiếp trên máy qua ONNX Runtime (`docaligner_lcnet100.onnx`, 4.6 MB, Apache 2.0), bắt chuẩn 4 góc tài liệu ngay cả trên bàn làm việc nhiều vật cản (laptop, tai nghe, bóng đổ), kèm thuật toán CV dự phòng.
  - Màn hình xem lại ngay sau khi chụp với **kính lúp phóng đại 2.2x**, kéo chỉnh 4 góc/4 cạnh mượt mà, phóng to 2 ngón / chạm đúp và nút giữ **So với ảnh gốc (Before/After)**.
- **Chụp liên tục Hàng loạt & Khôi phục phiên đang dở**:
  - Chuyển đổi tức thì giữa chế độ chụp **Đơn** và **Hàng loạt** trên cả CameraX lẫn Camera gốc mà không bị gián đoạn giữa mỗi tấm.
  - **Draft Session Recovery (`ScanDraftManager`)**: tự động sao lưu bền vững từng trang đã chụp; nếu thoát app hoặc hệ thống tắt giữa chừng, mở lại sẽ hiện banner *"Khôi phục N ảnh đang dở"* trên cả màn hình chính và máy quét.
- **Camera tối ưu cho Android tầm trung trở lên**:
  - Pipeline 2 luồng CameraX (`Preview + ImageCapture`) mở khóa ISP Vendor **Auto / HDR** của hãng ở độ phân giải tối đa.
  - Chế độ **Camera gốc máy** (`ACTION_IMAGE_CAPTURE`) cho phép chụp bằng chính ứng dụng Camera mặc định để giữ nguyên 100% độ nét phần cứng.
  - Hỗ trợ đèn flash/torch, lưới 3×3, bù sáng EV, zoom 1x/1.5x/2x, chạm lấy nét và tự động chụp khi giữ vững.
- **Hậu kỳ chuẩn Adobe Scan + Cường độ lọc, Độ nét & Căn thẳng chữ nghiêng**:
  - Thuật toán **Morphological Closing đa tỷ lệ** khử sạch bóng xám mép giấy, đưa nền giấy về trắng tinh (`255`), giữ tươi màu con dấu đỏ, chữ ký xanh và bút đánh dấu.
  - 9 bộ lọc: *Tự nhiên (mặc định)*, *Làm sáng*, *Màu dịu*, *Tài liệu màu*, *Nét mực*, *Thang xám*, *Đen trắng*, *Bảng trắng*, *Gốc*.
  - Tùy chỉnh **Cường độ bộ lọc (`Nhẹ / Vừa / Mạnh`)**, thanh trượt **Chi tiết (Sharpness)**, nút **Đặt lại**, **Áp dụng tất cả N trang**, giữ để **So với ảnh gốc** và **Căn thẳng chữ nghiêng (Soft Deskew)**.
- **Xuất PDF đa mức PPI, Searchable PDF, Bảo mật & Microsoft Word (`.docx`)**:
  - Tự động ghép thành `.pdf` hoàn chỉnh và đồng bộ ra `Downloads/DocScanPro` với 4 mức chất lượng rõ PPI: *MAX · Giữ nét gốc*, *Ultra HD · 300 PPI*, *HD · 225 PPI*, *Tiết kiệm · 150 PPI*.
  - Xuất **Searchable PDF** (font Unicode `DejaVuSans.ttf` đầy đủ dấu tiếng Việt), đặt **mật khẩu mã hóa AES-128**, hoặc xuất từng trang JPG.
  - Xuất **Microsoft Word (`.docx`)** thuần Kotlin (0 KB thư viện phình APK) giữ nguyên dấu tiếng Việt, hỗ trợ thứ tự đọc *Tự nhận / Theo hàng bảng / Theo cột*.
- **Soát chữ OCR Tiếng Việt + Tiếng Anh offline**:
  - Tích hợp sẵn **Tesseract 5 LSTM** (`vie.traineddata`, `eng.traineddata`) kết hợp **ML Kit Latin** chế độ nhanh, kèm tùy chọn **chế độ bố cục (PSM)** và **Tiền xử lý ảnh khi đọc chữ**.
  - Màn hình **Soát chữ OCR** tích hợp ảnh trang có thể phóng to ngay phía trên khung chỉnh sửa, tự đồng bộ ngược vào Searchable PDF và xuất 1 chạm sang `.docx`.
- **Bộ công cụ PDF văn phòng không suy hao (`PdfToolsScreen`)**:
  - **Ghép PDF**: gộp nhiều file PDF từ máy hoặc từ thư viện app giữ nguyên 100% chữ vector gốc.
  - **Tách / Cắt ghép / Xoay trang**: nhập nhanh dãy trang (`1-3, 5, 8-7`) hoặc chọn, đảo thứ tự và xoay 90° trực quan từng trang; tự động **cảnh báo chữ ký số** nếu file PDF gốc có chữ ký điện tử.
  - **Nhập PDF vào máy quét**: chuyển PDF sẵn có thành trang scan để làm trắng nền, căn nghiêng, OCR hoặc đổi sang Word.
- **Cài đặt linh hoạt & Google Drive**:
  - Tùy chỉnh quy tắc đặt tên file PDF mặc định (tiền tố, ký tự ngăn cách, ngày giờ hoặc số thứ tự `001, 002...` kèm khung xem trước).
  - Tùy chọn **mặc định tải lên Google Drive** sau khi lưu PDF (hộp thoại *"Lưu vào Drive"* hoặc tải ngầm qua Google Apps Script Web App).
  - Hỗ trợ giao diện Sáng / Tối / Theo hệ thống, quản lý thư mục, Room DB migration giữ nguyên toàn bộ dữ liệu khi nâng cấp.

## Điểm mới nổi bật ở phiên bản v3.3.0

### 1. Chụp liên tục Hàng loạt & Khôi phục phiên đang dở (`ScanDraftManager`)
- Chuyển đổi tức thì giữa chế độ chụp **Đơn** và **Hàng loạt** trên cả CameraX lẫn Camera gốc mà không ngắt nhịp giữa các trang.
- Sao lưu bền vững từng trang đã duyệt vào `scan_drafts/` trong `ScanDraftManager`; khi app bị thoát hoặc hệ thống dọn nền giữa chừng, mở lại sẽ hiện banner *"Khôi phục N ảnh đang dở"* trên cả `HomeScreen` và `ScannerScreen`.
- Nâng cấp màn hình xem lại nhanh `QuickCaptureReviewOverlay.kt` với phóng to 2 ngón / chạm đúp và nút giữ **So với ảnh gốc (Before/After)**.

### 2. Hậu kỳ nâng cao: 9 bộ lọc, Cường độ, Độ nét & Căn thẳng chữ nghiêng
- Mở rộng `DocumentFilterEngine` lên **9 bộ lọc** (bổ sung *Làm sáng*, *Màu dịu*, *Nét mực*), hỗ trợ tùy chỉnh **Cường độ (`Nhẹ / Vừa / Mạnh`)** và thanh trượt **Chi tiết (Sharpness)**.
- Bổ sung **Căn thẳng chữ nghiêng (Soft Deskew)** trong `PerspectiveTransformer`, cùng các thao tác nhanh trong `DocumentEditorScreen`: **Đặt lại**, **Áp dụng tất cả N trang** và giữ **So với ảnh gốc**.

### 3. Xuất Microsoft Word (`.docx`) thuần Kotlin & PDF 4 mức PPI
- Bổ sung `DocxExportEngine` tạo file `.docx` chuẩn OOXML thuần Kotlin (0 KB thư viện ngoài) giữ trọn dấu tiếng Việt, hỗ trợ 3 chế độ thứ tự đọc (*Tự nhận / Theo hàng bảng / Theo cột*).
- Nâng cấp `PdfExportEngine` và `ExportBottomSheet` lên **4 mức chất lượng rõ PPI**: *MAX · Giữ nét gốc*, *Ultra HD · 300 PPI*, *HD · 225 PPI*, *Tiết kiệm · 150 PPI*.

### 4. Soát chữ OCR trực quan & cải thiện độ chính xác (`OcrEngine`, `OcrBottomSheet`)
- Bổ sung tùy chọn **chế độ bố cục (PSM)** và **Tiền xử lý ảnh khi đọc chữ** cho Tesseract 5 LSTM.
- Giao diện **Soát chữ OCR** mới tích hợp ảnh trang có thể phóng to ngay phía trên khung sửa chữ, tự động đồng bộ văn bản đã soát ngược vào Searchable PDF và xuất 1 chạm sang `.docx`.

### 5. Bộ công cụ PDF văn phòng không suy hao (`PdfToolsEngine`, `PdfToolsScreen`)
- **Ghép PDF** nhiều tệp giữ nguyên 100% chữ vector gốc.
- **Tách / Cắt ghép / Đảo thứ tự / Xoay 90°** trực quan từng trang hoặc nhập nhanh dãy trang (`1-3, 5, 8-7`), tự động **cảnh báo chữ ký số** nếu PDF gốc có chữ ký điện tử.
- **Nhập PDF vào máy quét** để tái xử lý làm trắng nền, căn nghiêng, OCR hoặc xuất sang Word.

### 6. Room DB v3 & Mở rộng kiểm thử tự động
- Bổ sung `MIGRATION_2_3` trong `DocScanDatabase` (thêm cột `filterIntensity`, `sharpness`) giúp nâng cấp từ v3.2.0 lên v3.3.0 giữ nguyên toàn bộ tài liệu hiện có.
- Bổ sung 5 bài kiểm thử mới trong `V33OfficeToolsTest.kt` (tổng **22 unit tests** vượt qua trên Robolectric + ONNX Runtime + PDFBox + OOXML).

## Cấu trúc mã nguồn

```text
DocScanPro/
├── .github/workflows/android-ci.yml   # GitHub Actions CI tự động test, build APK & phát hành Releases
├── app/
│   ├── build.gradle.kts               # Cấu hình Android SDK 35, Compose, CameraX, ONNX, Room, OCR, PDFBox
│   └── src/
│       ├── main/
│       │   ├── AndroidManifest.xml
│       │   ├── assets/
│       │   │   ├── fonts/DejaVuSans.ttf
│       │   │   ├── models/docaligner_lcnet100.onnx
│       │   │   └── tessdata/{vie,eng}.traineddata
│       │   └── java/com/docscan/pro/
│       │       ├── data/              # Room DB (v3 + migrations), ScanDraftManager, AppSettings, DocumentRepository
│       │       ├── imaging/           # AiDocumentCornerDetector, DocumentEdgeDetector, DocumentFilterEngine, PerspectiveTransformer
│       │       ├── ocr/               # OcrEngine (Tesseract 5 PSM + preprocessing + ML Kit)
│       │       ├── pdf/               # PdfExportEngine, DocxExportEngine, PdfToolsEngine, GoogleDriveUploader, ShareHelper
│       │       └── ui/                # ScannerScreen, QuickCaptureReviewOverlay, HomeScreen, DocumentEditorScreen, PdfToolsScreen, CropScreen, SettingsScreen
│       └── test/java/com/docscan/pro/ # 22 unit tests (Robolectric + ONNX Runtime + PDFBox + OOXML)
├── build.gradle.kts
├── settings.gradle.kts
├── gradle.properties
└── gradlew / gradlew.bat
```

## Yêu cầu & Hướng dẫn Build

- **JDK**: 17 hoặc 21
- **Android SDK**: `compileSdk = 35`, `minSdk = 26`, `targetSdk = 35`
- **Android Studio**: Ladybug (2024.2) trở lên hoặc build trực tiếp bằng dòng lệnh:

```bash
# Chạy toàn bộ unit test (22 tests)
./gradlew testDebugUnitTest

# Build file APK debug
./gradlew assembleDebug

# Build file APK release (arm64-v8a & armeabi-v7a)
./gradlew assembleRelease
```

File APK đầu ra nằm tại `app/build/outputs/apk/release/app-release.apk`.

## Ghi nhận thư viện mã nguồn mở

- [DocAligner](https://github.com/DocsaidLab/DocAligner) (`lcnet100_h_e_bifpn_256_fp32.onnx`) — Apache License 2.0
- [ONNX Runtime](https://github.com/microsoft/onnxruntime) — MIT License
- [Tesseract4Android](https://github.com/adaptech-cz/Tesseract4Android) & Tesseract OCR — Apache License 2.0
- [PDFBox-Android](https://github.com/TomRoush/PdfBox-Android) — Apache License 2.0
- AndroidX Jetpack Compose, CameraX, Room — Apache License 2.0

## Tác giả

**Nguyễn Mạnh Cường (`CườngPBM · Phiên Bản Mới`)**
- Website: [cuongpbm.com](https://cuongpbm.com)
- YouTube: [@moingaymotcuonsach-s9v](https://www.youtube.com/@moingaymotcuonsach-s9v)
- TikTok: [@cuongpbm](https://tiktok.com/@cuongpbm)
- GitHub: [cuongnm221094-a11y](https://github.com/cuongnm221094-a11y)
