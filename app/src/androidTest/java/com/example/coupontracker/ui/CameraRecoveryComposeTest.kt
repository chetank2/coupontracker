package com.example.coupontracker.ui

import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.filters.SdkSuppress
import com.example.coupontracker.ui.components.CameraAttempt
import com.example.coupontracker.ui.components.CameraIssue
import com.example.coupontracker.ui.components.CameraRecovery
import com.example.coupontracker.ui.components.FrameLease
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

@SdkSuppress(minSdkVersion = 28)
class CameraRecoveryComposeTest {
    @get:Rule val compose = createComposeRule()

    @Test fun denialGrantAndCameraFailureOfferSeparateActions() {
        var granted by mutableStateOf(false)
        var issue by mutableStateOf<CameraIssue?>(null)
        var alternate = 0
        var retries = 0
        var requests = 0
        compose.setContent {
            RecoverySample(dark = !granted || issue == CameraIssue.PHOTO) {
                CameraRecovery(
                    granted = granted, issue = issue,
                    request = { requests++; granted = true },
                    retry = { retries++; issue = null },
                    alternative = "Choose from Gallery", onAlternative = { alternate++ },
                ) { Text("Preview active") }
            }
        }
        compose.onNodeWithText("Camera permission required").assertIsDisplayed()
        compose.onNodeWithText("Open settings").assertIsDisplayed()
        compose.recordState("denied-large")
        compose.onNodeWithText("Choose from Gallery").performClick()
        compose.onNodeWithText("Allow access").performClick()
        compose.onNodeWithText("Preview active").assertIsDisplayed()
        for (problem in CameraIssue.values()) {
            compose.runOnIdle { issue = problem }
            compose.onNodeWithText("Preview active").assertDoesNotExist()
            compose.onNodeWithText(problem.title).assertIsDisplayed()
            compose.recordState("camera-${problem.name}")
            compose.onNodeWithText("Retry camera").performClick()
            compose.onNodeWithText("Preview active").assertIsDisplayed()
        }
        assertEquals(1, alternate)
        assertEquals(1, requests)
        assertEquals(3, retries)
    }

    @Test fun aLateFrameCannotAcceptACodeAfterRetry() {
        var attempt by mutableStateOf(CameraAttempt())
        var accepted = 0
        var closed = 0
        val original = attempt
        val frame = FrameLease { closed++ }
        compose.setContent {
            RecoverySample(dark = true) {
                CameraRecovery(true, attempt.issue, { error("No permission request") },
                    { attempt.dispose(); attempt = CameraAttempt() }, "Go back", {}) {
                    Text("Preview active")
                }
            }
        }
        compose.runOnIdle { original.fail(CameraIssue.DECODE) }
        compose.onNodeWithText("Retry camera").performClick()
        compose.onNodeWithText("Preview active").assertIsDisplayed()
        compose.runOnIdle {
            repeat(2) { frame.finish(original) { accepted++ } }
            assertEquals(0, accepted)
            assertEquals(1, closed)
        }
    }
}
