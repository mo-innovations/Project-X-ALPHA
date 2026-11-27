package com.example

import com.example.input.GamepadInputEngine
import com.example.model.GamepadState
import com.example.network.XboxAuthRepository
import com.example.update.AppUpdater
import com.example.webrtc.VideoFramePacer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class ProjectXUpgradeTest {

    @Test
    fun `app updater compares semantic and run-number versions accurately`() {
        assertTrue(AppUpdater.isNewerVersion("v1.0.2", "1.0.1"))
        assertTrue(AppUpdater.isNewerVersion("v1.0.10", "1.0.2"))
        assertTrue(AppUpdater.isNewerVersion("1.1.0", "1.0.99"))
        assertFalse(AppUpdater.isNewerVersion("v1.0.1", "1.0.1"))
        assertFalse(AppUpdater.isNewerVersion("v1.0.1", "1.0.2"))
    }

    @Test
    fun `app updater targets provided repo slug and does not fall back when blank`() {
        assertEquals(
            "https://api.github.com/repos/mo-innovations/Project-X-ALPHA/releases?per_page=1",
            AppUpdater.buildReleasesUrl("mo-innovations/Project-X-ALPHA")
        )
        assertNull(AppUpdater.buildReleasesUrl(""))
        assertNull(AppUpdater.buildReleasesUrl("   "))
    }

    @Test
    fun `app updater resolveEffectiveVersion promotes newer recorded release over stale package version`() {
        assertEquals("1.0.4", AppUpdater.resolveEffectiveVersion("1.0.1", "v1.0.4"))
        assertEquals("1.0.5", AppUpdater.resolveEffectiveVersion("1.0.5", "1.0.4"))
        assertEquals("1.0.1", AppUpdater.resolveEffectiveVersion("v1.0.1", null))
        assertEquals("1.0.1", AppUpdater.resolveEffectiveVersion("1.0.1", "   "))
    }

    @Test
    fun `video frame pacer enforces 30 and 45 fps caps on 60 fps bursts`() {
        val pacer30 = VideoFramePacer()
        val interval60Ns = 16_666_667L
        var rendered30 = 0
        for (i in 0 until 60) {
            if (pacer30.shouldRenderFrame(1_000_000_000L + i * interval60Ns, targetFps = 30)) {
                rendered30++
            }
        }
        assertEquals(30, rendered30)

        val pacer45 = VideoFramePacer()
        assertTrue(pacer45.shouldRenderFrame(1_000_000_000L, targetFps = 45))
        assertFalse(pacer45.shouldRenderFrame(1_016_666_667L, targetFps = 45))
        assertTrue(pacer45.shouldRenderFrame(1_022_222_223L, targetFps = 45))
    }

    @Test
    fun `parseInAppRedirectUrl extracts auth code, implicit token, and error`() {
        assertNull(XboxAuthRepository.parseInAppRedirectUrl("https://login.live.com/oauth20_authorize.srf?foo=bar"))

        val codeRes = XboxAuthRepository.parseInAppRedirectUrl(
            "https://login.live.com/oauth20_desktop.srf?code=M.R3_BAY.testcode123&lc=1033"
        )
        assertTrue(codeRes is XboxAuthRepository.InAppRedirectResult.AuthCode)
        assertEquals("M.R3_BAY.testcode123", (codeRes as XboxAuthRepository.InAppRedirectResult.AuthCode).code)

        val tokRes = XboxAuthRepository.parseInAppRedirectUrl(
            "https://login.live.com/oauth20_desktop.srf#access_token=EwB_token_abc&refresh_token=M.R3_ref&token_type=bearer"
        )
        assertTrue(tokRes is XboxAuthRepository.InAppRedirectResult.AccessToken)
        assertEquals("EwB_token_abc", (tokRes as XboxAuthRepository.InAppRedirectResult.AccessToken).accessToken)
        assertEquals("M.R3_ref", tokRes.refreshToken)

        val errRes = XboxAuthRepository.parseInAppRedirectUrl(
            "https://login.live.com/oauth20_desktop.srf?error=access_denied&error_description=User%20cancelled"
        )
        assertTrue(errRes is XboxAuthRepository.InAppRedirectResult.Error)
        assertEquals("User cancelled", (errRes as XboxAuthRepository.InAppRedirectResult.Error).message)
    }

    @Test
    fun `encodeBinaryFrameInto reuses single direct ByteBuffer identically`() {
        val directBuf = ByteBuffer.allocateDirect(GamepadInputEngine.BINARY_FRAME_SIZE)
            .order(ByteOrder.LITTLE_ENDIAN)
        val state1 = GamepadState(
            leftStickX = 0.75f,
            leftStickY = -0.5f,
            rightTrigger = 0.9f,
            buttonsMask = GamepadState.BTN_A or GamepadState.BTN_DPAD_UP or GamepadState.BTN_DPAD_RIGHT,
            timestampMs = 5000L
        )
        val expected1 = GamepadInputEngine.encodeBinaryFrame(state1, sequence = 11, timestampMs = 5000.0)
        GamepadInputEngine.encodeBinaryFrameInto(directBuf, state1, sequence = 11, timestampMs = 5000.0)

        val actual1 = ByteArray(directBuf.remaining())
        directBuf.get(actual1)
        assertArrayEquals(expected1, actual1)

        // Reuse same direct buffer for second frame (zeroed neutral state)
        val state2 = GamepadState(timestampMs = 5016L)
        val expected2 = GamepadInputEngine.encodeBinaryFrame(state2, sequence = 12, timestampMs = 5016.0)
        GamepadInputEngine.encodeBinaryFrameInto(directBuf, state2, sequence = 12, timestampMs = 5016.0)

        val actual2 = ByteArray(directBuf.remaining())
        directBuf.get(actual2)
        assertArrayEquals(expected2, actual2)
    }
}
