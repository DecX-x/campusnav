# Label pintu CampusNav

Jalankan dari root proyek: `python3 tools/room_labeler/server.py --port 5175`, lalu buka <http://127.0.0.1:5175>.

Pilih ruangan, arah gerak mendekati pintu menurut denah (0° kanan, 90° atas, 180° kiri, 270° bawah), lalu sisi pintu relatif terhadap arah gerak. Simpan tiap pendekatan secara terpisah. `Belum tahu` tidak boleh dipakai sebagai arahan. Denah adalah salinan bawaan aplikasi dan belum tervalidasi; label tidak otomatis dimuat ke aplikasi Android.

Label disimpan di localStorage browser, bukan file dataset. Klik **Unduh JSON** untuk mencadangkan dan membawa data ke tahap integrasi berikutnya. Memuat JSON mengganti isi lokal hanya setelah konfirmasi. Tidak ada data posisi atau arah yang dibuat otomatis.
