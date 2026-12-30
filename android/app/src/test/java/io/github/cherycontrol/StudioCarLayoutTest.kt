package io.github.cherycontrol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StudioCarLayoutTest {
    @Test fun defaultAnchorsKeepFourCornerLayout() {
        val a = StudioCarLayout.DEFAULT_ANCHORS
        assertEquals(4, a.size)
        assertTrue(a.all { it.first in 0f..1f && it.second in 0f..1f })
        // 前左、前右在右侧（车图车头朝右），后左、后右在左侧
        assertTrue(a[0].first > 0.5f && a[1].first > 0.5f)
        assertTrue(a[2].first < 0.5f && a[3].first < 0.5f)
        // 左侧车轮（前左/后左）标签在上方，右侧车轮（前右/后右）标签在下方
        assertTrue(a[0].second < 0.5f && a[2].second < 0.5f)
        assertTrue(a[1].second > 0.5f && a[3].second > 0.5f)
        assertEquals(4, a.toSet().size)
    }

    @Test fun imageRectLetterboxesAndPillarboxesByAspect() {
        val exact = StudioCarLayout.imageRect(400f, 200f, 2f)
        assertEquals(0f, exact[0], 0.001f)
        assertEquals(0f, exact[1], 0.001f)
        assertEquals(400f, exact[2], 0.001f)
        assertEquals(200f, exact[3], 0.001f)
        // 视图比车图更宽：高度撑满，左右留白
        val wide = StudioCarLayout.imageRect(600f, 200f, 2f)
        assertEquals(100f, wide[0], 0.001f)
        assertEquals(0f, wide[1], 0.001f)
        assertEquals(400f, wide[2], 0.001f)
        assertEquals(200f, wide[3], 0.001f)
        // 视图比车图更高：宽度撑满，上下留白
        val tall = StudioCarLayout.imageRect(400f, 400f, 2f)
        assertEquals(0f, tall[0], 0.001f)
        assertEquals(100f, tall[1], 0.001f)
        assertEquals(400f, tall[2], 0.001f)
        assertEquals(200f, tall[3], 0.001f)
        // 异常输入不崩溃
        val bad = StudioCarLayout.imageRect(0f, 0f, 0f)
        assertEquals(0f, bad[2], 0.001f)
    }

    @Test fun badgeCentersStayInsideImageRectAndClampToPaddedCorners() {
        val rect = StudioCarLayout.imageRect(400f, 400f, 2f) // left=0, top=100, w=400, h=200
        val a = StudioCarLayout.DEFAULT_ANCHORS
        val topLeft = StudioCarLayout.badgeTopLeft(rect, a[2], 60f, 40f, 8f) // 后左：左上
        assertEquals(8f, topLeft.first, 0.001f)
        assertEquals(108f, topLeft.second, 0.001f)
        val topRight = StudioCarLayout.badgeTopLeft(rect, a[0], 60f, 40f, 8f) // 前左：右上
        assertEquals(400f - 60f - 8f, topRight.first, 0.001f)
        assertEquals(108f, topRight.second, 0.001f)
        val bottomLeft = StudioCarLayout.badgeTopLeft(rect, a[3], 60f, 40f, 8f) // 后右：左下
        assertEquals(8f, bottomLeft.first, 0.001f)
        assertEquals(100f + 200f - 40f - 8f, bottomLeft.second, 0.001f)
        val bottomRight = StudioCarLayout.badgeTopLeft(rect, a[1], 60f, 40f, 8f) // 前右：右下
        assertEquals(400f - 60f - 8f, bottomRight.first, 0.001f)
        assertEquals(100f + 200f - 40f - 8f, bottomRight.second, 0.001f)
        // 中间锚点按标签中心对齐
        val mid = StudioCarLayout.badgeTopLeft(rect, 0.5f to 0.5f, 60f, 40f, 8f)
        assertEquals(200f - 30f, mid.first, 0.001f)
        assertEquals(200f - 20f, mid.second, 0.001f)
    }

    @Test fun dragAnchorRoundTripsThroughImageRect() {
        val rect = StudioCarLayout.imageRect(344f, 200f, 1074f / 518f)
        val anchor = 0.63f to 0.41f
        val topLeft = StudioCarLayout.badgeTopLeft(rect, anchor, 48f, 36f, 8f)
        val back = StudioCarLayout.anchorFromTopLeft(rect, topLeft.first, topLeft.second, 48f, 36f)
        assertEquals(anchor.first, back.first, 0.001f)
        assertEquals(anchor.second, back.second, 0.001f)
        // 拖出边界时比例夹在 0..1
        val out = StudioCarLayout.anchorFromTopLeft(rect, -500f, -500f, 48f, 36f)
        assertEquals(0f, out.first, 0.001f)
        assertEquals(0f, out.second, 0.001f)
    }
}
