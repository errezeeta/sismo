@file:OptIn(ExperimentalTextApi::class)
package dev.javi.sismo.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.*
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import dev.javi.sismo.Kind
import dev.javi.sismo.R
import dev.javi.sismo.Stage

/** Tinta sobre papel de electrocardiograma. De noche, el mismo papel en negativo. */
@Immutable
data class Ink(
    val night: Boolean,
    val paper: Color, val fine: Color, val coarse: Color,
    val ink: Color, val soft: Color,
    /** La aguja: lo que está pasando ahora y lo que se puede tocar. */
    val pen: Color, val onPen: Color,
    val sleep: Color, val move: Color,
) {
    fun of(kind: Kind) = when (kind) { Kind.SLEEP -> sleep; Kind.MOVE -> move; Kind.BODY -> ink }
    fun of(stage: Stage) = when (stage) {
        Stage.AWAKE -> pen
        Stage.REM -> if (night) Color(0xFFD7A6FF) else Color(0xFF9A3FC4)
        Stage.LIGHT -> if (night) Color(0xFF8E97FF) else Color(0xFF6C74EE)
        Stage.DEEP -> if (night) Color(0xFF5560E8) else Color(0xFF2F2C9E)
    }
}

val Paper = Ink(
    false, Color(0xFFFFEDEA), Color(0xFFFBDAD5), Color(0xFFF2B5AD), Color(0xFF1C1738), Color(0xFF655978),
    Color(0xFFC91F3A), Color.White, Color(0xFF4F45C9), Color(0xFF08704F),
)
val Carbon = Ink(
    true, Color(0xFF14112C), Color(0xFF1F1B40), Color(0xFF332D61), Color(0xFFFFE6E1), Color(0xFFABA3CE),
    Color(0xFFFF7A70), Color(0xFF14112C), Color(0xFFA197FF), Color(0xFF5AD6A8),
)
val LocalInk = staticCompositionLocalOf { Paper }

private fun face(weight: Int, width: Float, size: Float) = Font(
    R.font.bricolage, FontWeight(weight),
    variationSettings = FontVariation.Settings(FontVariation.weight(weight), FontVariation.width(width), FontVariation.Setting("opsz", size)),
)
private val Title = FontFamily(face(800, 78f, 72f))
private val Text = FontFamily(face(400, 100f, 14f), face(600, 100f, 14f))
private val Machine = FontFamily(
    Font(R.font.martian, FontWeight.Normal, variationSettings = FontVariation.Settings(FontVariation.weight(400), FontVariation.width(75f))),
    Font(R.font.martian, FontWeight.SemiBold, variationSettings = FontVariation.Settings(FontVariation.weight(650), FontVariation.width(75f))),
)

object Type {
    val hero = TextStyle(fontFamily = Title, fontWeight = FontWeight.ExtraBold, fontSize = 60.sp, lineHeight = 60.sp, letterSpacing = (-.02).em)
    val title = TextStyle(fontFamily = Title, fontWeight = FontWeight.ExtraBold, fontSize = 34.sp, lineHeight = 36.sp, letterSpacing = (-.01).em)
    val value = TextStyle(fontFamily = Title, fontWeight = FontWeight.ExtraBold, fontSize = 27.sp, lineHeight = 30.sp)
    val lead = TextStyle(fontFamily = Text, fontSize = 19.sp, lineHeight = 26.sp)
    val body = TextStyle(fontFamily = Text, fontSize = 15.sp, lineHeight = 21.sp)
    val strong = body.copy(fontWeight = FontWeight.SemiBold)
    /** Lo que imprime la máquina: horas, escalas y lecturas. */
    val print = TextStyle(fontFamily = Machine, fontSize = 11.sp, lineHeight = 16.sp)
    val printBold = print.copy(fontWeight = FontWeight.SemiBold)
}

@Composable
fun Inked(night: Boolean, content: @Composable () -> Unit) {
    val target = if (night) Carbon else Paper
    // El papel vira de uno a otro; el resto de la tinta cambia con él.
    val paper by animateColorAsState(target.paper, tween(420), label = "papel")
    val ink = target.copy(paper = paper)
    val scheme = (if (night) darkColorScheme() else lightColorScheme()).copy(
        primary = target.pen, onPrimary = target.onPen, background = target.paper, surface = target.paper, onSurface = target.ink, onBackground = target.ink,
        surfaceContainerHigh = target.fine, onSurfaceVariant = target.soft,
    )
    MaterialTheme(scheme) { CompositionLocalProvider(LocalInk provides ink, content = content) }
}
