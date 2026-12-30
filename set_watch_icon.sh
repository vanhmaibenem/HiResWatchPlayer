#!/usr/bin/env bash
set -euo pipefail

# ==============================================================================
# ĐỔI ICON RIÊNG CHO APP ĐỒNG HỒ SAMSUNG (HiRes Watch)
# Cách dùng:
#   ./set_watch_icon.sh /path/to/your_icon.png "#000000"
# ==============================================================================

ICON_FILE="${1:-}"
BG_COLOR="${2:-#000000}"
ICON_DIR="$(cd "$(dirname "$0")" && pwd)/app/src/main/custom_icon_res/drawable"

if [[ -z "$ICON_FILE" || ! -f "$ICON_FILE" ]]; then
  echo "Lỗi: Hãy truyền đường dẫn tới file ảnh PNG/WebP/XML hợp lệ."
  echo "Ví dụ: ./set_watch_icon.sh ./my_watch_icon.png \"#000000\""
  exit 1
fi

rm -f "$ICON_DIR"/ic_launcher_foreground.*

EXT="${ICON_FILE##*.}"
EXT_LOWER=$(echo "$EXT" | tr '[:upper:]' '[:lower:]')

if [[ "$EXT_LOWER" == "xml" || "$EXT_LOWER" == "png" || "$EXT_LOWER" == "webp" || "$EXT_LOWER" == "jpg" ]]; then
  cp "$ICON_FILE" "$ICON_DIR/ic_launcher_foreground.$EXT_LOWER"
else
  echo "Định dạng không hỗ trợ: .$EXT_LOWER (hãy dùng .png, .webp, .jpg hoặc vector .xml)"
  exit 1
fi

cat > "$ICON_DIR/ic_launcher_background.xml" <<EOF
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="108dp"
    android:height="108dp"
    android:viewportWidth="108"
    android:viewportHeight="108">
    <path
        android:fillColor="$BG_COLOR"
        android:pathData="M0,0h108v108h-108z" />
</vector>
EOF

echo "✓ Đã cập nhật icon đồng hồ tại: $ICON_DIR/ic_launcher_foreground.$EXT_LOWER (nền $BG_COLOR)"
echo "→ Chạy 'gradle :app:assembleDebug' để xuất APK mới!"
