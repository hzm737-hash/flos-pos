package cz.flos.pos.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * The Flos look: the colours of the lotus logo (lapis blue, gold, turquoise) on warm cream, soft
 * rounded shapes, and a very light line drawing of food in the background.
 */
object FlosColors {
    val Lapis = Color(0xFF1F4E86)
    val LapisDeep = Color(0xFF123C69)
    val Gold = Color(0xFFE9B949)
    val GoldDeep = Color(0xFFC98F2A)
    val Turquoise = Color(0xFF2E9F97)
    val TurquoiseLight = Color(0xFF3FB8AF)
    val Tomato = Color(0xFFE2674F)
    val Basil = Color(0xFF4E9A5B)
    val Plum = Color(0xFF8B5FBF)
    val Sky = Color(0xFF4A90D9)
    val Cream = Color(0xFFFBF7EE)
    val Success = Color(0xFF2E9E62)

    /** Soft colours for tiles and icon circles, in the order they are given out. */
    val tiles: List<Color> = listOf(Lapis, Turquoise, GoldDeep, Tomato, Basil, Plum, Sky, Color(0xFFD9822B), Color(0xFF3A7D7B))
}

/** The Flos lotus as a vector, drawn from the same shapes as the app icon (icon/flos-lotus.svg). */
val LotusIcon: ImageVector by lazy {
    val gold = SolidColor(FlosColors.Gold)
    val deep = SolidColor(FlosColors.GoldDeep)
    val turq = SolidColor(FlosColors.TurquoiseLight)
    val parts = listOf(
        deep to "M52.6,70 L55.4,70 L55.4,86 Q54,87.5 52.6,86 Z",
        gold to "M54,66 C44,62 34,54 27,45 C28,57 40,66 54,66 Z",
        gold to "M54,66 C64,62 74,54 81,45 C80,57 68,66 54,66 Z",
        turq to "M54,64 C47,54 41,42 35,32 C33,48 41,60 54,64 Z",
        turq to "M54,64 C61,54 67,42 73,32 C75,48 67,60 54,64 Z",
        gold to "M54,21 C61,34 63,50 54,64 C45,50 47,34 54,21 Z",
        deep to "M43,59 C48,62 60,62 65,59 L54,73 Z",
        deep to "M54,74 C45,72 39,64 38,53 C45,58 51,64 54,74 Z",
        deep to "M54,74 C63,72 69,64 70,53 C63,58 57,64 54,74 Z",
    )
    ImageVector.Builder("FlosLotus", 108.dp, 108.dp, 108f, 108f).apply {
        // Cropped to the flower (x 26–82, y 20–88), so it fills its box.
        parts.forEach { (brush, d) -> addPath(PathParser().parsePathString(d).toNodes(), fill = brush) }
    }.build()
}

/** The lotus at [size]. */
@Composable
fun Lotus(size: Dp, modifier: Modifier = Modifier) {
    Image(LotusIcon, contentDescription = null, modifier = modifier.size(size))
}

/**
 * The screen background: warm cream with a faint line drawing of pizza, tomatoes, basil, olives,
 * chilli and coffee, and the lotus large and light in a corner. Light enough that text on top
 * always reads easily.
 */
@Composable
fun FlosBackground(modifier: Modifier = Modifier, watermark: Boolean = true, content: @Composable BoxScope.() -> Unit) {
    val dark = isSystemInDarkTheme()
    val line = if (dark) Color.White.copy(alpha = 0.045f) else FlosColors.LapisDeep.copy(alpha = 0.055f)
    Box(modifier.fillMaxSize()) {
        Canvas(Modifier.fillMaxSize()) { foodPattern(line) }
        if (watermark) Image(LotusIcon, contentDescription = null,
            modifier = Modifier.align(Alignment.BottomEnd).size(300.dp).alpha(if (dark) 0.05f else 0.08f))
        content()
    }
}

private enum class Doodle { PIZZA, TOMATO, BASIL, OLIVE, CUP, CHILLI, WHEAT, LEMON }

/** The food drawing, repeated over the whole area in a loose, slightly turned grid. */
private fun DrawScope.foodPattern(color: Color) {
    val cell = 120.dp.toPx()
    val iconSize = 40.dp.toPx()
    val stroke = Stroke(width = 1.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
    val doodles = Doodle.entries
    var row = 0
    var y = -cell / 3
    while (y < size.height + cell) {
        var col = 0
        var x = if (row % 2 == 0) -cell / 4 else cell / 4
        while (x < size.width + cell) {
            val d = doodles[(row * 3 + col * 5) % doodles.size]
            val angle = ((row * 37 + col * 23) % 50 - 25).toFloat()
            translate(x, y) { rotate(angle, pivot = Offset(iconSize / 2, iconSize / 2)) { drawDoodle(d, iconSize, color, stroke) } }
            x += cell; col++
        }
        y += cell * 0.86f; row++
    }
}

private fun DrawScope.drawDoodle(d: Doodle, s: Float, color: Color, stroke: Stroke) {
    when (d) {
        Doodle.PIZZA -> {
            // A slice: crust arc on top, point at the bottom, three pepperoni.
            val p = Path().apply {
                moveTo(s * 0.5f, s * 0.98f); lineTo(s * 0.06f, s * 0.22f)
                quadraticTo(s * 0.5f, -s * 0.04f, s * 0.94f, s * 0.22f); close()
            }
            drawPath(p, color, style = stroke)
            drawArc(color, 200f, 140f, false, Offset(s * 0.06f, s * 0.08f), Size(s * 0.88f, s * 0.3f), style = stroke)
            drawCircle(color, s * 0.07f, Offset(s * 0.38f, s * 0.38f), style = stroke)
            drawCircle(color, s * 0.06f, Offset(s * 0.6f, s * 0.45f), style = stroke)
            drawCircle(color, s * 0.05f, Offset(s * 0.48f, s * 0.66f), style = stroke)
        }
        Doodle.TOMATO -> {
            drawCircle(color, s * 0.36f, Offset(s * 0.5f, s * 0.56f), style = stroke)
            val leaf = Path().apply {
                moveTo(s * 0.5f, s * 0.22f); lineTo(s * 0.36f, s * 0.12f)
                moveTo(s * 0.5f, s * 0.22f); lineTo(s * 0.64f, s * 0.12f)
                moveTo(s * 0.5f, s * 0.22f); lineTo(s * 0.5f, s * 0.05f)
            }
            drawPath(leaf, color, style = stroke)
        }
        Doodle.BASIL -> {
            val leaf = Path().apply {
                moveTo(s * 0.5f, s * 0.95f)
                cubicTo(s * 0.05f, s * 0.7f, s * 0.15f, s * 0.2f, s * 0.5f, s * 0.04f)
                cubicTo(s * 0.85f, s * 0.2f, s * 0.95f, s * 0.7f, s * 0.5f, s * 0.95f)
                moveTo(s * 0.5f, s * 0.95f); lineTo(s * 0.5f, s * 0.2f)
                moveTo(s * 0.5f, s * 0.6f); lineTo(s * 0.3f, s * 0.45f)
                moveTo(s * 0.5f, s * 0.45f); lineTo(s * 0.68f, s * 0.32f)
            }
            drawPath(leaf, color, style = stroke)
        }
        Doodle.OLIVE -> {
            drawOval(color, Offset(s * 0.15f, s * 0.3f), Size(s * 0.5f, s * 0.36f), style = stroke)
            drawCircle(color, s * 0.06f, Offset(s * 0.4f, s * 0.48f), style = stroke)
            drawOval(color, Offset(s * 0.45f, s * 0.52f), Size(s * 0.44f, s * 0.32f), style = stroke)
        }
        Doodle.CUP -> {
            val cup = Path().apply {
                moveTo(s * 0.12f, s * 0.38f); lineTo(s * 0.72f, s * 0.38f)
                lineTo(s * 0.66f, s * 0.8f); quadraticTo(s * 0.42f, s * 0.9f, s * 0.18f, s * 0.8f); close()
            }
            drawPath(cup, color, style = stroke)
            drawArc(color, -90f, 180f, false, Offset(s * 0.62f, s * 0.44f), Size(s * 0.24f, s * 0.22f), style = stroke)
            val steam = Path().apply {
                moveTo(s * 0.32f, s * 0.3f); cubicTo(s * 0.24f, s * 0.2f, s * 0.4f, s * 0.14f, s * 0.32f, s * 0.04f)
                moveTo(s * 0.52f, s * 0.3f); cubicTo(s * 0.44f, s * 0.2f, s * 0.6f, s * 0.14f, s * 0.52f, s * 0.04f)
            }
            drawPath(steam, color, style = stroke)
        }
        Doodle.CHILLI -> {
            val p = Path().apply {
                moveTo(s * 0.78f, s * 0.2f)
                cubicTo(s * 0.9f, s * 0.6f, s * 0.5f, s * 0.95f, s * 0.12f, s * 0.9f)
                cubicTo(s * 0.45f, s * 0.75f, s * 0.6f, s * 0.5f, s * 0.62f, s * 0.24f)
                close()
                moveTo(s * 0.7f, s * 0.22f); quadraticTo(s * 0.74f, s * 0.08f, s * 0.88f, s * 0.04f)
            }
            drawPath(p, color, style = stroke)
        }
        Doodle.WHEAT -> {
            val p = Path().apply {
                moveTo(s * 0.5f, s * 0.98f); lineTo(s * 0.5f, s * 0.1f)
                for (i in 0 until 4) {
                    val yy = s * (0.2f + i * 0.17f)
                    moveTo(s * 0.5f, yy + s * 0.12f); quadraticTo(s * 0.28f, yy + s * 0.06f, s * 0.3f, yy - s * 0.04f)
                    moveTo(s * 0.5f, yy + s * 0.12f); quadraticTo(s * 0.72f, yy + s * 0.06f, s * 0.7f, yy - s * 0.04f)
                }
            }
            drawPath(p, color, style = stroke)
        }
        Doodle.LEMON -> {
            drawOval(color, Offset(s * 0.12f, s * 0.24f), Size(s * 0.76f, s * 0.52f), style = stroke)
            drawCircle(color, s * 0.04f, Offset(s * 0.1f, s * 0.5f), style = stroke)
            drawArc(color, 200f, 60f, false, Offset(s * 0.24f, s * 0.34f), Size(s * 0.5f, s * 0.32f), style = stroke)
        }
    }
}

/** A soft card corner used across the new screens. */
val SoftCorner = androidx.compose.foundation.shape.RoundedCornerShape(22.dp)
