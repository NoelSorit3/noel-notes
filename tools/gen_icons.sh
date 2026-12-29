#!/bin/sh
# Gera os ícones vetoriais (traço 1.8, cantos arredondados, tint aplicado em runtime).
set -eu
D=/work/noel-notes/android/res/drawable
mkdir -p "$D"

icon() {
  name=$1; data=$2; sw=${3:-1.8}
  cat > "$D/$name.xml" <<EOF
<?xml version="1.0" encoding="utf-8"?>
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="24dp" android:height="24dp"
    android:viewportWidth="24" android:viewportHeight="24">
    <path android:fillColor="#00000000" android:strokeColor="#FFFFFFFF"
        android:strokeWidth="$sw" android:strokeLineCap="round" android:strokeLineJoin="round"
        android:pathData="$data" />
</vector>
EOF
}

icon ic_note "M6.5 3.5h7l5 5v12h-12z M13.5 3.5v5h5 M9.5 13h5.5 M9.5 16.5h3.5"
icon ic_task "M12 3.5a8.5 8.5 0 1 1 0 17a8.5 8.5 0 1 1 0-17z M8.3 12.2l2.5 2.5l4.9-5.2"
icon ic_calendar "M5.5 5.5h13a2 2 0 0 1 2 2v11a2 2 0 0 1-2 2h-13a2 2 0 0 1-2-2v-11a2 2 0 0 1 2-2z M8 3.5v4 M16 3.5v4 M3.5 10h17"
icon ic_activity "M4.5 4.5h5.5v5.5h-5.5z M14 4.5h5.5v5.5h-5.5z M4.5 14h5.5v5.5h-5.5z M14 14h5.5v5.5h-5.5z"
icon ic_plus "M12 5v14 M5 12h14" 2.1
icon ic_search "M10.5 4a6.5 6.5 0 1 1 0 13a6.5 6.5 0 1 1 0-13z M15.3 15.3L20 20"
icon ic_close "M6 6l12 12 M18 6L6 18"
icon ic_eye "M2.5 12s3.6-6.5 9.5-6.5S21.5 12 21.5 12s-3.6 6.5-9.5 6.5S2.5 12 2.5 12z M12 9.2a2.8 2.8 0 1 1 0 5.6a2.8 2.8 0 0 1 0-5.6z"
icon ic_eye_off "M3 10c2.5 4 5.5 6 9 6s6.5-2 9-6 M6 14.5l-2 2.5 M12 16v3 M18 14.5l2 2.5"
icon ic_pin "M9 3.5h6l-1 6 3.5 3.2v1.3h-11v-1.3L10 9.5z M12 14v6.5"
icon ic_back "M14.5 5.5L8 12l6.5 6.5" 2.1
icon ic_trash "M4.5 7h15 M9.5 7V4.5h5V7 M6.5 7l1 13h9l1-13 M10 11v5.5 M14 11v5.5"
icon ic_copy "M8.5 8.5h10a1.5 1.5 0 0 1 1.5 1.5v9a1.5 1.5 0 0 1-1.5 1.5h-10a1.5 1.5 0 0 1-1.5-1.5v-9a1.5 1.5 0 0 1 1.5-1.5z M4.5 15.5A1.5 1.5 0 0 1 3 14V5a1.5 1.5 0 0 1 1.5-1.5h9A1.5 1.5 0 0 1 15 5v1"
icon ic_share "M17 3.8a2.2 2.2 0 1 1 0 4.4a2.2 2.2 0 0 1 0-4.4z M6 9.8a2.2 2.2 0 1 1 0 4.4a2.2 2.2 0 0 1 0-4.4z M17 15.8a2.2 2.2 0 1 1 0 4.4a2.2 2.2 0 0 1 0-4.4z M8 11l7-4 M8 13l7 4"
icon ic_check "M5 12.5l4.5 4.5L19 7.5" 2.1
icon ic_sliders "M4 7h10 M18 7h2 M4 17h2 M10 17h10 M16 5a2.2 2.2 0 1 1 0 4.4a2.2 2.2 0 0 1 0-4.4z M8 15a2.2 2.2 0 1 1 0 4.4a2.2 2.2 0 0 1 0-4.4z"
icon ic_chevron_left "M14.5 5.5L8 12l6.5 6.5" 2.1
icon ic_chevron_right "M9.5 5.5L16 12l-6.5 6.5" 2.1
icon ic_clock "M12 3.5a8.5 8.5 0 1 1 0 17a8.5 8.5 0 1 1 0-17z M12 7.5V12l3.2 2"
icon ic_tag "M4 4.5h7.2l8.8 8.8-6.7 6.7-9.3-9.3z M7.6 7.8a.9.9 0 1 1 0 1.8a.9.9 0 0 1 0-1.8z"
icon ic_upload "M12 16V4.5 M7.5 9L12 4.5 16.5 9 M5 19.5h14"
icon ic_download "M12 4.5V16 M7.5 11.5L12 16l4.5-4.5 M5 19.5h14"
icon ic_sort "M4 7h11 M4 12h8 M4 17h5 M17 5v14 M14 16l3 3 3-3"
icon ic_edit "M4 20l1-4.5L16.5 4a2.1 2.1 0 0 1 3 3L8 18.5z M14 6.5l3.5 3.5"
icon ic_flame "M12 3.5c1 3 4 4.8 4 8.5a4 4 0 0 1-8 0c0-1.5.5-2.6 1.5-3.6 0 1.5.7 2.3 1.5 2.5-.5-2.5-.2-5 1-7.4z"
icon ic_more_dots "M5.5 10.3a1.7 1.7 0 1 1 0 3.4a1.7 1.7 0 0 1 0-3.4z M12 10.3a1.7 1.7 0 1 1 0 3.4a1.7 1.7 0 0 1 0-3.4z M18.5 10.3a1.7 1.7 0 1 1 0 3.4a1.7 1.7 0 0 1 0-3.4z" 1.0

# versão preenchida do "mais" (usada dentro do FAB)
cat > "$D/ic_more.xml" <<'EOF'
<?xml version="1.0" encoding="utf-8"?>
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="24dp" android:height="24dp"
    android:viewportWidth="24" android:viewportHeight="24">
    <path android:fillColor="#FFFFFFFF"
        android:pathData="M5.5 10.3a1.7 1.7 0 1 1 0 3.4a1.7 1.7 0 0 1 0-3.4z M12 10.3a1.7 1.7 0 1 1 0 3.4a1.7 1.7 0 0 1 0-3.4z M18.5 10.3a1.7 1.7 0 1 1 0 3.4a1.7 1.7 0 0 1 0-3.4z" />
</vector>
EOF

ls "$D" | wc -l
