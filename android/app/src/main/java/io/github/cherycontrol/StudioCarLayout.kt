package io.github.cherycontrol

/**
 * 首页车图显示区域与胎压标签定位的纯几何计算（不依赖 Android 视图，供 [StudioCarView] 与单元测试共用）。
 * 锚点是标签中心在“车图实际显示矩形”内的比例（0..1）；车图按 FIT_CENTER 居中显示，因此无论屏幕宽高比如何，
 * 标签都跟着车图走，而不是跟着整个视图走。
 */
object StudioCarLayout {
    /**
     * 默认四角锚点，顺序与 [StudioCarView] 的 anchorIndex 一致：前左、前右、后左、后右。
     * 车图车头朝右：左侧（远侧）车轮标签在上方，右侧（近侧）车轮标签在下方；前轮在右，后轮在左。
     * 即：前左→右上、前右→右下、后左→左上、后右→左下，与 0.6.18 及更早版本的四角布局一致。
     */
    val DEFAULT_ANCHORS = listOf(.95f to .08f, .95f to .92f, .05f to .08f, .05f to .92f)

    /** 车图按 FIT_CENTER 在 viewWidth × viewHeight 视图内实际显示的矩形：[left, top, width, height]。 */
    fun imageRect(viewWidth: Float, viewHeight: Float, aspect: Float): FloatArray {
        if (viewWidth <= 0f || viewHeight <= 0f || aspect <= 0f) return floatArrayOf(0f, 0f, viewWidth, viewHeight)
        val w: Float
        val h: Float
        if (viewWidth / viewHeight > aspect) {
            h = viewHeight
            w = h * aspect
        } else {
            w = viewWidth
            h = w / aspect
        }
        return floatArrayOf((viewWidth - w) / 2f, (viewHeight - h) / 2f, w, h)
    }

    /**
     * 标签左上角坐标：anchor 是标签中心在车图显示矩形内的比例，结果夹在矩形内部并四周留 pad。
     * rect 来自 [imageRect]。
     */
    fun badgeTopLeft(rect: FloatArray, anchor: Pair<Float, Float>, badgeWidth: Float, badgeHeight: Float, pad: Float): Pair<Float, Float> {
        val l = rect[0]
        val t = rect[1]
        val w = rect[2]
        val h = rect[3]
        val minX = l + pad
        val maxX = (l + w - badgeWidth - pad).coerceAtLeast(minX)
        val minY = t + pad
        val maxY = (t + h - badgeHeight - pad).coerceAtLeast(minY)
        val cx = anchor.first.coerceIn(0f, 1f)
        val cy = anchor.second.coerceIn(0f, 1f)
        val x = (l + w * cx - badgeWidth / 2f).coerceIn(minX, maxX)
        val y = (t + h * cy - badgeHeight / 2f).coerceIn(minY, maxY)
        return x to y
    }

    /** 拖动校准：由标签左上角位置（视图坐标）反算标签中心在车图显示矩形内的比例。 */
    fun anchorFromTopLeft(rect: FloatArray, topLeftX: Float, topLeftY: Float, badgeWidth: Float, badgeHeight: Float): Pair<Float, Float> {
        val w = rect[2].coerceAtLeast(1f)
        val h = rect[3].coerceAtLeast(1f)
        val cx = ((topLeftX + badgeWidth / 2f - rect[0]) / w).coerceIn(0f, 1f)
        val cy = ((topLeftY + badgeHeight / 2f - rect[1]) / h).coerceIn(0f, 1f)
        return cx to cy
    }
}
