package com.dctcinema.nativeapp

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.*
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import org.json.JSONObject
import java.time.YearMonth
import kotlin.math.abs

val Gold = Color(0xFFF9C484)
val Lilac = Color(0xFFC9B7FF)
val Mint = Color(0xFF88E6C0)
val Paper = Color(0xFFF8F5F3)
val Mist = Color(0xFFBEBCCF)
val Ink = Color(0xFF0C0B14)
val Serif = FontFamily(Font(R.font.instrument_serif))
private val cinemaColors = darkColorScheme(primary = Gold, onPrimary = Ink, secondary = Lilac,
    background = Ink, surface = Color(0xFF1B1927), onSurface = Paper, outline = Color(0xFF777188))
val LocalStudio = staticCompositionLocalOf<Studio> { error("Missing studio") }
val LocalJournal = staticCompositionLocalOf<Journal> { error("Missing account") }

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { MaterialTheme(colorScheme = cinemaColors) { Cinema() } }
    }
}

@Composable fun Panel(modifier: Modifier = Modifier, tint: Color = Color.White,
                      content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(26.dp)
    Column(modifier.fillMaxWidth().clip(shape).background(Brush.linearGradient(listOf(
        tint.copy(alpha=.107f), Color.White.copy(alpha=.042f))))
        .border(1.dp, Brush.linearGradient(listOf(Color.White.copy(alpha=.20f),
            tint.copy(alpha=.06f),Color.White.copy(alpha=.11f))),shape)
        .padding(18.dp),verticalArrangement=Arrangement.spacedBy(10.dp),content=content)
}

@Composable fun Display(text: String, size: Int = 34, modifier: Modifier = Modifier) {
    Text(text,modifier,fontFamily=Serif,fontSize=size.sp,lineHeight=(size+3).sp,
        color=Paper, maxLines=3,overflow=TextOverflow.Ellipsis)
}
@Composable fun Note(text: String, color: Color = Mist, modifier: Modifier = Modifier) {
    Text(text,modifier,color=color,fontSize=13.sp,lineHeight=18.sp)
}
@Composable fun Kicker(text: String, color: Color = Gold) {
    Text(text.uppercase(),letterSpacing=1.5.sp,fontSize=10.sp,fontWeight=FontWeight.Bold,color=color)
}
@Composable fun Page(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal=18.dp)
        .padding(top=6.dp,bottom=128.dp),verticalArrangement=Arrangement.spacedBy(14.dp),content=content)
}
@Composable fun Artwork(src: String, title: String, modifier: Modifier) {
    val model: Any? = remember(src) {
        when {
            src.startsWith("https://image.tmdb.org/t/p/") -> src
            src.startsWith("/") && !src.startsWith("//") -> "https://image.tmdb.org/t/p/w342$src"
            src.startsWith("data:image/jpeg;base64,") -> runCatching { src.substringAfter(",").bytes64() }.getOrNull()
            else -> null
        }
    }
    Box(modifier.clip(RoundedCornerShape(12.dp)),contentAlignment=Alignment.Center) {
        val accent = listOf(Gold,Lilac,Mint,Color(0xFFFF8983))[abs(title.hashCode()%4)]
        Canvas(Modifier.matchParentSize()) {
            drawRect(Brush.verticalGradient(listOf(accent.copy(.65f),Color(0xff26223b),Ink)))
            drawCircle(accent, size.width*.23f, Offset(size.width*.59f,size.height*.38f))
            repeat(4) { i ->
                val row = size.height * (.39f + i * .088f)
                val path = Path().apply {
                    moveTo(0f,row)
                    lineTo(size.width*.45f,row + size.height*.12f)
                    lineTo(size.width,row-size.height*.055f)
                    lineTo(size.width,size.height)
                    lineTo(0f,size.height)
                    close()
                }
                drawPath(path, Color(0xff121021).copy(.45f+i*.15f))
            }
        }
        Text(title.take(20),fontSize=11.sp,lineHeight=12.sp,maxLines=2,modifier=Modifier.align(Alignment.BottomCenter).padding(6.dp),
            fontFamily=Serif, color=Paper,overflow=TextOverflow.Ellipsis)
        if (model != null) AsyncImage(model,title,Modifier.matchParentSize(),contentScale=ContentScale.Crop)
    }
}

@Composable fun RoundIcon(icon: ImageVector, label: String, onClick: () -> Unit) {
    IconButton(onClick,Modifier.background(Color.White.copy(.075f),CircleShape).border(1.dp,Color.White.copy(.13f),CircleShape)) {
        Icon(icon,label,tint=Paper,modifier=Modifier.size(22.dp))
    }
}

@Composable private fun Intro(onEnd: () -> Unit) {
    val progress = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        progress.animateTo(1f,tween(1250,easing=LinearEasing))
        delay(100)
        onEnd()
    }
    val t = progress.value
    Box(Modifier.fillMaxSize().background(Brush.radialGradient(listOf(Color(0xff30253d),Ink))).clickable { onEnd() },
        contentAlignment=Alignment.Center) {
        Column(horizontalAlignment=Alignment.CenterHorizontally,modifier=Modifier.graphicsLayer {
            scaleX=.88f+.12f*t; scaleY=scaleX; alpha=(t*5).coerceAtMost(1f)
        }) {
            Canvas(Modifier.width(186.dp).height(28.dp).graphicsLayer {
                transformOrigin=TransformOrigin(0f,1f)
                rotationZ=when {t<.5f -> -44*t; t<.63f -> -22*(.63f-t)/.13f; else -> 0f}
            }) {
                drawRoundRect(Gold,cornerRadius=CornerRadius(6f))
                repeat(7) { i ->
                    val x=i*size.width/7
                    drawLine(Ink,Offset(x+size.width/14,0f),Offset(x,size.height),size.width/19)
                }
            }
            Box(Modifier.width(186.dp).height(98.dp).border(1.dp,Gold,RoundedCornerShape(bottomStart=14.dp,bottomEnd=14.dp)),
                contentAlignment=Alignment.Center) { Display("DCT Cinema",35) }
            Spacer(Modifier.height(24.dp))
            Kicker("Every film. Every memory.")
        }
    }
}

@Composable fun Cinema(studio: Studio = viewModel()) {
    val data by studio.journal.collectAsStateWithLifecycle()
    var intro by rememberSaveable { mutableStateOf(true) }
    CompositionLocalProvider(LocalStudio provides studio,LocalJournal provides data,
        LocalContentColor provides Paper) {
        Box(Modifier.fillMaxSize().background(if (data.get("theme","appearance") == "amoled")
            Brush.linearGradient(listOf(Color.Black,Color.Black)) else Brush.verticalGradient(
                listOf(Color(0xff282038), Color(0xff12111F),Ink),endY=1500f))) {
            key(data.owner) { AppNavigation(data) }
            AnimatedVisibility(intro,exit=fadeOut(tween(300))) { Intro { intro=false } }
        }
    }
}

@Composable private fun AppNavigation(j: Journal) {
    val controller = rememberNavController()
    val route = controller.currentBackStackEntryAsState().value?.destination?.route ?: "Home"
    var period by rememberSaveable { mutableStateOf(YearMonth.now().toString()) }
    var selected by rememberSaveable { mutableStateOf<Long?>(null) }
    var modal by rememberSaveable { mutableStateOf("") }
    val current = j.shown.find { it.id == selected }
    val navigate: (String)->Unit = { page ->
        if (page == "Add") { selected=null; modal="Add" }
        else controller.navigate(page) { popUpTo("Home"); launchSingleTop = true }
    }
    val detail: (Visit)->Unit = { selected=it.id; modal="Details" }
    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))) {
        Row(Modifier.fillMaxWidth().padding(16.dp,12.dp), verticalAlignment=Alignment.CenterVertically,
            horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            val avatar = j.get("avatar","profile")?.let { JSONObject(it).optString("src").takeIf { value -> value.isNotBlank() } }
            Row(Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).clickable { navigate("Cinema Hub") },
                verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(9.dp)) {
                if (avatar != null) Artwork(avatar,"Profile",Modifier.size(42.dp))
                else Box(Modifier.size(42.dp).border(1.dp,Brush.linearGradient(listOf(Gold,Lilac)),RoundedCornerShape(13.dp)),
                    contentAlignment=Alignment.Center) { Display("DT",24) }
                Column {
                    Text("DCT Cinema ▾",fontFamily=Serif,fontSize=24.sp,maxLines=1)
                    Kicker(if (j.owner == GUEST) "Local diary" else "Test account",Lilac)
                }
            }
            RoundIcon(Icons.Default.Lock,"Gift card vault") { navigate("Wallet") }
            RoundIcon(Icons.Default.Settings,"Settings") { navigate("Settings") }
        }
        Box(Modifier.fillMaxSize()) {
            NavHost(controller,"Home",enterTransition={ fadeIn(tween(240))+slideInVertically { it/24 } },
                exitTransition={fadeOut(tween(130))}) {
                composable("Home") { Home(YearMonth.parse(period),{period=it.toString()},navigate,detail) }
                composable("Masterpiece") { Masterpieces(detail) }
                composable("Insights") { Insights(YearMonth.parse(period).year) }
                composable("Cinema Hub") { Hub(navigate) }
                composable("Spending") { Spending(YearMonth.parse(period)) }
                composable("Reviews") { Reviews { selected=it.id; modal="Review" } }
                composable("Memories") { Memories() }
                composable("Settings") { Settings(navigate) }
                composable("Calendar") { CalendarScreen() }
                composable("Wallet") { Wallet() }
                composable("Backup") { Backup() }
            }
            NavigationDock(route,navigate,Modifier.align(Alignment.BottomCenter))
        }
    }
    val close = { modal=""; selected=null }
    when (modal) {
        "Add" -> Sheet(close) {
            Display("Add a screening")
            Note("Log a visit to the cinema")
            Button({modal="Scan"},Modifier.fillMaxWidth()) { Text("Scan a ticket or PDF") }
            OutlinedButton({modal="Edit"},Modifier.fillMaxWidth()) { Text("Enter manually") }
        }
        "Scan","Edit" -> if (selected != null && current == null) {
            Sheet(close) {
                Display("Visit unavailable")
                Note("This screening may have been removed. Reopen the diary to check its latest version.")
                Button(close) { Text("Close") }
            }
        } else ScreeningForm(current,YearMonth.parse(period),modal=="Scan",close) {
            period=it.take(7); close(); navigate("Home")
        }
        "Details" -> current?.let { Details(it,close) { action -> modal=action } }
        "Review" -> current?.let { ReviewForm(it,close) }
    }
}

@Composable private fun NavigationDock(route: String, navigate: (String)->Unit, modifier: Modifier) {
    val items = listOf("Home" to Icons.Default.Home,"Add" to Icons.Default.Add,
        "Masterpiece" to Icons.Default.Star,"Insights" to Icons.AutoMirrored.Filled.List)
    val index = items.indexOfFirst { it.first==route }
    BoxWithConstraints(modifier.navigationBarsPadding().padding(14.dp).widthIn(max=420.dp).fillMaxWidth()
        .shadow(18.dp,CircleShape).clip(CircleShape)
        .background(Brush.verticalGradient(listOf(Color(0xf52f2e40),Color(0xfa191827))))
        .border(1.dp,Color.White.copy(.2f),CircleShape).padding(6.dp)) {
        val w = maxWidth/4
        val x by animateDpAsState(w*index.coerceAtLeast(0),spring(dampingRatio=.82f,stiffness=400f),label="Active tab")
        if (index>=0) Box(Modifier.offset(x=x).width(w).height(58.dp).background(Color.White.copy(.11f),CircleShape)
            .border(1.dp,Color.White.copy(.15f),CircleShape))
        Row {
            items.forEach { (name, icon) ->
                Column(Modifier.weight(1f).height(58.dp).clip(CircleShape).clickable { navigate(name) },
                    horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center) {
                    if (name=="Add") Icon(icon,"Add",Modifier.size(38.dp).background(Gold,CircleShape).padding(7.dp),tint=Ink)
                    else {
                        val color = if (name==route) Paper else Mist
                        Icon(icon,null,tint=color,modifier=Modifier.size(21.dp))
                        Text(name,fontSize=11.sp,color=color,maxLines=1,overflow=TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable fun Sheet(close: ()->Unit, content: @Composable ColumnScope.()->Unit) {
    ModalBottomSheet(onDismissRequest=close, sheetState=rememberModalBottomSheetState(skipPartiallyExpanded=true),
        containerColor=Color(0xff201e2c)) {
        Column(Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState()).padding(horizontal=20.dp)
            .padding(bottom=34.dp),verticalArrangement=Arrangement.spacedBy(14.dp),content=content)
    }
}
