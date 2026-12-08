package com.cylonid.nativealpha.ui.components

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.cylonid.nativealpha.model.ReleaseNotes
import com.cylonid.nativealpha.model.ReleaseNotesSection
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ReleaseNotesBottomSheetTest {
    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun testExpressiveSquigglyDividerRenders() {
        composeTestRule.setContent {
            ExpressiveSquigglyDivider()
        }
        // Verify composition succeeds without exceptions
    }

    @Test
    fun testReleaseNotesBottomSheetDisplaysContentAndHandlesDismiss() {
        var dismissed = false
        val testNotes =
            ReleaseNotes(
                versionName = "1.6.4",
                releaseUrl = "https://github.com/JoestarLabs/NativeAlpha/releases/tag/v1.6.4",
                sections =
                    listOf(
                        ReleaseNotesSection(
                            title = "Features",
                            items = listOf("Awesome dynamic release notes"),
                        ),
                    ),
            )

        composeTestRule.setContent {
            ReleaseNotesBottomSheet(
                releaseNotes = testNotes,
                onDismiss = { dismissed = true },
            )
        }

        composeTestRule
            .onNodeWithText("Awesome dynamic release notes")
            .assertIsDisplayed()

        composeTestRule
            .onNodeWithText("GitHub")
            .assertIsDisplayed()

        composeTestRule
            .onNodeWithText("Got it")
            .assertIsDisplayed()
            .performClick()

        assertTrue(dismissed)
    }

    @Test
    fun testParseReleaseNoteTextFormatsBoldSpansAndHandlesEdgeCases() {
        val singleBold = parseReleaseNoteText("Fixed **sandbox crash** on launch")
        org.junit.Assert
            .assertEquals("Fixed sandbox crash on launch", singleBold.text)
        org.junit.Assert
            .assertEquals(1, singleBold.spanStyles.size)
        org.junit.Assert.assertEquals(
            androidx.compose.ui.text.font.FontWeight.Bold,
            singleBold.spanStyles[0].item.fontWeight,
        )
        org.junit.Assert
            .assertEquals(6, singleBold.spanStyles[0].start)
        org.junit.Assert
            .assertEquals(19, singleBold.spanStyles[0].end)

        val multiBold = parseReleaseNoteText("**First** and **second** item")
        org.junit.Assert
            .assertEquals("First and second item", multiBold.text)
        org.junit.Assert
            .assertEquals(2, multiBold.spanStyles.size)

        val unclosed = parseReleaseNoteText("Keep **unclosed marker literal")
        org.junit.Assert
            .assertEquals("Keep **unclosed marker literal", unclosed.text)
        org.junit.Assert
            .assertTrue(unclosed.spanStyles.isEmpty())

        val plain = parseReleaseNoteText("No formatting here")
        org.junit.Assert
            .assertEquals("No formatting here", plain.text)
        org.junit.Assert
            .assertTrue(plain.spanStyles.isEmpty())
    }

    @Test
    fun testReleaseNotesBottomSheetDisplaysStrippedBoldText() {
        val testNotes =
            ReleaseNotes(
                versionName = "1.6.9",
                releaseUrl = "https://github.com/JoestarLabs/NativeAlpha/releases/tag/v1.6.9",
                sections =
                    listOf(
                        ReleaseNotesSection(
                            title = "Bug Fixes",
                            items = listOf("**sandbox:** fix launch crash"),
                        ),
                    ),
            )

        composeTestRule.setContent {
            ReleaseNotesBottomSheet(
                releaseNotes = testNotes,
                onDismiss = {},
            )
        }

        composeTestRule
            .onNodeWithText("sandbox: fix launch crash")
            .assertIsDisplayed()
    }
}
