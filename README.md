# Camera AI

Ứng dụng camera Android chạy hoàn toàn trên máy: chọn tiêu cự, chỉnh tay, chụp RAW, chân dung xóa phông, chụp đêm, chế độ AI (góc chụp, tiêu cự, màu), 21 màu phim và máy cơ, gợi ý căn góc, scan tài liệu và thẻ, đọc chữ tiếng Việt, làm nét vật thể mờ. Ứng dụng không xin quyền Internet.

## Cấu trúc

- `imaging/`: xử lý ảnh bằng OpenCV và ONNX Runtime. Không phụ thuộc Android nên kiểm thử được trên máy tính.
- `app/`: giao diện Compose, CameraX, lưu ảnh và PDF.
- `tools/export_deblur.py`: tạo lại `app/src/main/assets/deblur.onnx`.

## Biên dịch

Cần JDK 21 và Android SDK 37.1.

    ./gradlew :imaging:test :app:testDebugUnitTest
    ./gradlew :app:assembleRelease

Ảnh chụp từng màn hình nằm trong `app/build/screens`. Bản release hiện ký bằng khóa debug; cần khóa riêng trước khi đưa lên Google Play.

## Mô hình

| Tệp | Việc | Nguồn | Giấy phép |
| --- | --- | --- | --- |
| `yolox_nano.onnx` | Nhận diện vật thể | Megvii-BaseDetection/YOLOX | Apache 2.0 |
| `deblur.onnx` | Làm nét (NAFNet) | opencv/deblurring_nafnet | MIT |
| `tessdata/vie.traineddata` | Đọc chữ (Tesseract) | tesseract-ocr/tessdata_fast | Apache 2.0 |
| `depth.onnx` | Đo độ sâu để xóa phông (Depth Anything V2 Small, int8) | onnx-community/depth-anything-v2-small | Apache 2.0 |
