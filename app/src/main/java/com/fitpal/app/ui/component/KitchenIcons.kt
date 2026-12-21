package com.fitpal.app.ui.component

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.fitpal.app.domain.Kitchen
import com.fitpal.app.ui.theme.GoldLight
import com.fitpal.app.ui.theme.LookState

/** FitPal's own line icons for food and kitchen tools (spec 22): food is gold, tools are blue. */
object KitchenIcons {
    private fun line(name: String, path: String): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).addPath(
            pathData = addPathNodes(path), stroke = SolidColor(Color.Black), strokeLineWidth = 1.7f,
            strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round
        ).build()

    private fun circle(x: Float, y: Float, r: Float) = "M${x - r} ${y}a$r $r 0 1 0 ${2 * r} 0a$r $r 0 1 0 ${-2 * r} 0z"

    private val food: Map<Kitchen.FoodIcon, ImageVector> by lazy {
        mapOf(
            Kitchen.FoodIcon.MEAT to line("meat", "M9 15c-1.7 -3.5 -1 -7.5 1.8 -9.7c3 -2.3 6.9 -1.7 8.5 0.7c1.6 2.5 0.8 6 -1.9 7.9C14.800 15.700 12 16 9 15zM9 15l-3 3M6 18a1.700 1.700 0 1 0 -2 2a1.700 1.700 0 1 0 2.800 -0.300"),
            Kitchen.FoodIcon.FISH to line("fish", "M3 12c3 -5 9 -6.500 13 -3l4.500 -3v12l-4.500 -3c-4 3.500 -10 2 -13 -3zM7.500 11.500h0.010"),
            Kitchen.FoodIcon.EGG to line("egg", "M12 3c3.600 0 6.500 5.500 6.500 10a6.500 6.500 0 0 1 -13 0C5.500 8.500 8.400 3 12 3z"),
            Kitchen.FoodIcon.MILK to line("milk", "M8 3h8v3l2 4v11H6V10l2 -4zM8 6h8M6 13h12"),
            Kitchen.FoodIcon.CHEESE to line("cheese", "M3 13L14 5.500c4 0.500 7 3.500 7 7.500v6H3zM3 13h18" + circle(9f, 16f, .7f) + circle(15f, 16.5f, .7f)),
            Kitchen.FoodIcon.BUTTER to line("butter", "M3 11l5 -4h13v7l-5 4H3zM3 11h13v7M16 11l5 -4"),
            Kitchen.FoodIcon.LEAF to line("leaf", "M5 19C4 11 9 5 20 4c0 10 -5 15.500 -13 14M5 19c2 -4.500 5 -7.500 9 -9.500"),
            Kitchen.FoodIcon.BERRY to line("berry", circle(8f, 14.5f, 4.5f) + circle(16f, 15.5f, 4.5f) + circle(12.5f, 7.5f, 4f)),
            Kitchen.FoodIcon.BREAD to line("bread", "M6 20V11.500C3 10 3.500 5 8 5h8c4.500 0 5 5 2 6.500V20z"),
            Kitchen.FoodIcon.GRAIN to line("grain", "M12 21V9M12 9c-2 -1 -3 -3 -2.500 -6C12 4 12.500 6 12 9zM12 9c2 -1 3 -3 2.500 -6M12 14c-2.500 0 -4.500 -1.500 -5 -4c2.500 -0.300 4.500 1 5 4zM12 14c2.500 0 4.500 -1.500 5 -4c-2.500 -0.300 -4.500 1 -5 4z"),
            Kitchen.FoodIcon.JAR to line("jar", "M7 7h10v2l1.500 2.500V19a2 2 0 0 1 -2 2h-9a2 2 0 0 1 -2 -2v-7.500L7 9zM8 4h8v3H8zM9 14h6"),
            Kitchen.FoodIcon.SHAKER to line("shaker", "M8 9h8l1 10a2 2 0 0 1 -2 2H9a2 2 0 0 1 -2 -2zM8.500 9a3.500 3.500 0 0 1 7 0M11 6.700h0.010M13 6.700h0.010"),
            Kitchen.FoodIcon.DROP to line("drop", "M12 3.500c3.500 4.500 6 7.200 6 10.500a6 6 0 0 1 -12 0c0 -3.300 2.500 -6 6 -10.500z"),
            Kitchen.FoodIcon.CUP to line("cup", "M5 8h12v6a5 5 0 0 1 -5 5h-2a5 5 0 0 1 -5 -5zM17 10h1.500a2 2 0 0 1 0 5H17")
        )
    }
    private val tool: Map<Kitchen.ToolIcon, ImageVector> by lazy {
        mapOf(
            Kitchen.ToolIcon.PAN to line("pan", circle(9f, 14.5f, 6f) + circle(9f, 14.5f, 3f) + "M13.500 10l7 -7"),
            Kitchen.ToolIcon.POT to line("pot", "M5 11h14v6a3 3 0 0 1 -3 3H8a3 3 0 0 1 -3 -3zM2.500 13H5M19 13h2.500M9.500 8c-1 -1.500 1 -2.500 0 -4M14.500 8c-1 -1.500 1 -2.500 0 -4"),
            Kitchen.ToolIcon.BOWL to line("bowl", "M3 11h18a9 9 0 0 1 -5.500 8.300v0.700h-7v-0.700A9 9 0 0 1 3 11z"),
            Kitchen.ToolIcon.WHISK to line("whisk", "M3.500 20.500l6 -6M9.500 14.500C7 9.500 13 3.500 17.500 3.500c3 0 3 1 3 3c0 4.500 -6 10.500 -11 8zM9.500 14.500L19 5"),
            Kitchen.ToolIcon.SPATULA to line("spatula", "M12 21v-9M8 3h8v6a3 3 0 0 1 -3 3h-2a3 3 0 0 1 -3 -3zM10.700 6v3M13.300 6v3"),
            Kitchen.ToolIcon.KNIFE to line("knife", "M20 3.500c1 5.500 -2.500 10 -8.500 12.500l-2.500 -2.500zM9 13.500L4 20"),
            Kitchen.ToolIcon.BOARD to line("board", "M6 6h12a2 2 0 0 1 2 2v8a2 2 0 0 1 -2 2H6a2 2 0 0 1 -2 -2V8a2 2 0 0 1 2 -2z" + circle(16.5f, 9.5f, 1f)),
            Kitchen.ToolIcon.OVEN to line("oven", "M6 4h12a2 2 0 0 1 2 2v12a2 2 0 0 1 -2 2H6a2 2 0 0 1 -2 -2V6a2 2 0 0 1 2 -2zM4 9h16M8 6.500h0.010M11 6.500h0.010M8 12h8v5H8z"),
            Kitchen.ToolIcon.BLENDER to line("blender", "M7 3h10l-1.500 11h-7zM8.500 14L7 20.500h10L15.500 14M17 5h2.500v5h-3"),
            Kitchen.ToolIcon.SPOON to line("spoon", "M8.500 4.500c2.500 -1.500 5.500 0.500 5.500 3.500c0 2 -1 3.500 -2.500 4L8 21M8.500 4.500C6.500 6 7 11 11.500 12")
        )
    }

    fun food(name: String): ImageVector = food.getValue(Kitchen.icon(name))
    fun tool(name: String): ImageVector = tool.getValue(Kitchen.toolIcon(name))
}

/** Tools' own colour, so they never read as food. */
val ToolColor: Color get() = if (LookState.colors.isLight) Color(0xFF3F5E9E) else Color(0xFFB7C6EA)

/** An icon on its soft tile. */
@Composable
fun KitchenIcon(name: String, isTool: Boolean = false, size: Dp = 38.dp) {
    val tint = if (isTool) ToolColor else GoldLight
    Box(Modifier.size(size).clip(RoundedCornerShape(12.dp)).background(tint.copy(alpha = 0.12f)), contentAlignment = Alignment.Center) {
        Icon(if (isTool) KitchenIcons.tool(name) else KitchenIcons.food(name), contentDescription = null, tint = tint, modifier = Modifier.size(size * 0.58f))
    }
}
