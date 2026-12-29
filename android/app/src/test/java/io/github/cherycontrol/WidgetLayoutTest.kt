package io.github.cherycontrol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 桌面小组件布局只能使用 RemoteViews 允许的类。
 * 0.6.17 曾在小组件布局里使用 `<View>`（RemoteViews 不支持 android.view.View），
 * 导致桌面加载小组件失败；这里用纯文本扫描防止再次引入。
 */
class WidgetLayoutTest {
    // AOSP RemoteViews 允许在布局中出现的类（布局 + 控件）。
    private val allowed = setOf(
        "FrameLayout", "LinearLayout", "RelativeLayout", "GridLayout", "GridView", "ListView",
        "StackView", "ViewFlipper", "AdapterViewFlipper",
        "TextView", "ImageView", "ImageButton", "Button", "ProgressBar", "Chronometer",
        "AnalogClock", "TextClock", "CheckBox", "RadioButton", "RadioGroup", "Switch", "ToggleButton"
    )

    private fun layoutDir(): File {
        for (candidate in listOf("src/main/res/layout", "app/src/main/res/layout")) {
            val dir = File(candidate)
            if (dir.isDirectory) return dir
        }
        error("layout directory not found from ${File(".").absolutePath}")
    }

    private fun widgetLayouts(): List<File> = layoutDir().listFiles { f ->
        f.isFile && (f.name.startsWith("widget_dynamic") || f.name.startsWith("vehicle_widget")) && f.name.endsWith(".xml")
    }!!.sortedBy { it.name }

    @Test
    fun widgetLayoutsOnlyUseRemoteViewsSupportedClasses() {
        val files = widgetLayouts()
        assertTrue("expected widget layouts", files.size >= 6)
        for (file in files) {
            val text = file.readText()
            val tags = Regex("<([A-Za-z][A-Za-z0-9_.]*)").findAll(text).map { it.groupValues[1] }.toSet()
            val bad = tags - allowed
            assertEquals("${file.name} 使用了 RemoteViews 不支持的标签: $bad", emptySet<String>(), bad)
        }
    }

    @Test
    fun mainAndSmallLayoutsExposeSameIds() {
        val dir = layoutDir()
        val main = Regex("@\\+id/(widget_[A-Za-z0-9_]+)").findAll(File(dir, "widget_dynamic.xml").readText()).map { it.groupValues[1] }.toSet()
        val small = Regex("@\\+id/(widget_[A-Za-z0-9_]+)").findAll(File(dir, "widget_dynamic_small.xml").readText()).map { it.groupValues[1] }.toSet()
        assertEquals("主卡与 2x2 卡必须提供同一组 id，Provider 才能复用同一套重置逻辑", main, small)
    }

    @Test
    fun defaultWidgetsHaveValidPreviews() {
        for (name in listOf("vehicle_widget.xml", "vehicle_widget_wide.xml", "vehicle_widget_small.xml")) {
            val file = File(layoutDir(), name)
            assertTrue("$name 缺失", file.isFile)
            assertTrue("$name 应包含电量预览条", file.readText().contains("widget_bar_preview"))
        }
    }
}
