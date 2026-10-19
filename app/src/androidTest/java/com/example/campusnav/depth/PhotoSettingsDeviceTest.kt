package com.example.campusnav.depth

import android.Manifest
import android.os.Build
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.rule.GrantPermissionRule
import com.example.campusnav.MainActivity
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Compiling does not count as running this UI test; requires connected Android. */
@RunWith(AndroidJUnit4::class)
class PhotoSettingsDeviceTest {
    @get:Rule(order=0) val permissions:GrantPermissionRule=GrantPermissionRule.grant(
        *(listOf(Manifest.permission.CAMERA,Manifest.permission.RECORD_AUDIO)+
            if(Build.VERSION.SDK_INT>=33)listOf(Manifest.permission.POST_NOTIFICATIONS) else emptyList()).toTypedArray())
    @get:Rule(order=1) val compose=createAndroidComposeRule<MainActivity>()
    @Test fun imageTestLivesInSettingsAndDoesNotPretendToBeLiveCamera() {
        compose.onNodeWithContentDescription("Pengaturan").performClick()
        compose.onNodeWithText("Pengaturan CampusNav").assertExists()
        compose.onNodeWithText("Uji gambar & tujuan").performClick()
        compose.onNodeWithText("Pengaturan & pengujian").assertExists()
        compose.onNodeWithText("Pilih / ganti gambar").assertExists()
        compose.onNodeWithContentDescription("Pengaturan").assertDoesNotExist()
        compose.onNodeWithText("← Kembali ke pengaturan").performClick()
        compose.onNodeWithText("Pengaturan CampusNav").assertExists()
        compose.onNodeWithText("← Kembali ke CampusNav").performClick()
        compose.onNodeWithContentDescription("Pengaturan").assertExists()
    }
}
