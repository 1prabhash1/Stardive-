package com.example.core.protocol

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ScreenShapeGeometryTest {

    @Test
    fun `house and home alias build multiple distinct strokes`() {
        val houseShape = ScreenShapeGeometry.buildShape(
            args = JSONObject().put("shape", "home"),
            screenWidth = 1080f,
            screenHeight = 2400f,
        )
        assertEquals(DrawShapeKind.HOUSE, houseShape.kind)
        val strokes = houseShape.allStrokes()
        assertTrue("Expected multi-stroke house drawing, got ${strokes.size}", strokes.size >= 3)
        assertTrue(strokes.all { it.size >= 2 })
    }

    @Test
    fun `sun, smiley, tree, cross, heart, star, diamond, and hexagon build valid geometry`() {
        val expectedMultiStroke = mapOf(
            "sun" to 5,
            "smiley" to 4,
            "tree" to 3,
            "cross" to 2,
        )
        expectedMultiStroke.forEach { (wire, minStrokes) ->
            val shape = ScreenShapeGeometry.buildShape(
                args = JSONObject().put("shape", wire).put("cx", 500).put("cy", 500).put("normalized", true),
                screenWidth = 1080f,
                screenHeight = 2400f,
            )
            assertTrue(
                "$wire should produce >= $minStrokes strokes (was ${shape.allStrokes().size})",
                shape.allStrokes().size >= minStrokes,
            )
        }

        listOf("heart", "cloud", "star", "checkmark", "diamond", "hexagon").forEach { wire ->
            val shape = ScreenShapeGeometry.buildShape(
                args = JSONObject().put("shape", wire),
                screenWidth = 1080f,
                screenHeight = 2400f,
            )
            assertTrue("$wire should have >= 3 points", shape.points.size >= 3)
            assertTrue(
                "All $wire points must stay inside screen bounds",
                shape.points.all { it.x in 12f..1068f && it.y in 24f..2376f },
            )
        }
    }
}
