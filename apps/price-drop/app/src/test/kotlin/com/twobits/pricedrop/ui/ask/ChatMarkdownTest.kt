package com.twobits.pricedrop.ui.ask

import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.font.FontWeight
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Ask replies show styled, not as raw Markdown marks (Rich, Dec 27). */
class ChatMarkdownTest {
    @Test
    fun `bold marks become bold text`() {
        val shown = chatMarkdown("Target listing titled **Apple AirPods 5 Wireless Earbuds**.")

        assertEquals("Target listing titled Apple AirPods 5 Wireless Earbuds.", shown.text)
        val bold = shown.spanStyles.single { it.item.fontWeight == FontWeight.Bold }
        assertEquals("Apple AirPods 5 Wireless Earbuds", shown.text.substring(bold.start, bold.end))
    }

    @Test
    fun `bullets and headings lose their marks`() {
        val shown = chatMarkdown("## Options\n- **AirPods Pro:** noise cancelling\n* AirPods 4")

        assertEquals("Options\n• AirPods Pro: noise cancelling\n• AirPods 4", shown.text)
    }

    @Test
    fun `links become tappable`() {
        val shown = chatMarkdown("See [Garmin](https://www.garmin.com/p/1) or https://example.com/x.")

        assertEquals("See Garmin or https://example.com/x.", shown.text)
        val urls = shown.getLinkAnnotations(0, shown.length).map { (it.item as LinkAnnotation.Url).url }
        assertEquals(listOf("https://www.garmin.com/p/1", "https://example.com/x"), urls)
    }

    @Test
    fun `stray marks stay as written`() {
        assertEquals("2 * 3 = 6 and snake_case_name", chatMarkdown("2 * 3 = 6 and snake_case_name").text)
        assertEquals("**unclosed", chatMarkdown("**unclosed").text)
        assertTrue(chatMarkdown("*italic* word").spanStyles.isNotEmpty())
    }
}
