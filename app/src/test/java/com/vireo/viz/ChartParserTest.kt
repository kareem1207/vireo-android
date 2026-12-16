package com.vireo.viz

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChartParserTest {

    @Test fun userText_colonList() {
        val s = ChartParser.fromUserText("plot sales: Jan 10, Feb 25, Mar 18")!!
        assertEquals(listOf("Jan", "Feb", "Mar"), s.labels)
        assertEquals(listOf(10.0, 25.0, 18.0), s.series[0].values)
        assertEquals("Sales", s.title.replaceFirstChar { it.uppercase() })
        assertEquals("bar", s.type)
    }

    @Test fun userText_pieKeyword() {
        val s = ChartParser.fromUserText("make a pie chart of budget: Rent 50, Food 30, Fun 20")!!
        assertEquals("pie", s.type)
        assertEquals(3, s.labels.size)
        assertEquals(listOf(50.0, 30.0, 20.0), s.series[0].values)
    }

    @Test fun userText_titleWithoutVerb() {
        val s = ChartParser.fromUserText("pie chart of budget: Rent 50, Food 30, Fun 20")!!
        assertEquals("Budget", s.title.replaceFirstChar { it.uppercase() }); assertEquals("pie", s.type)
        val t = ChartParser.fromUserText("Plot monthly sales: Jan 10, Feb 25")!!
        assertEquals("Monthly sales", t.title.replaceFirstChar { it.uppercase() })
    }

    @Test fun userText_lineKeyword_and_and() {
        val s = ChartParser.fromUserText("line graph of users: 2021 100, 2022 180 and 2023 260")!!
        assertEquals("line", s.type)
        assertEquals(listOf(100.0, 180.0, 260.0), s.series[0].values)
    }

    @Test fun userText_noNumbers_isNull() {
        assertNull(ChartParser.fromUserText("plot something nice please"))
    }

    @Test fun userText_singlePoint_isNull() {
        assertNull(ChartParser.fromUserText("plot sales: Jan 10"))
    }

    @Test fun model_cleanJson() {
        val s = ChartParser.fromModelText("""{"type":"line","title":"Revenue","labels":["Q1","Q2","Q3"],"values":[3,5,4]}""")!!
        assertEquals("line", s.type); assertEquals("Revenue", s.title)
        assertEquals(listOf(3.0, 5.0, 4.0), s.series[0].values)
    }

    @Test fun model_fencedJsonWithProse() {
        val s = ChartParser.fromModelText("Sure! Here you go:\n```json\n{\"type\":\"pie\",\"title\":\"Share\",\"labels\":[\"A\",\"B\"],\"values\":[60,40]}\n```\nEnjoy.")!!
        assertEquals("pie", s.type); assertEquals(2, s.labels.size)
    }

    @Test fun model_seriesForm() {
        val s = ChartParser.fromModelText("""{"type":"bar","title":"T","labels":["a","b"],"series":[{"name":"x","values":[1,2]},{"name":"y","values":[3,4]}]}""")!!
        assertEquals(2, s.series.size)
    }

    @Test fun model_dataObjectsForm() {
        val s = ChartParser.fromModelText("""{"title":"T","data":[{"label":"a","value":1},{"label":"b","value":2}]}""")!!
        assertEquals(listOf("a", "b"), s.labels)
    }

    @Test fun model_plainMapForm() {
        val s = ChartParser.fromModelText("""{"A":1,"B":2,"C":3}""")!!
        assertEquals(3, s.labels.size)
    }

    @Test fun model_thinkBlockIgnored() {
        val s = ChartParser.fromModelText("<think>hmm {\"x\":1}</think>{\"type\":\"bar\",\"title\":\"T\",\"labels\":[\"a\",\"b\"],\"values\":[1,2]}")
        assertNotNull(s); assertEquals("T", s!!.title)
    }

    @Test fun model_linesFallback() {
        val s = ChartParser.fromModelText("- Apples: 5\n- Pears: 7\n- Plums: 2")!!
        assertEquals(listOf("Apples", "Pears", "Plums"), s.labels)
    }

    @Test fun model_garbage_isNull() {
        assertNull(ChartParser.fromModelText("I am sorry, I cannot do that."))
    }

    @Test fun model_nonNumericValuesDropped() {
        val s = ChartParser.fromModelText("""{"type":"bar","labels":["a","b","c"],"values":[1,"x",3]}""")!!
        assertEquals(listOf("a", "c"), s.labels)
    }

    @Test fun intent() {
        assertTrue(ChartParser.looksLikeChartRequest("Please plot this"))
        assertTrue(ChartParser.looksLikeChartRequest("make a bar chart"))
        assertTrue(!ChartParser.looksLikeChartRequest("what is photosynthesis"))
    }

    @Test fun jsonRoundTrip() {
        val a = ChartSpec("bar", "T", listOf("a", "b"), listOf(ChartSeries("s", listOf(1.0, 2.0))))
        assertEquals(a, ChartSpec.fromJson(a.toJson()))
    }
}
