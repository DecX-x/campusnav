# Vision Model (Computer Vision - MobileNetV4)

Folder ini menampung model pengenalan lokasi berbasis citra (computer vision).

## File yang dibutuhkan

| File | Keterangan |
|------|------------|
| `location_classifier.tflite` | MobileNetV4 Conv-S, batch-1 run `mnv4s_campus_lightaug`, input NHWC 224×224 FLOAT32. |
| `labels.txt` | Delapan kelas, urutannya mengikuti index output checkpoint. |

## Drop-in: cara pasang model

Cukup letakkan `location_classifier.tflite` di folder ini. Loader akan otomatis:

1. Membaca **ukuran input** dari tensor model (mis. `224x224`) — tidak perlu di-hardcode.
2. Membaca **tipe data** input. Model exporter saat ini menerima RGB float32
   NHWC dalam rentang `[-1, 1]`; konversi ke mean/std ImageNet dilakukan di
   dalam graph TFLite. Jangan menambahkan normalisasi ImageNet kedua kali di
   Kotlin.
3. Membaca **jumlah kelas** dari dimensi terakhir output, lalu memvalidasi cocok dengan jumlah baris `labels.txt`.
4. Membaca output logits FLOAT32 atau dequantize UINT8/INT8, lalu menghitung softmax confidence.

Bila ada ketidakcocokan (jumlah label != jumlah kelas, model corrupt, dst.), aplikasi tidak crash —
`init` mengembalikan `ready=false` dan pesan ditampilkan lewat `statusMessage`.

## Format model

- Input: gambar RGB `[1, H, W, 3]`.
- Output: `[1, N]` dengan `N` = jumlah kelas (FLOAT32 logits; runtime juga mendukung output UINT8/INT8 terkuantisasi).
- Urutan label mengikuti `labels.txt` (baris pertama = index 0).

## Catatan model terpasang

- Model di-export dari `train/runs/mnv4s_campus_lightaug/best.pt`.
- Desktop LiteRT top-1 cocok pada 50/50 sampel validasi yang diperiksa saat export.
- Checkpoint melaporkan val accuracy sekitar 97.5% pada split frame acak dari satu video. Karena frame berdekatan bisa sangat mirip, angka ini **bukan** hasil uji generalisasi di gedung/sesi lain.
- Nilai confidence app berasal dari softmax logits. Threshold `0.6` belum dikalibrasi di Galaxy A36.
- Alias display memperbaiki `deoan_lab_b506` → `depan_lab_b506` dan `depan_labb508` → `depan_lab_b508` tanpa mengubah urutan kelas checkpoint.

## Memperbarui model setelah training batch 1 + 2

Training gabungan disiapkan di `/home/aezersx/files/University/train/configs/combined_from_scratch.yaml`. Setelah run tersebut selesai:

1. Export MobileNetV4 lewat `python -m src.export_tflite --run runs/mnv4s_batch1_batch2_scratch`.
2. Ganti `location_classifier.tflite` dan `labels.txt` dari folder run yang sama; jangan menyusun ulang urutan label.
3. Jalankan ulang build dan tes:
   ```
   .\gradlew.bat testDebugUnitTest --no-daemon
   .\gradlew.bat assembleDebug --no-daemon
   ```

## Label aktif dari dataset

```
depan_lab_b506
depan_lab_ilkom
depan_lab_sif
depan_lab_b508
koridor_a
koridor_b
koridor_c
koridor_d
```

Alias display memperbaiki dua typo lama (`deoan_lab_b506` dan
`depan_labb508`) tanpa mengubah urutan/class index model.
