# DocScan Pro

Ứng dụng quét tài liệu Android native (Kotlin + Jetpack Compose + Material 3) theo phong cách **Adobe Scan**, hoạt động **100% offline** với mô hình AI nhận diện 4 góc tài liệu, bộ lọc tăng cường trang giấy sắc nét, OCR Tiếng Việt + Tiếng Anh, tự động lưu PDF và đồng bộ nhanh lên Google Drive.

## Tải APK (Bản Release đã kiểm thử CI)

- **Tải trực tiếp APK v3.2.0:** [DocScanPro-v3.2.0-release.apk](https://github.com/cuongnm221094-a11y/DocScanPro/releases/download/v3.2.0/DocScanPro-v3.2.0-release.apk)
- **Trang phát hành (Releases):** [v3.2.0 (Latest)](https://github.com/cuongnm221094-a11y/DocScanPro/releases/latest)
- **Thông số:** `com.docscan.pro` • Android 8.0+ (`minSdk 26` → `targetSdk 35`, `arm64-v8a` & `armeabi-v7a`) • `89.89 MB` (đã tích hợp sẵn model ONNX + OCR Tiếng Việt/Anh, ký APK Signature v2/v3)
- **SHA-256:** `9f1b613f74cc0087ae233872ab20ff7f7af336840990d0a506d147d1d3509bdd`

## Tính năng chính (v3.2.0)

- **AI nhận diện 4 góc tài liệu offline (`DocAligner LCNet-100` ONNX)**:
  - Chạy trực tiếp trên máy qua ONNX Runtime (`docaligner_lcnet100.onnx`, 4.6 MB, Apache 2.0), bắt chuẩn 4 góc tài liệu ngay cả trên bàn làm việc nhiều vật cản (laptop, tai nghe, bóng đổ), kèm thuật toán CV dự phòng.
  - Màn hình xem lại ngay sau khi chụp với **kính lúp phóng đại 2.2x**, kéo chỉnh 4 góc/4 cạnh mượt mà và xem trước bộ lọc tức thì.
- **Camera tối ưu cho Android tầm trung trở lên**:
  - Pipeline 2 luồng CameraX (`Preview + ImageCapture`) mở khóa ISP Vendor **Auto / HDR** của hãng ở độ phân giải tối đa.
  - Chế độ **Camera gốc máy** (`ACTION_IMAGE_CAPTURE`) cho phép chụp bằng chính ứng dụng Camera mặc định để giữ nguyên 100% độ nét phần cứng.
  - Hỗ trợ đèn flash/torch, lưới 3×3, bù sáng EV, zoom 1x/1.5x/2x, chạm lấy nét và tự động chụp khi giữ vững.
- **Chất lượng xử lý ảnh chuẩn Adobe Scan**:
  - Thuật toán **Morphological Closing đa tỷ lệ** khử sạch bóng xám mép giấy mà không làm rỗng khối chữ/logo đậm.
  - Đường cong tương phản thích ứng đưa nền giấy về trắng tinh (`255`), chữ đen sâu sắc nét, giữ liên tục viền bảng mảnh và giữ tươi màu con dấu đỏ, chữ ký xanh, bút đánh dấu vàng.
  - 6 bộ lọc: *Tự nhiên (mặc định)*, *Tài liệu màu*, *Thang xám*, *Đen trắng*, *Bảng trắng*, *Gốc*.
- **Tự động lưu PDF & bảo mật**:
  - Mỗi tài liệu sau khi quét được tự động ghép thành file `.pdf` hoàn chỉnh và đồng bộ ra thư mục công khai `Downloads/DocScanPro`.
  - Xuất **Searchable PDF** (nhúng lớp chữ Unicode tiếng Việt tìm kiếm/bôi đen được bằng font `DejaVuSans.ttf`), hỗ trợ đặt **mật khẩu mã hóa AES-128**, hoặc xuất từng trang JPG.
- **OCR Tiếng Việt + Tiếng Anh offline**:
  - Tích hợp sẵn dữ liệu **Tesseract 5 LSTM** (`vie.traineddata`, `eng.traineddata`) kết hợp **ML Kit Latin** chế độ nhanh.
- **Cài đặt linh hoạt & Google Drive**:
  - Tùy chỉnh quy tắc đặt tên file PDF mặc định (tiền tố, ký tự ngăn cách, ngày giờ hoặc số thứ tự `001, 002...` kèm khung xem trước).
  - Tùy chọn **mặc định tải lên Google Drive** sau khi lưu PDF (mở trực tiếp hộp thoại *"Lưu vào Drive"* của ứng dụng Google Drive hoặc tải ngầm tự động qua Google Apps Script Web App).
  - Hỗ trợ giao diện Sáng / Tối / Theo hệ thống, quản lý thư mục, sắp xếp/xoay/thêm trang không phá hủy ảnh gốc.

## Điểm mới nổi bật ở phiên bản v3.2.0

### 1. Nhận diện 4 góc chuẩn Adobe Scan bằng AI offline (`DocAligner LCNet-100` ONNX)
- Tích hợp mô hình mạng nơ-ron chuyên dụng `docaligner_lcnet100.onnx` (4.6 MB, Apache 2.0) chạy trực tiếp offline qua **ONNX Runtime** trong `AiDocumentCornerDetector` và khởi tạo nền trong `DocScanApp.kt`.
- Thay vì phụ thuộc hoàn toàn vào Convex Hull/Sobel dễ bị dính cạnh laptop bạc hay hộp tai nghe đặt cạnh tờ giấy, AI dự đoán trực tiếp **4 bản đồ nhiệt (heatmap) 128×128** cho 4 góc giấy (`TL`, `TR`, `BR`, `BL`) rồi giải mã tọa độ sub-pixel quanh đỉnh chính — đạt độ tin cậy **89–91%** và khớp sát 4 góc giấy ngay cả trên bàn làm việc nhiều vật cản.
- Nâng cấp bộ dò CV dự phòng trong `DocumentEdgeDetector` (thêm *morphological opening* tách vật cản + chấm điểm tương phản trong/ngoài cạnh và độ đồng nhất 4 góc).
- Luôn chạy AI nhận diện góc trực tiếp trên **ảnh độ phân giải cao vừa chụp** trong `QuickCaptureReviewOverlay.kt` thay vì giữ khung preview cũ trước khi bấm chụp.

### 2. Chất lượng ảnh scan ngang chuẩn Adobe Scan — `DocumentFilterEngine`
- **Khử sạch bóng xám mép giấy:** Thay *dilation* một chiều diện rộng (vốn kéo vùng sáng giữa trang đè lên bóng tối ở mép giấy) bằng **Morphological Closing đa tỷ lệ** (`dilate` + `erode` bán kính hẹp bám sát đường cong ánh sáng tới tận mép giấy, chỉ dùng bù rộng cho khối logo/ảnh tối lớn để không bị rỗng ruột).
- **Nền trắng tinh `255`, chữ đen sâu sắc nét:** Đường cong tương phản thích ứng theo histogram thực tế của trang giấy kéo chữ đen bị mờ xám (trước đây ở mức ~`127`) xuống mức đen sâu ~`16–35` (tương đương Adobe Scan mức `36`) và đưa toàn bộ nền giấy về trắng tinh `255`.
- **Giữ nguyên viền bảng mảnh & màu con dấu/bút nhớ:** Làm nét viền chữ thiên tối (không tạo quầng trắng ăn mòn nét mảnh tiếng Việt hay đường kẻ bảng), giữ tươi màu con dấu đỏ, chữ ký xanh và bút đánh dấu vàng.

### 3. Sửa lỗi giao diện màn hình xem lại — `QuickCaptureReviewOverlay.kt`
- Sửa lỗi cụm nút chuyển đổi **Căn góc | Xem trước** ở góc trên phải bị ép dọc bằng cách cấp `weight(1f)` cho tiêu đề bên trái và khóa hiển thị 1 dòng gọn gàng.

## Cấu trúc mã nguồn

```text
DocScanPro/
├── .github/workflows/android-ci.yml   # GitHub Actions CI tự động test & build APK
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
│       │       ├── data/              # Room DB, AppSettings, DocumentRepository
│       │       ├── imaging/           # AiDocumentCornerDetector, DocumentEdgeDetector, DocumentFilterEngine, PerspectiveTransformer
│       │       ├── ocr/               # OcrEngine (Tesseract 5 + ML Kit)
│       │       ├── pdf/               # PdfExportEngine, GoogleDriveUploader, ShareHelper
│       │       └── ui/                # ScannerScreen, QuickCaptureReviewOverlay, HomeScreen, DocumentEditorScreen, CropScreen, SettingsScreen
│       └── test/java/com/docscan/pro/ # 17 unit tests (Robolectric + ONNX Runtime + PDFBox)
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
# Chạy toàn bộ unit test (17 tests)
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
