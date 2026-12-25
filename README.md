# Camera AI

Ứng dụng camera Android chạy hoàn toàn trên máy: chọn tiêu cự, chỉnh tay, chụp RAW, chân dung xóa phông, chụp đêm, HDR, chụp hành động, phơi sáng dài, 14 kỹ năng chụp có hướng dẫn góc máy, chế độ AI (chấm bố cục, dẫn tới khung đẹp nhất, gợi ý góc và tiêu cự, tự ghép HDR hoặc ảnh đêm, chụp xong tự cân thẳng và chỉnh màu), khung ngắm toàn màn hình với 9 tỉ lệ ảnh, 21 màu phim và máy cơ, gợi ý căn góc, khung ký ảnh tự chọn nội dung, cân bằng trắng theo độ K, scan tài liệu và thẻ, ký tên lên bản scan, đọc chữ tiếng Việt và xuất ra Word, làm nét vật thể mờ. Ứng dụng không xin quyền Internet.

## Cấu trúc

- `imaging/`: xử lý ảnh bằng OpenCV và ONNX Runtime. Không phụ thuộc Android nên kiểm thử được trên máy tính.
- `app/`: giao diện Compose, CameraX, lưu ảnh và PDF.
- `tools/export_deblur.py`: tạo lại `app/src/main/assets/deblur.onnx`.

## Gợi ý khung hình

`Composer.kt` chấm điểm bố cục bằng mạng GAIC, `Framer` thêm luật về chủ thể (không cắt đầu, chân), `Director.kt` chốt một khung khi máy giữ yên rồi bám theo cảnh cho tới khi người dùng đưa máy tới đó.

## Kỹ năng chụp

`Skills.kt` giữ dữ liệu của từng kỹ năng (chế độ, màu, tiêu cự, góc máy, khung mẫu), lời hướng dẫn nằm trong `res/values/skills.xml`, còn `Skill.kt` trong `:imaging` so cảnh đang ngắm với góc đã chọn. Muốn thêm kỹ năng thì thêm một mục vào `SkillId` và một mục cùng thứ tự vào `SKILLS`.

## Biên dịch

Cần JDK 21 và Android SDK 37.1.

    ./gradlew :imaging:test :app:testDebugUnitTest
    ./gradlew :app:assembleRelease

Ảnh chụp từng màn hình nằm trong `app/build/screens`. Bản release hiện ký bằng khóa debug; cần khóa riêng trước khi đưa lên Google Play.

## Mô hình

| Tệp | Việc | Nguồn | Giấy phép |
| --- | --- | --- | --- |
| `yolox_nano.onnx` | Nhận diện vật thể | Megvii-BaseDetection/YOLOX | Apache 2.0 |
| `frame_body.onnx`, `frame_head.onnx` | Chấm bố cục (GAIC, MobileNetV2), đổi sang ONNX từ lih627/Grid-Anchor-based-Image-Cropping-Pytorch | Zeng và cộng sự, CVPR 2019 | MIT |
| `deblur.onnx` | Làm nét (NAFNet) | opencv/deblurring_nafnet | MIT |
| `tessdata/vie.traineddata` | Đọc chữ (Tesseract) | tesseract-ocr/tessdata_fast | Apache 2.0 |
| `depth.onnx` | Đo độ sâu để xóa phông (Depth Anything V2 Small, int8) | onnx-community/depth-anything-v2-small | Apache 2.0 |
