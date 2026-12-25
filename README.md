# Camera AI

Ứng dụng camera Android chạy hoàn toàn trên máy: chọn tiêu cự, chỉnh tay, chụp RAW, chân dung xóa phông, chụp đêm, HDR, chụp hành động, phơi sáng dài, 14 kỹ năng chụp có hướng dẫn góc máy, chế độ AI (tự hiện dáng hợp cảnh khi thấy người và góc máy khi không có người, 25 dáng, dẫn độ cao máy, khoảng cách, tiêu cự; chụp xong có vài bản AI để chọn), khung ngắm toàn màn hình với 9 tỉ lệ ảnh, 21 màu phim và máy cơ, gợi ý căn góc, khung ký ảnh tự chọn nội dung, cân bằng trắng theo độ K, scan tài liệu và thẻ, ký tên lên bản scan, đọc chữ tiếng Việt và xuất ra Word, làm nét vật thể mờ. Ứng dụng không xin quyền Internet.

## Cấu trúc

- `imaging/`: xử lý ảnh bằng OpenCV và ONNX Runtime. Không phụ thuộc Android nên kiểm thử được trên máy tính.
- `app/`: giao diện Compose, CameraX, lưu ảnh và PDF.
- `tools/export_deblur.py`: tạo lại `app/src/main/assets/deblur.onnx`.

## Gợi ý trong chế độ AI

Không có gì tự xảy ra: người dùng chọn một gợi ý, app chỉ dẫn tới đó.

- `Place.kt` nhận ra nơi chụp bằng TinyCLIP. `place_words.bin` là phần chữ đã tính sẵn cho từng nơi, theo thứ tự của `Place`.
- `Ideas.kt` giữ danh sách dáng (nơi hợp, độ cao máy, tiêu cự). `Surveyor` tính độ cao máy và khoảng cách từ các khớp người (`Body.kt`, RTMPose) cùng độ nghiêng của máy. `IdeaCoach` nhắc từng bước.
- `Proposer.kt` quyết định lúc nào hiện dáng hay góc nào: theo số người, nơi chụp, đang ngồi hay đứng; giữ nguyên lựa chọn của người dùng.
- Hình dáng mẫu nằm trong `poses.txt`, do `tools/draw_poses.py` vẽ từ `tools/poses_def.py`.
- Khi bật "Tìm khung đẹp hơn", `Composer.kt` chấm bố cục bằng mạng GAIC, `Framer` thêm luật về chủ thể, `Director.kt` dẫn tới khung đó. Màn hình chỉnh ảnh dùng cùng cách này để đưa ra vài bản cho người dùng chọn.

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
| `body.onnx` | Tìm khớp người (RTMPose-t) | open-mmlab/mmpose, bản ONNX ở pocketpose/onnx-models | Apache 2.0 |
| `place.onnx` | Nhận ra nơi chụp (TinyCLIP ViT-8M/16, phần ảnh, int8) | wkcn/TinyCLIP, bản ONNX ở onnx-community | MIT |
| `frame_body.onnx`, `frame_head.onnx` | Chấm bố cục (GAIC của Zeng và cộng sự, CVPR 2019; đã đổi sang ONNX) | lih627/Grid-Anchor-based-Image-Cropping-Pytorch | MIT |
| `deblur.onnx` | Làm nét (NAFNet) | opencv/deblurring_nafnet | MIT |
| `tessdata/vie.traineddata` | Đọc chữ (Tesseract) | tesseract-ocr/tessdata_fast | Apache 2.0 |
| `depth.onnx` | Đo độ sâu để xóa phông (Depth Anything V2 Small, int8) | onnx-community/depth-anything-v2-small | Apache 2.0 |
