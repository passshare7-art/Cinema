package com.dctcinema.nativebeta
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit

internal val DctSerif = FontFamily(Font(R.font.dct_instrument_serif, FontWeight.Normal))
@OptIn(ExperimentalTextApi::class)
internal val DctInter = FontFamily(*listOf(FontWeight.Normal, FontWeight.Medium, FontWeight.SemiBold, FontWeight.Bold, FontWeight.ExtraBold).map { weight ->
    Font(R.font.dct_inter, weight = weight, variationSettings = FontVariation.Settings(FontVariation.weight(weight.weight)))
}.toTypedArray())

private fun TextStyle.dct() = copy(fontFamily = DctInter, lineHeight = TextUnit.Unspecified, letterSpacing = TextUnit.Unspecified)
internal val DctTypography = Typography().let { t ->
    t.copy(displayLarge=t.displayLarge.dct(),displayMedium=t.displayMedium.dct(),displaySmall=t.displaySmall.dct(),
        headlineLarge=t.headlineLarge.dct(),headlineMedium=t.headlineMedium.dct(),headlineSmall=t.headlineSmall.dct(),
        titleLarge=t.titleLarge.dct(),titleMedium=t.titleMedium.dct(),titleSmall=t.titleSmall.dct(),
        bodyLarge=t.bodyLarge.dct(),bodyMedium=t.bodyMedium.dct(),bodySmall=t.bodySmall.dct(),
        labelLarge=t.labelLarge.dct(),labelMedium=t.labelMedium.dct(),labelSmall=t.labelSmall.dct())
}

internal fun dctColorScheme(amoled:Boolean)=darkColorScheme(
    primary=Color(0xFFB39AF0),onPrimary=Color(0xFF0E0B16),
    background=if(amoled)Color.Black else Color(0xFF0E0B16),
    surface=if(amoled)Color(0xFF121214)else Color(0xFF1C1A24),
    onSurface=Color(0xFFF5F4F7),onBackground=Color(0xFFF5F4F7),secondary=Color(0xFF8BDECD))
