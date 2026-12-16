package com.vireo.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownTest {

    @Test fun headingsListsAndParagraphs() {
        val b = Markdown.parse("# Title\n\nHello **world**.\n\n- one\n- two\n\n1. first\n2. second")
        assertEquals(MdBlock.Heading(1, "Title"), b[0])
        assertTrue(b[1] is MdBlock.Para)
        assertEquals(MdBlock.Item("one", "•", 0), b[2])
        assertEquals(MdBlock.Item("first", "1.", 0), b[4])
        assertEquals(6, b.size)
    }

    @Test fun codeFence_keepsContentVerbatim() {
        val b = Markdown.parse("```kotlin\nval x = 1\n\n# not a heading\n```\nafter")
        val c = b[0] as MdBlock.Code
        assertEquals("kotlin", c.lang)
        assertEquals("val x = 1\n\n# not a heading", c.code)
        assertEquals(MdBlock.Para("after"), b[1])
    }

    @Test fun unclosedCodeFence_whileStreaming() {
        val b = Markdown.parse("```py\nprint(1)")
        assertEquals("print(1)", (b[0] as MdBlock.Code).code)
    }

    @Test fun table_skipsSeparatorRow() {
        val t = Markdown.parse("| a | b |\n|---|---|\n| 1 | 2 |")[0] as MdBlock.Table
        assertEquals(listOf(listOf("a", "b"), listOf("1", "2")), t.rows)
    }

    @Test fun ruleIsNotBullet() {
        assertEquals(MdBlock.Rule, Markdown.parse("---")[0])
    }

    @Test fun inline_boldItalicCodeCite() {
        val r = Markdown.runs("a **b** *c* `d` [1] e")
        assertEquals("a b c d [1] e", r.joinToString("") { it.text })
        assertTrue(r.any { it.bold && it.text == "b" })
        assertTrue(r.any { it.italic && it.text == "c" })
        assertTrue(r.any { it.code && it.text == "d" })
        assertTrue(r.any { it.cite && it.text == "[1]" })
    }

    @Test fun inline_unclosedBoldDoesNotCrash() {
        val r = Markdown.runs("start **bold never closed")
        assertEquals("start bold never closed", r.joinToString("") { it.text })
    }

    @Test fun inline_lonelyAsterisksAreLiteral() {
        assertEquals("2 * 3 = 6", Markdown.plain("2 * 3 = 6"))
    }

    @Test fun inline_nonCitationBracketsAreLiteral() {
        assertEquals("arr[i] and [text]", Markdown.plain("arr[i] and [text]"))
    }

    @Test fun think_complete() {
        val s = Markdown.splitThink("<think>reasoning</think>\nThe answer.")
        assertEquals("reasoning", s.thinking); assertEquals("The answer.", s.answer); assertTrue(s.thinkingDone)
    }

    @Test fun think_streamingOpen() {
        val s = Markdown.splitThink("<think>still thinking")
        assertEquals("still thinking", s.thinking); assertEquals("", s.answer); assertFalse(s.thinkingDone)
    }

    @Test fun think_deepseekStyle_noOpeningTag() {
        val s = Markdown.splitThink("my reasoning</think>final")
        assertEquals("my reasoning", s.thinking); assertEquals("final", s.answer)
    }

    @Test fun think_emptyBlockHidden() {
        val s = Markdown.splitThink("<think>\n\n</think>\n\nHi there")
        assertNull(s.thinking); assertEquals("Hi there", s.answer)
    }

    @Test fun think_absent() {
        val s = Markdown.splitThink("plain")
        assertNull(s.thinking); assertEquals("plain", s.answer)
    }
}
