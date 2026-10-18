package com.example.campusnav.depth

import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.campusnav.MainActivity
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Compiling does not count as running this UI test; requires connected Android. */
@RunWith(AndroidJUnit4::class)
class PhotoSettingsDeviceTest {
    @get:Rule val compose=createAndroidComposeRule<MainActivity>()
    @Test fun imageTestLivesInSettingsAndDoesNotPretendToBeLiveCamera() {
        compose.onNodeWithText("Pengaturan → Uji gambar & tujuan").performClick()
        compose.onNodeWithText("Pengaturan & pengujian").assertExists()
        compose.onNodeWithText("Pilih / ganti gambar").assertExists()
        compose.onNodeWithText("Pengamatan live").assertDoesNotExist()
        compose.onNodeWithText("← Kembali ke kamera live").performClick()
        compose.onNodeWithText("Pengamatan live").assertExists()
    }
}
