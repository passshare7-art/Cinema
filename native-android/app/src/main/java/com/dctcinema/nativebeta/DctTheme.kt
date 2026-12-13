package com.dctcinema.nativebeta
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.drawscope.scale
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

// sRGB conversions of the finalized site's dct-lovable-source-design OKLCH tokens.
internal val DctBackground=Color(0xFF090913)
internal val DctForeground=Color(0xFFF5F5F8)
internal val DctMuted=Color(0xFF9D9DAB)
internal val DctPrimary=Color(0xFFAC8FF8)
internal val DctGold=Color(0xFFF7AC4D)
internal val DctGoldInk=Color(0xFF1B0E04)
internal val DctSuccess=Color(0xFF46CE83)
internal val DctDestructive=Color(0xFFF45058)
internal val DctSurface=Color(0xFF1A1A20)
internal fun dctGlass(amoled:Boolean,strong:Boolean=false):Color =
    if(amoled) { if(strong)Color(0xFF0B0B0E).copy(alpha=.88f) else Color(0xFF0F0F12).copy(alpha=.75f) }
    else { if(strong)Color(0xFF15151B).copy(alpha=.72f) else DctSurface.copy(alpha=.50f) }

internal fun dctColorScheme(amoled:Boolean)=darkColorScheme(
    primary=DctPrimary,onPrimary=DctBackground,
    background=if(amoled)Color.Black else DctBackground,
    surface=if(amoled)Color(0xFF0F0F12)else DctSurface,
    onSurface=DctForeground,onBackground=DctForeground,secondary=DctSuccess,error=DctDestructive)

// CSS's three fixed elliptical glow layers; no glow in true-black appearance.
// This recreates the background, not optical refraction/backdrop-filter.
internal fun Modifier.dctBackdrop(amoled:Boolean)=drawBehind {
    drawRect(if(amoled)Color.Black else DctBackground)
    if(!amoled && size.width>0f && size.height>0f){
        fun glow(x:Float,y:Float,rx:Float,ry:Float,color:Color){
            val center=Offset(size.width*x,size.height*y)
            val r=size.width*rx*.70f
            val vertical=size.height*ry*.70f
            if(r>0f && vertical>0f){
                scale(scaleX=1f,scaleY=vertical/r,pivot=center){
                    drawCircle(Brush.radialGradient(listOf(color,color.copy(alpha=0f)),center=center,radius=r),radius=r,center=center)
                }
            }
        }
        // CSS paints the first declared gradient above the later gradients.
        glow(.50f,1.05f,.60f,.40f,Color(0xFFD13D91).copy(alpha=.22f))
        glow(.95f,.10f,.50f,.35f,Color(0xFF026FD7).copy(alpha=.28f))
        glow(.10f,0f,.60f,.40f,Color(0xFF7235D0).copy(alpha=.35f))
    }
}
