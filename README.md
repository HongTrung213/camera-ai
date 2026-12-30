# Camera AI

Ứng dụng camera Android chạy hoàn toàn trên máy: chọn tiêu cự, chỉnh tay, chụp RAW, chân dung xóa phông, chụp đêm, HDR, chụp hành động, phơi sáng dài, 14 kỹ năng chụp có hướng dẫn góc máy, chế độ AI (tự hiện dáng hợp cảnh khi thấy người và góc máy khi không có người, 25 dáng, dẫn độ cao máy, khoảng cách, tiêu cự; chụp xong có vài bản AI để chọn), khung ngắm toàn màn hình với 9 tỉ lệ ảnh, 21 màu phim và máy cơ, gợi ý căn góc, khung ký ảnh tự chọn nội dung, cân bằng trắng theo độ K, scan tài liệu và thẻ, ký tên lên bản scan, đọc chữ tiếng Việt và xuất ra Word, làm nét vật thể mờ, thư viện ảnh trong app (xem, xóa, lọc và tìm theo nội dung, dọn ảnh mờ, ghép ảnh), nhận ra cảnh đang ngắm và đọc mã QR. Ứng dụng không xin quyền Internet.

## Cấu trúc

- `imaging/`: xử lý ảnh bằng OpenCV và ONNX Runtime. Không phụ thuộc Android nên kiểm thử được trên máy tính.
- `app/`: giao diện Compose, CameraX, lưu ảnh và PDF.
- `tools/export_deblur.py`: tạo lại `app/src/main/assets/deblur.onnx`.
- `tools/train_scenes.py`: tạo lại `app/src/main/assets/scenes.bin`.

## Gợi ý trong chế độ AI

Không có gì tự xảy ra: người dùng chọn một gợi ý, app chỉ dẫn tới đó.

- `Place.kt` nhận ra nơi chụp bằng TinyCLIP. `place_words.bin` là phần chữ đã tính sẵn cho từng nơi, theo thứ tự của `Place`.
- `Ideas.kt` giữ danh sách dáng (nơi hợp, độ cao máy, tiêu cự). `Surveyor` tính độ cao máy và khoảng cách từ các khớp người (`Body.kt`, RTMPose) cùng độ nghiêng của máy. `IdeaCoach` nhắc từng bước.
- `Proposer.kt` quyết định lúc nào hiện dáng nào: theo số người, nơi chụp, đang ngồi hay đứng; giữ nguyên lựa chọn của người dùng. Dáng và góc có công tắc riêng (`aiPoses`, `aiAngles`).
- Viền dáng (`poses.txt`) và hình mẫu không lộ mặt (`poses/*.webp`) do `tools/trace_poses.py` tạo từ ảnh người thật trong bộ PD12M (phạm vi công cộng/CC0). Mã ảnh gốc của từng dáng nằm trong bảng `POSES`. Lời hướng dẫn dựa theo bài dạy tạo dáng của Canon, PetaPixel và SLR Lounge.
- `Vantage.kt` giữ chỗ đứng, độ cao máy và tiêu cự hợp với từng nơi khi chụp cảnh không có người. Nội dung dựa theo hướng dẫn chụp phong cảnh của Canon, Sony và National Geographic; lời nằm trong `ideas.xml` (`view_*`).
- Gợi ý góc: `Scout.kt` tìm chủ thể (YOLOX, thêm U2-Net cho hoa, cây, đồ vật không có tên) rồi dựng các khung theo từng ý chụp: vào giữa, lệch 1/3, lấy lớn chủ thể; cảnh không có chủ thể thì ngửa hoặc chúc máy để đường chân trời ở 1/3 (nghiêng về phía trời hay đất, bên nào nhiều màu và chi tiết hơn), đưa trục đối xứng hoặc điểm tụ của đường vào giữa (`Lay`). Mạng GAIC (`Composer.kt`) chấm các khung đó, mỗi ý chỉ giữ khung tốt nhất. Chủ thể nằm sát mép thì `Scout` đề nghị xoay máy sang. `Director.kt` tự dẫn tới khung tốt nhất (một chấm, một vòng tròn) ở mọi chế độ chụp ảnh; người dùng chạm khung nhỏ để đổi hoặc bỏ. Khi có người ở chế độ AI, vòng tròn dẫn trước, tới nơi (hoặc sau 12 giây) mới hiện dáng (`AngleFirst`); dáng do người dùng tự chạm thì hiện ngay. Bộ ảnh CaptureGuide-Bench chỉ dùng để đo, không nằm trong ứng dụng. Phần cắt ảnh sau khi chụp và màn hình chỉnh ảnh dùng `Framer`.

## Thư viện và nhận ra cảnh

- `Library.kt` đọc các ảnh app đã lưu qua MediaStore, không cần thêm quyền nào. Các bản của một lần chụp (`_goc`, `_sach`, `_net`, `_edit`, `.dng`…) có chung mốc giờ trong tên nên được gộp lại (`shots`). Sau khi cài lại app, Android không cho app thấy ảnh chụp từ lần cài trước.
- Xóa là chuyển vào thùng rác của Android (30 ngày). Android 10 không có thùng rác nên app hỏi trước khi xóa.
- `SceneTag.kt` đặt tên nội dung ảnh: một lớp tuyến tính (`scenes.bin`) trên các số của `place.onnx`, cộng với vật mà YOLOX thấy. Trên 714 ảnh thử, khi app dám nói (khoảng 70% số ảnh) thì đúng khoảng 90%. `PhotoNotes` nhớ kết quả trong SQLite của app.
- `Tidy` tìm ảnh mờ và ảnh gần giống nhau; app không tự xóa ảnh nào. `Collage` ghép 2 đến 6 ảnh.
- `SceneTexts.kt` nối cảnh với kỹ năng hoặc chế độ hợp (`offer`). Chỉ gợi ý ở chế độ Ảnh, người dùng chạm mới đổi. Mã QR cũng chỉ mở khi người dùng bấm.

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
| `poses.txt`, `poses/*.webp` | Viền và hình mẫu tạo dáng | Spawning/PD12M trên Hugging Face; tách người bằng BiRefNet_lite (MIT) và humanparsing-onnx (Apache 2.0) | Ảnh phạm vi công cộng/CC0 |
| `body.onnx` | Tìm khớp người (RTMPose-t) | open-mmlab/mmpose, bản ONNX ở pocketpose/onnx-models | Apache 2.0 |
| `scenes.bin` | Nhận ra nội dung ảnh, chạy trên kết quả của `place.onnx` | Tự huấn luyện bằng `tools/train_scenes.py` trên khoảng 4.000 ảnh Spawning/PD12M | Ảnh phạm vi công cộng/CC0 |
| `place.onnx` | Nhận ra nơi chụp (TinyCLIP ViT-8M/16, phần ảnh, int8) | wkcn/TinyCLIP, bản ONNX ở onnx-community | MIT |
| `subject.onnx` | Tìm thứ nổi bật trong ảnh (U2-Net bản nhỏ, u2netp) | xuebinqin/U-2-Net, bản ONNX ở danielgatis/rembg | Apache 2.0 |
| `frame_body.onnx`, `frame_head.onnx` | Chấm bố cục (GAIC của Zeng và cộng sự, CVPR 2019; đã đổi sang ONNX) | lih627/Grid-Anchor-based-Image-Cropping-Pytorch | MIT |
| `deblur.onnx` | Làm nét (NAFNet) | opencv/deblurring_nafnet | MIT |
| `tessdata/vie.traineddata` | Đọc chữ (Tesseract) | tesseract-ocr/tessdata_fast | Apache 2.0 |
| `res/font/be_vietnam_pro_*.ttf` | Phông chữ (Be Vietnam Pro) | google/fonts | OFL 1.1, xem `licenses/BeVietnamPro-OFL.txt` |
| `depth.onnx` | Đo độ sâu để xóa phông (Depth Anything V2 Small, int8) | onnx-community/depth-anything-v2-small | Apache 2.0 |
