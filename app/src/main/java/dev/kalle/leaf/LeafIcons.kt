package dev.kalle.leaf

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp
import kotlin.math.cos
import kotlin.math.sin

/** Hand-drawn-feeling line icons in a 24-unit box: round caps, one stroke weight. */
internal object LeafIcons {
    private fun icon(name: String, vararg strokes: String, fills: List<String> = emptyList(), weight: Float = 1.7f) =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
            strokes.forEach { addPath(addPathNodes(it), stroke = SolidColor(Color.Black), strokeLineWidth = weight,
                strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) }
            fills.forEach { addPath(addPathNodes(it), fill = SolidColor(Color.Black)) }
        }.build()

    private fun n(value: Double) = String.format(java.util.Locale.US, "%.3f", value)
    private fun circle(cx: Float, cy: Float, r: Float) =
        "M${n((cx - r).toDouble())},${n(cy.toDouble())} a${n(r.toDouble())},${n(r.toDouble())} 0 1,0 ${n(2.0 * r)},0 a${n(r.toDouble())},${n(r.toDouble())} 0 1,0 ${n(-2.0 * r)},0"

    private fun rays(count: Int, inner: Float, outer: Float, offset: Double = 0.0) = (0 until count).joinToString(" ") { i ->
        val a = offset + i * 2 * Math.PI / count
        "M${n(12 + cos(a) * inner)},${n(12 + sin(a) * inner)} L${n(12 + cos(a) * outer)},${n(12 + sin(a) * outer)}"
    }

    val Refresh = icon("Refresh", "M20 10a8 8 0 1 0-2 8M20 4v6h-6")
    val Audio = icon("Audiobook", "M4 14v-3a8 8 0 0 1 16 0v3M4 12h3v8H4zM17 12h3v8h-3z")
    // Google Material outlined skip symbols: integrated, fully outlined numerals. See assets/licenses.
    val Back30 = icon("Back 30 seconds", fills=listOf("M12 5V1L7 6l5 5V7c3.31 0 6 2.69 6 6s-2.69 6-6 6-6-2.69-6-6H4c0 4.42 3.58 8 8 8s8-3.58 8-8-3.58-8-8-8zm-2.44 8.49h.45c.21 0 .37-.05.48-.16s.16-.25.16-.43c0-.08-.01-.15-.04-.22s-.06-.12-.11-.17-.11-.09-.18-.11-.16-.04-.25-.04c-.08 0-.15.01-.22.03s-.13.05-.18.1-.09.09-.12.15-.05.13-.05.2h-.85c0-.18.04-.34.11-.48s.17-.27.3-.37.27-.18.44-.23.35-.08.54-.08c.21 0 .41.03.59.08s.33.13.46.23.23.23.3.38.11.33.11.53c0 .09-.01.18-.04.27s-.07.17-.13.25-.12.15-.2.22-.17.12-.28.17c.24.09.42.21.54.39s.18.38.18.61c0 .2-.04.38-.12.53s-.18.29-.32.39-.29.19-.48.24-.38.08-.6.08c-.18 0-.36-.02-.53-.07s-.33-.12-.46-.23-.25-.23-.33-.38-.12-.34-.12-.55h.85c0 .08.02.15.05.22s.07.12.13.17.12.09.2.11.16.04.25.04c.1 0 .19-.01.27-.04s.15-.07.2-.12.1-.11.13-.18.04-.15.04-.24c0-.11-.02-.21-.05-.29s-.08-.15-.14-.2-.13-.09-.22-.11-.18-.04-.29-.04h-.47v-.65zm5.74.75c0 .32-.03.6-.1.82s-.17.42-.29.57-.28.26-.45.33-.37.1-.59.1-.41-.03-.59-.1-.33-.18-.46-.33-.23-.34-.3-.57-.11-.5-.11-.82v-.74c0-.32.03-.6.1-.82s.17-.42.29-.57.28-.26.45-.33.37-.1.59-.1.41.03.59.1.33.18.46.33.23.34.3.57.11.5.11.82v.74zm-.85-.86c0-.19-.01-.35-.04-.48s-.07-.23-.12-.31-.11-.14-.19-.17-.16-.05-.25-.05-.18.02-.25.05-.14.09-.19.17-.09.18-.12.31-.04.29-.04.48v.97c0 .19.01.35.04.48s.07.24.12.32.11.14.19.17.16.05.25.05.18-.02.25-.05.14-.09.19-.17.09-.19.11-.32c.03-.13.04-.29.04-.48v-.97z"))
    val Forward30 = icon("Forward 30 seconds", fills=listOf("M18 13c0 3.31-2.69 6-6 6s-6-2.69-6-6 2.69-6 6-6v4l5-5-5-5v4c-4.42 0-8 3.58-8 8s3.58 8 8 8 8-3.58 8-8h-2zm-7.46 2.22c-.06.05-.12.09-.2.12s-.17.04-.27.04c-.09 0-.17-.01-.25-.04s-.14-.06-.2-.11-.1-.1-.13-.17-.05-.14-.05-.22h-.85c0 .21.04.39.12.55s.19.28.33.38.29.18.46.23.35.07.53.07c.21 0 .41-.03.6-.08s.34-.14.48-.24.24-.24.32-.39.12-.33.12-.53c0-.23-.06-.44-.18-.61s-.3-.3-.54-.39c.1-.05.2-.1.28-.17s.15-.14.2-.22.1-.16.13-.25.04-.18.04-.27c0-.2-.04-.37-.11-.53s-.17-.28-.3-.38-.28-.18-.46-.23-.37-.08-.59-.08c-.19 0-.38.03-.54.08s-.32.13-.44.23-.23.22-.3.37-.11.3-.11.48h.85c0-.07.02-.14.05-.2s.07-.11.12-.15.11-.07.18-.1.14-.03.22-.03c.1 0 .18.01.25.04s.13.06.18.11.08.11.11.17.04.14.04.22c0 .18-.05.32-.16.43s-.26.16-.48.16h-.43v.66h.45c.11 0 .2.01.29.04s.16.06.22.11.11.12.14.2.05.18.05.29c0 .09-.01.17-.04.24s-.08.11-.13.17zm3.9-3.44c-.18-.07-.37-.1-.59-.1s-.41.03-.59.1-.33.18-.45.33-.23.34-.29.57-.1.5-.1.82v.74c0 .32.04.6.11.82s.17.42.3.57.28.26.46.33.37.1.59.1.41-.03.59-.1.33-.18.45-.33.22-.34.29-.57.1-.5.1-.82v-.74c0-.32-.04-.6-.11-.82s-.17-.42-.3-.57-.28-.26-.46-.33zm.01 2.57c0 .19-.01.35-.04.48s-.06.24-.11.32-.11.14-.19.17-.16.05-.25.05-.18-.02-.25-.05-.14-.09-.19-.17-.09-.19-.12-.32-.04-.29-.04-.48v-.97c0-.19.01-.35.04-.48s.06-.23.12-.31.11-.14.19-.17.16-.05.25-.05.18.02.25.05.14.09.19.17.09.18.12.31.04.29.04.48v.97z"))
    val Pause = icon("Pause", "M9 5v14M15 5v14")
    val Play = icon("Play", "M8 5l11 7-11 7z")
    val Stop = icon("Stop", "M6 6h12v12H6z")
    val Note = icon("Book note", "M5 3h14v18H5z", "M8 8h8M8 12h8M8 16h5")
    val Comment = icon("Comment", "M6 4h12a3 3 0 0 1 3 3v8a3 3 0 0 1-3 3h-7l-6 3v-3a3 3 0 0 1-2-3V7a3 3 0 0 1 3-3z", "M7 9h10M7 13h6")
    val Copy = icon("Copy", "M9 8h10a1.5 1.5 0 0 1 1.5 1.5v10A1.5 1.5 0 0 1 19 21H9a1.5 1.5 0 0 1-1.5-1.5v-10A1.5 1.5 0 0 1 9 8z", "M4 16V4.5A1.5 1.5 0 0 1 5.5 3H16")
    val Cog = ImageVector.Builder("Cog", 24.dp, 24.dp, 24f, 24f).apply {
        addPath(addPathNodes(circle(12f, 12f, 6f)), stroke = SolidColor(Color.Black), strokeLineWidth = 1.7f)
        addPath(addPathNodes(circle(12f, 12f, 2.3f)), stroke = SolidColor(Color.Black), strokeLineWidth = 1.7f)
        addPath(addPathNodes(rays(8, 6.6f, 9f, Math.PI / 8)), stroke = SolidColor(Color.Black), strokeLineWidth = 3.1f,
            strokeLineCap = StrokeCap.Round)
    }.build()
    val Sun = icon("Sun", circle(12f, 12f, 4f), rays(8, 7f, 9.3f))
    val Moon = icon("Moon", "M19.5 14.6A7.8 7.8 0 1 1 9.4 4.5a6.2 6.2 0 0 0 10.1 10.1z")
    val Brightness = icon("Brightness", circle(12f, 12f, 8f), fills = listOf("M12 4a8 8 0 0 1 0 16z"))
    val Contents = icon("Contents", "M9 7h10", "M9 12h10", "M9 17h7",
        fills = listOf(circle(5f, 7f, 1.2f), circle(5f, 12f, 1.2f), circle(5f, 17f, 1.2f)))
    val Book = icon("Reading", "M12 6Q7 3 2 5v14q5-2 10 1 5-3 10-1V5q-5-2-10 1v14")
    val Shelf = icon("Shelf", "M5 19V7.5", "M9 19V5", "M13.5 19l2.6-11", "M19 19V9", "M3 19.5h18")
    val ListRows = icon("List", "M4 6.5h4", "M4 12h4", "M4 17.5h4", "M11 6.5h9", "M11 12h9", "M11 17.5h6")
    val Search = icon("Search", circle(10.5f, 10.5f, 6f), "M15 15l5 5")
    val More = icon("More", fills = listOf(circle(12f, 5.5f, 1.6f), circle(12f, 12f, 1.6f), circle(12f, 18.5f, 1.6f)))
    val Back = icon("Back", "M14.5 5.5L8 12l6.5 6.5")
    val Close = icon("Close", "M6.5 6.5l11 11", "M17.5 6.5l-11 11")
    val Fit = icon("Fit", "M4 9V5h4", "M20 9V5h-4", "M4 15v4h4", "M20 15v4h-4")
    val Font = icon("Font", "M5 18l5-12 5 12", "M7 14h6", "M16.5 12.5c.6-1 1.6-1.5 2.7-1.2 1 .3 1.3 1.1 1.3 2.1V18", "M20.5 15.2c-2.6-.3-4.2.4-4.2 1.6 0 1.6 2.5 1.6 4.2-.2")
    val TextSize = icon("TextSize", "M3 18l4.2-10 4.2 10", "M4.6 14.5h5.2", "M13 18l3.3-7.5 3.3 7.5", "M14.3 15.5h4")
    val Eye = icon("Eye", "M2 12Q12 0 22 12Q12 24 2 12z", circle(12f, 12f, 3f))
    val EyeOff = icon("EyeOff",
        "M9 6.4C10 6.1 11 6 12 6c4 0 7.4 2.1 10 6-1 1.5-2.1 2.8-3.4 3.8",
        "M5.4 8.2C4.1 9.2 3 10.5 2 12c2.6 3.9 6 6 10 6 1.9 0 3.7-.5 5.4-1.4",
        "M9.9 9.9a3 3 0 0 0 4.2 4.2", "M12.9 9.1a3 3 0 0 1 2 2", "M3 3l18 18")
    val Star = icon("Favourite", "M12 3l2.8 5.7 6.3.9-4.5 4.4 1.1 6.2-5.7-3-5.7 3 1.1-6.2-4.5-4.4 6.3-.9z")
    val Pin = icon("Pin", "M9 3h6l-1 6 4 4H6l4-4z", "M12 13v8")
    val Pen = icon("Edit", "M5 19l.9-3.9L15.4 5.6a1.9 1.9 0 0 1 2.7 0l.3.3a1.9 1.9 0 0 1 0 2.7L8.9 18.1z", "M13.6 7.4l3 3", "M4 21h6")
    val Drag = icon("Drag", "M8 7h8M8 12h8M8 17h8")
    val Plus = icon("Plus", "M12 5v14M5 12h14")
    val Expand = icon("Expand", "M6 9l6 6 6-6")
    val Collapse = icon("Collapse", "M6 15l6-6 6 6")
    val Checklist = icon("Checklist", "M3 6l2 2 3-4M3 13l2 2 3-4M11 6h10M11 13h10M11 20h7")
    val Folder = icon("Folder", "M3.5 7.5a2 2 0 0 1 2-2h4l2 2h7a2 2 0 0 1 2 2v7.5a2 2 0 0 1-2 2h-13a2 2 0 0 1-2-2z")
    /** A teacup with steam: the little sign-off on empty states. */
    val Teacup = icon("Teacup", "M4.5 11h12v2.5a5 5 0 0 1-5 5h-2a5 5 0 0 1-5-5z", "M16.5 12.2h1.2a2.1 2.1 0 0 1 0 4.2h-1.6",
        "M3.5 20.5h15", "M9 4.2c-.9 1 .9 1.8 0 3", "M12.4 3.5c-.9 1 .9 1.8 0 3")
}
