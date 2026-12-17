package app.pakka.ui.theme

import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import app.pakka.R

/** Mukta (OFL-1.1) for all text, Hindi and Latin; weights 400, 500, 600 (UI-UX §3.2). */
val Mukta = FontFamily(
    Font(R.font.mukta_regular, FontWeight.Normal),
    Font(R.font.mukta_medium, FontWeight.Medium),
    Font(R.font.mukta_semibold, FontWeight.SemiBold),
)

/** Setup type scale, ratio 1.25 (sp). Body line height 1.55 for Devanagari matras, headings 1.3. */
object PakkaType {
    val caption = TextStyle(fontFamily = Mukta, fontSize = 15.sp, lineHeight = 1.55.em)
    val body = TextStyle(fontFamily = Mukta, fontSize = 19.sp, lineHeight = 1.55.em)
    val title = TextStyle(fontFamily = Mukta, fontWeight = FontWeight.SemiBold, fontSize = 24.sp, lineHeight = 1.3.em)
    val display = TextStyle(fontFamily = Mukta, fontWeight = FontWeight.SemiBold, fontSize = 30.sp, lineHeight = 1.3.em)
    val teachBack = TextStyle(fontFamily = Mukta, fontWeight = FontWeight.Medium, fontSize = 37.sp, lineHeight = 1.3.em)
}
