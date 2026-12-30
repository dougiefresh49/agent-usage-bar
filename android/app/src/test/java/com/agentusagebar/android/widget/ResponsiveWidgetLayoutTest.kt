package com.agentusagebar.android.widget

import com.agentusagebar.android.data.model.UsageMetric
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ResponsiveWidgetLayoutTest {
    @Test
    fun `wide short widget uses a row and grows beyond the old fixed chart size`() {
        val spec = responsiveOverviewSpec(
            widthDp = 320f,
            heightDp = 110f,
            actionsAvailable = false,
            providerCount = 4,
        )

        assertEquals(ResponsiveOverviewLayout.HORIZONTAL, spec.layout)
        assertTrue(spec.chartSizeDp > 70f)
        assertFalse(spec.showSecondaryMetrics)
        assertFalse(spec.showActions)
    }

    @Test
    fun `narrow tall widget uses a compact column`() {
        val spec = responsiveOverviewSpec(
            widthDp = 70f,
            heightDp = 220f,
            actionsAvailable = false,
            providerCount = 4,
        )

        assertEquals(ResponsiveOverviewLayout.VERTICAL, spec.layout)
        assertTrue(spec.chartSizeDp in 30f..60f)
        assertFalse(spec.showSecondaryMetrics)
    }

    @Test
    fun `balanced widget uses a two by two grid with large charts`() {
        val spec = responsiveOverviewSpec(
            widthDp = 300f,
            heightDp = 260f,
            actionsAvailable = false,
            providerCount = 4,
        )

        assertEquals(ResponsiveOverviewLayout.GRID, spec.layout)
        assertTrue(spec.chartSizeDp > 100f)
        assertTrue(spec.showSecondaryMetrics)
    }

    @Test
    fun `intermediate two by three size becomes a compact grid`() {
        val spec = responsiveOverviewSpec(
            widthDp = 150f,
            heightDp = 210f,
            actionsAvailable = false,
            providerCount = 4,
        )

        assertEquals(ResponsiveOverviewLayout.GRID, spec.layout)
        assertTrue(spec.chartSizeDp > 60f)
        assertFalse(spec.showSecondaryMetrics)
    }

    @Test
    fun `dashboard actions appear only when a grid has enough room`() {
        val large = responsiveOverviewSpec(300f, 280f, actionsAvailable = true, providerCount = 5)
        val short = responsiveOverviewSpec(300f, 110f, actionsAvailable = true, providerCount = 5)
        val narrow = responsiveOverviewSpec(90f, 280f, actionsAvailable = true, providerCount = 5)

        assertTrue(large.showActions)
        assertFalse(short.showActions)
        assertFalse(narrow.showActions)
    }

    @Test
    fun `five and six providers fit every tested size`() {
        val sizes = listOf(
            Triple(320f, 110f, false),
            Triple(70f, 220f, false),
            Triple(300f, 260f, false),
            Triple(150f, 210f, false),
            Triple(300f, 280f, true),
            Triple(300f, 110f, true),
            Triple(90f, 280f, true),
        )
        for (count in 5..6) {
            for ((width, height, actions) in sizes) {
                val spec = responsiveOverviewSpec(width, height, actions, count)
                val size = "$count providers at $width x $height: $spec"
                val rows = (count + spec.columns - 1) / spec.columns
                val age = if (spec.showCheckedAge) CHECKED_AGE_HEIGHT_DP else 0f
                val usedHeight = rows * (spec.chartSizeDp + spec.captionHeightDp + age + 2f)
                val actionSpace = if (spec.showActions) 46f else 0f

                assertTrue(size, spec.columns * (spec.chartSizeDp + 2f) <= width - 6f + 0.01f)
                assertTrue(size, usedHeight <= height - 6f - actionSpace + 0.01f)
                // "Antigravity" is about 4.75 em wide, the longest name in a cell.
                assertTrue(size, spec.labelFontSizeSp * 4.75f <= spec.cellWidthDp)
                // A four-figure amount is about 5 em wide in bold.
                assertTrue(size, spec.amountFontSizeSp("$1,225.08") * 5f <= spec.cellWidthDp)
            }
        }
    }

    @Test
    fun `needs admin key is left out of a tight cell and the balance keeps its place`() {
        val balance = UsageMetric("venice.balance", "Balance", detail = "$12,225.08", shortLabel = "Left")
        val spend = UsageMetric("venice.spend", "Spent this month", detail = "$2.88", shortLabel = "Spent")
        val needsKey = spend.copy(detail = "Needs Admin key")
        val tight = responsiveOverviewSpec(320f, 110f, actionsAvailable = false, providerCount = 6)
        val roomy = responsiveOverviewSpec(300f, 400f, actionsAvailable = false, providerCount = 6)

        assertEquals(balance to null, tight.metricsThatFit(listOf(balance, needsKey)))
        assertEquals(balance to null, tight.metricsThatFit(listOf(needsKey, balance)))
        assertEquals(balance, tight.metricsThatFit(listOf(balance, spend)).first)
        assertEquals(balance to null, roomy.metricsThatFit(listOf(spend.copy(detail = null), balance)))
        assertEquals(balance to needsKey, roomy.metricsThatFit(listOf(balance, needsKey)))
    }

    @Test
    fun `grid picks the column count that gives bigger charts`() {
        val square = responsiveOverviewSpec(300f, 260f, actionsAvailable = false, providerCount = 5)
        val tall = responsiveOverviewSpec(150f, 210f, actionsAvailable = false, providerCount = 5)

        assertEquals(3, square.columns)
        assertTrue(square.chartSizeDp > 90f)
        assertEquals(2, tall.columns)
        assertTrue(tall.chartSizeDp > 50f)
    }
}
