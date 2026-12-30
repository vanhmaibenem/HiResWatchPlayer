# HiRes Watch Player + Phone Companion (v2.0.0)

Hệ thống nghe nhạc **Lossless / Hi-Res DSP** gồm 2 file APK đồng bộ chặt chẽ:
1. **Watch APK (`:app`)**: Chạy độc lập trên đồng hồ **Samsung Galaxy Watch 4 / 5 / 6 / 7 / Ultra** (Wear OS 3+).
2. **Phone Companion APK (`:companion`)**: Chạy trên điện thoại Android để đăng nhập nền tảng cực nhanh, tự động xác thực cho đồng hồ, và chuyển nhạc Lossless offline sang đồng hồ.

---

## 1. Đoạn riêng thay đổi Icon App Đồng hồ

Toàn bộ tài nguyên icon đồng hồ được tách riêng hoàn toàn khỏi code trong thư mục:
`app/src/main/custom_icon_res/` (được cấu hình riêng ở khối `sourceSets` trong `app/build.gradle.kts`).

**Cách đổi icon nhanh bằng 1 lệnh:**
```bash
./set_watch_icon.sh /duong/dan/toi/icon_cua_ban.png "#000000"
gradle :app:assembleDebug
```
Hoặc chỉnh thủ công trong `app/src/main/custom_icon_res/drawable/` (xem `ICON_GUIDE.txt` bên trong).

---

## 2. Tính năng nổi bật v2.0

- **Giao diện OLED Đen Tuyền (`#000000`) + Liquid Frosted Glass**: Thẻ kính mờ viền sáng gradient, hiệu ứng nhấn lò xo mượt mà 60/120Hz.
- **Cuộn xoay mượt mà (Galaxy Watch Bezel / Crown)**:
  - Trên các danh sách: sử dụng `RotaryScrollableDefaults.behavior(..., hapticFeedbackEnabled = true)` cho cảm giác cuộn vật lý êm & rung phản hồi đặc trưng của Galaxy Watch.
  - Trên màn hình **Đang phát**: xoay viền/núm để chỉnh âm lượng kèm vòng HUD kính tròn ngay trên mặt đồng hồ.
- **App Đồng hành trên Điện thoại (`HiRes Companion`)**:
  - Đăng nhập Spotify, YouTube Music, SoundCloud bằng OAuth 2.0 PKCE ngay trên điện thoại.
  - Khi mở app trên đồng hồ, đồng hồ **tự động hỏi điện thoại qua Bluetooth Wearable Data Layer** và nhận toàn bộ token + playlist mà không cần đăng nhập lại trên màn hình nhỏ.
  - Hỗ trợ tải **file master chính thức của SoundCloud** (`downloadable = true`), kết nối kho nhạc cá nhân **Navidrome / Subsonic**, hoặc tự đối chiếu kho **FLAC/WAV trên điện thoại** rồi đẩy sang đồng hồ qua Bluetooth hoặc Wi-Fi tốc độ cao.
  - *(Lưu ý kỹ thuật: Spotify và YouTube Music mã hóa stream bằng DRM nên ứng dụng bên thứ ba không thể rip trực tiếp; nhạc lossless offline sẽ lấy từ kho FLAC/WAV cá nhân, SoundCloud artist-authorized downloads, hoặc server Navidrome/Subsonic của bạn).*
- **Điều khiển nhạc ngay ở Màn hình chờ đồng hồ (Standby Controls)**:
  1. **Ongoing Activity (`WearOngoingMediaNotificationProvider`)**: Biểu tượng nốt nhạc hiển thị ngay đáy mặt đồng hồ Samsung khi đang phát; chạm để mở hoặc dùng trình điều khiển Media mặc định của đồng hồ.
  2. **Thẻ tiện ích (Wear OS Tile — `HiResControlTileService`)**: Vuốt từ mặt đồng hồ → Thêm Thẻ → chọn **"HiRes Player"** để có sẵn nút **Lùi bài / Phát-Dừng / Sang bài** ngay ngoài màn hình chờ.
  3. **Tổ hợp mặt đồng hồ (Complication — `HiResComplicationService`)**: Chạm giữ mặt đồng hồ → Tùy chỉnh → chọn **"HiRes Đang phát"**.
- **Động cơ âm thanh Lossless + Cân bằng LUFS + 14 chế độ EQ 10 dải tần**: Giữ nguyên toàn bộ từ v1 (`Pure Lossless`, `ITU-R BS.1770 LUFS`, `ReplayGain`, `True-Peak Limiter`).

---

## 3. Build cả 2 file APK

```bash
cd HiResWatchPlayer
gradle :app:assembleDebug :companion:assembleDebug
```

- **APK Đồng hồ**: `app/build/outputs/apk/debug/app-debug.apk`
- **APK Điện thoại**: `companion/build/outputs/apk/debug/companion-debug.apk`

> **Lưu ý quan trọng**: Cài cả 2 APK cùng ký bởi 1 keystore (mặc định bản debug từ cùng máy build) và giữ nguyên `applicationId = "com.hireswatch.player"` để Google Play Services Wearable tự động đồng bộ Bluetooth giữa Điện thoại và Galaxy Watch.
