package com.fitpal.app

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Source checks for two design rules the user set (DESIGN_SYSTEM.md §10, the 1 Dec 2026 review #7 and #8), so a
 * later change can't quietly undo them. Unit tests run from the app module, so paths start at `src/`.
 */
class DesignRulesTest {

    private val ui = File("src/main/java/com/fitpal/app/ui")

    private fun source(path: String): String = File(ui, path).readText()

    /** The body of `fun name(` up to the next top-level declaration. */
    private fun body(src: String, name: String): String {
        val start = src.indexOf("fun $name(")
        assertTrue("fun $name not found", start >= 0)
        val next = Regex("\n(?:@Composable|fun |private fun |internal fun |/\\*\\*)").find(src, start + 10)?.range?.first ?: src.length
        return src.substring(start, next)
    }

    @Test
    fun floatingControlsUseTheFullFrost() {
        val flow = source("component/MealFlow.kt")
        for (name in listOf("MealTypePills", "LogBar")) {
            assertFalse("$name must not float on glassSoft()", body(flow, name).contains("glassSoft"))
            // Glow's glass() is only a tint; floating controls need the real blur (21 Dec 2026, bug 3).
            assertTrue("$name must float on floatingFrost()", body(flow, name).contains("floatingFrost("))
        }
    }

    @Test
    fun everyLoggingScreenEndsWithTheMealBottom() {
        val screens = listOf(
            "screen/analysis/AnalysisScreen.kt", "screen/describe/DescribeFoodScreen.kt",
            "screen/manual/ManualEntryScreen.kt", "screen/meal/MealScreen.kt"
        )
        for (path in screens) {
            val src = source(path)
            assertTrue("$path should use FloatingBottomBox", src.contains("FloatingBottomBox("))
            assertTrue("$path should use MealTypePills", src.contains("MealTypePills("))
            assertFalse("$path should not use the old MealTypeSelector", src.contains("MealTypeSelector("))
        }
    }
}
