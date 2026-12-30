package dev.javi.sismo.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/** Los signos, trazados con la misma pluma que las gráficas. */
object Glyphs {
    private fun pen(name: String, path: String) = ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f)
        .addPath(addPathNodes(path), stroke = SolidColor(Color.Black), strokeLineWidth = 2.1f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round).build()

    val Left = pen("antes", "M14.5 5.5L8 12L14.5 18.5")
    val Right = pen("después", "M9.5 5.5L16 12L9.5 18.5")
    val Back = pen("volver", "M20 12H4.5M11 5.5L4.5 12L11 18.5")
    val Share = pen("compartir", "M12 14.5V3.5M7.5 8L12 3.5L16.5 8M5 12.5V20H19V12.5")
    /** Dos escalas con su marca, como las de cada medida. */
    val Settings = pen("ajustes", "M4 8H20M4 16H20M9 4.8V11.2M15 12.8V19.2")
    val Less = pen("menos", "M5.5 12H18.5")
    val More = pen("más", "M5.5 12H18.5M12 5.5V18.5")
}
