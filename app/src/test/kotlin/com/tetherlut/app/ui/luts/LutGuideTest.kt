package com.tetherlut.app.ui.luts

import android.content.ComponentName
import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.tetherlut.app.TetherApp
import com.tetherlut.app.ui.theme.TetherTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h640dp-port-320dpi")
class LutGuideTest {
    private val compose = createComposeRule()
    private val app: TetherApp get() = ApplicationProvider.getApplicationContext()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(object : ExternalResource() {
        override fun before() {
            shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app, ComponentActivity::class.java))
        }
    }).around(compose)

    @Test
    fun `huong dan doc het duoc tren may nho, tim mang va chon tep deu chay`() {
        var open by mutableStateOf(true)
        var picks = 0
        compose.setContent { TetherTheme(false) { if (open) LutGuideDialog(onDismiss = { open = false }, onPick = { picks++ }) } }
        for ((title, _) in LUT_GUIDE) compose.onNodeWithText(title).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Tìm trên mạng").performClick()
        val sent = shadowOf(app).nextStartedActivity
        assertEquals(Intent.ACTION_VIEW, sent.action)
        assertEquals("free LUT .cube Rec.709 photo", sent.data!!.getQueryParameter("q"))
        compose.onNodeWithText("Chọn tệp đã tải").performClick()
        compose.waitForIdle()
        assertFalse(open)
        assertEquals(1, picks)
    }
}
