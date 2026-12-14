package app.linesikeep.android

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.scale
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

private data class LakeColors(val sky: Color, val ridge: Color, val hills: Color, val lake: Color,
                              val forest: Color, val pines: Color, val shore: Color)

private val seasons = listOf(
    LakeColors(Color(0xFFEDF4F2), Color(0xFFD0E0DF), Color(0xFFB2CCCC), Color(0xFF91B7B2),
        Color(0xFF69968D), Color(0xFF35655C), Color(0xFF214C46)),
    LakeColors(Color(0xFFEFF5EB), Color(0xFFD3E2D0), Color(0xFFBED8BD), Color(0xFF97BDA2),
        Color(0xFF68987C), Color(0xFF3E745B), Color(0xFF24513F)),
    LakeColors(Color(0xFFF8F4E7), Color(0xFFE8DBC1), Color(0xFFD7CEB0), Color(0xFFB1C2A6),
        Color(0xFF7B9F82), Color(0xFF467658), Color(0xFF2D5542)),
    LakeColors(Color(0xFFF8F0E5), Color(0xFFEBD9C5), Color(0xFFDEC4A3), Color(0xFFC09A79),
        Color(0xFFBA794D), Color(0xFF754E3D), Color(0xFF394C3C)),
)
private val nightLake = LakeColors(Color(0xFF1D2C2A), Color(0xFF2E4545), Color(0xFF38524F), Color(0xFF46605C),
    Color(0xFF1F423E), Color(0xFF102F2C), Color(0xFF0B211F))

// The illustration uses a 420 x 148 coordinate space. Cache the silhouettes as paths rather
// than creating a component or draw call per tree. The sky fades out behind the heading.
internal fun Modifier.calendarLandscape(month: Int, night: Boolean, compact: Boolean, stacked: Boolean) = drawWithCache {
    val season = month % 12 / 3
    val paint = if (night) nightLake else seasons[season]
    val random = Random(month * 31)
    val sx = size.width / 420f
    val sy = size.height / 148f
    fun slope(vararg points: Int) = Path().apply {
        moveTo(points.first().toFloat(), 148f)
        for (i in 0 until points.size - 2 step 2) {
            val x = points[i]
            val y = points[i + 1]
            for (p in x until points[i + 2]) {
                val k = (p - x).toFloat() / (points[i + 2] - x)
                lineTo(p.toFloat(), y + k * (points[i + 3] - y) + random.nextFloat() * 1.8f)
            }
        }
        lineTo(points[points.size - 2].toFloat(), 148f)
        close()
    }
    fun Path.fir(x: Float, y: Float, h: Float) {
        moveTo(x, y - h)
        for (i in 0..6) {
            val w = (.055f + i * .021f) * h
            val bottom = y - (.7f - i * .117f) * h
            lineTo(x + w * (.8f + .3f * random.nextFloat()), bottom)
            lineTo(x + w * .46f, bottom - h * .04f)
        }
        lineTo(x, y)
        for (i in 6 downTo 0) {
            val w = (.055f + i * .021f) * h
            val bottom = y - (.7f - i * .117f) * h
            lineTo(x - w * .46f, bottom - h * .04f)
            lineTo(x - w * (.8f + .3f * random.nextFloat()), bottom)
        }
        close()
    }
    val far = slope(0,115, 128,101, 201,77, 226,85, 245,77, 279,87, 336,57, 353,67, 375,62, 420,83)
    val middle = slope(0,129, 131,107, 161,92, 171,94, 206,80, 247,102, 296,84, 321,88, 384,66, 420,77)
    val near = slope(0,133, 116,113, 202,98, 234,102, 263,92, 299,103, 333,86, 370,89, 420,79)
    val forest = Path().apply {
        repeat(245) {
            val x = 70f + random.nextFloat() * 350f
            fir(x, 113f, 9f + 5f * sin(x * .042f) + random.nextFloat() * 9f + (x - 340f).coerceAtLeast(0f) * .22f)
        }
    }
    val banks = Path().apply {
        moveTo(0f, 107f); lineTo(130f, 112f); lineTo(218f, 128f); lineTo(130f, 127f)
        lineTo(215f, 148f); lineTo(0f, 148f); close()
        moveTo(260f, 117f); lineTo(420f, 89f); lineTo(420f, 120f); close()
        repeat(110) {
            val x = 300 + random.nextFloat() * 120
            fir(x, 111f - (x - 300f) * .16f, 8f + (x - 300f) * .23f * random.nextFloat())
        }
        repeat(55) {
            val x = 88 + random.nextFloat() * 95
            fir(x, 113f + (x - 91f) * .15f, 8f + (188f - x) * .39f * random.nextFloat())
        }
    }
    val shore = Path().apply {
        moveTo(285f,148f); lineTo(420f,112f); lineTo(420f,148f); close()
        repeat(35) {
            val x = 328 + random.nextFloat() * 92
            fir(x, 148f - (x - 305) * .25f, 10f + (x - 320) * (.13f + random.nextFloat() * .56f))
        }
    }
    val sun = Offset(274f + cos((month - 1).toFloat()) * 11f, if (compact) 82f else 76f)
    val radius = minOf(sy * 19f, sx * 18f)
    val reflection = Path().apply {
        repeat(140) {
            val x = if (it < 30) sun.x - 12f + random.nextFloat() * 16 else 90f + random.nextFloat() * 320
            val y = 110f + random.nextFloat() * 37
            moveTo(x,y); lineTo(x + 2 + random.nextFloat() * 16,y)
        }
    }
    val snow = if (night || season == 0) List(42) { Offset(145f + random.nextFloat() * 275, random.nextFloat() * 112) } else emptyList()
    val light = if (night) Color(0xFFF6DFB4) else Color(0xFFF5BA88)
    val glow = Brush.radialGradient(listOf(light.copy(alpha = if (night) .12f else .32f), light.copy(alpha = 0f)), sun, 104f)
    val water = Brush.verticalGradient(listOf(if (night) Color(0xFF668182) else Color(0xFFE6F0ED), paint.lake), 109f, 148f)
    val fade = Brush.horizontalGradient(0f to paint.sky, .29f to paint.sky.copy(alpha = .94f),
        .65f to paint.sky.copy(alpha = .3f), 1f to paint.sky.copy(alpha = 0f), endX = 270f)
    onDrawBehind {
        drawRect(paint.sky)
        scale(sx, sy, Offset.Zero) { drawRect(glow, size = Size(420f,148f)) }
        val center = Offset(sun.x * sx, sun.y * sy)
        drawCircle(light, radius, center)
        if (night) drawCircle(paint.sky, radius * .92f, center - Offset(radius * .45f, radius * .32f))
        scale(sx, sy, Offset.Zero) {
            drawPath(far, paint.ridge)
            drawPath(middle, paint.hills)
            drawPath(near, paint.lake)
            drawPath(forest, paint.forest)
            drawRect(water, Offset(0f,109f), Size(420f,39f))
            drawPath(reflection, Color.White.copy(alpha = .48f), style = androidx.compose.ui.graphics.drawscope.Stroke(.65f))
            drawPath(banks, paint.pines)
            drawPath(shore, paint.shore)
            drawRect(fade, size = Size(420f,148f))
            snow.forEach { drawCircle(Color.White.copy(alpha = .8f), .8f, it) }
            if (stacked) drawRect(paint.sky.copy(alpha = .82f), size = Size(420f,148f))
        }
    }
}
