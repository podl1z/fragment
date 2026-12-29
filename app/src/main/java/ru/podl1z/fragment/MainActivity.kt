package ru.podl1z.fragment

import android.app.StatusBarManager
import android.content.*
import android.graphics.drawable.Icon
import androidx.core.net.toUri
import android.os.*
import android.provider.Settings
import android.widget.Toast
import androidx.activity.*
import androidx.activity.compose.setContent
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import kotlinx.coroutines.launch

private val mint = Color(0xFFBDF2D7)
private val ink = Color(0xFF103D35)
private val lime = Color(0xFFE0F59A)
private val light = lightColorScheme(primary = Color(0xFF106D57), background = Color(0xFFF2F5F2),
    surface = Color.White, onSurface = Color(0xFF182A26), onSurfaceVariant = Color(0xFF526660),
    outlineVariant = Color(0xFFE8ECE9), secondaryContainer = Color(0xFFD8F4E6))
private val dark = darkColorScheme(primary = mint, onPrimary = ink, background = Color(0xFF0E1715),
    surface = Color(0xFF192522), onSurface = Color(0xFFEDF6F1), onSurfaceVariant = Color(0xFFADBFBA),
    outlineVariant = Color(0xFF2C3B37), secondaryContainer = Color(0xFF20463B))

private typealias Change = ((Options) -> Options) -> Unit

class MainActivity : ComponentActivity() {
    private val stream by lazy { options }
    private var tileAdded by mutableStateOf(false)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MaterialTheme(colorScheme = if (isSystemInDarkTheme()) dark else light) {
                val service by ClipService.connected.collectAsState()
                val disconnected by ClipService.disconnectedQuickly.collectAsState()
                val settings by stream.collectAsState(initial = Options())
                val scope = rememberCoroutineScope()
                val change: Change = { block ->
                    scope.launch {
                        try { updateOptions(block) }
                        catch (_: java.io.IOException) { notice("Не удалось сохранить настройку") }
                    }
                }
                var dialog by rememberSaveable { mutableStateOf("") }
                val permission = { dialog = "access" }
                val help = { dialog = "help" }
                val tryClip = { service?.capture() ?: permission() }
                val tile = { addTile(help) }
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    BoxWithConstraints(Modifier.safeDrawingPadding(), contentAlignment = Alignment.TopCenter) {
                        val wide = maxWidth >= 740.dp
                        val pad = if (wide) 30.dp else 18.dp
                        Column(Modifier.widthIn(max = 1060.dp).fillMaxWidth()
                            .verticalScroll(rememberScrollState()).padding(horizontal = pad)
                            .padding(top = 22.dp, bottom = 36.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(painterResource(R.drawable.ic_frame), null, Modifier.size(29.dp),
                                    tint = MaterialTheme.colorScheme.primary)
                                Spacer(Modifier.width(10.dp))
                                Text("Фрагмент", fontSize = 29.sp, fontWeight = FontWeight.Bold,
                                    letterSpacing = (-1).sp, modifier = Modifier.weight(1f))
                                TextButton(onClick = help) { Text("Помощь") }
                            }
                            Spacer(Modifier.height(16.dp))
                            val intro: @Composable () -> Unit = {
                                Hero(service != null, tryClip)
                                if (service == null) {
                                    Spacer(Modifier.height(12.dp))
                                    if (disconnected) Hint("Подключение к службе прервалось в первые секунды. Используйте плитку для разового снимка с подтверждением Android.")
                                    Group {
                                        Action("Разовый снимок", "Без службы. Плитка тоже будет работать с подтверждением Android.") {
                                            startActivity(Intent(this@MainActivity, SingleCaptureActivity::class.java))
                                        }
                                    }
                                }
                            }
                            val settingsPanel: @Composable () -> Unit = {
                                Heading("Панель управления")
                                Group {
                                    Action(if (tileAdded) "Плитка добавлена" else "Добавить плитку",
                                        "«Фрагмент» в быстрых настройках", tile)
                                    DividerLine()
                                    SliderRow("Задержка снимка", settings.shadeDelay, 250..950, 50, " мс") { ms ->
                                        change { it.copy(shadeDelay = ms) }
                                    }
                                }
                            }
                            val controls: @Composable () -> Unit = { Controls(settings, change, service != null) }
                            val display: @Composable () -> Unit = {
                                Heading("Выделение")
                                Group {
                                    Toggle("Лупа", settings.loupe) { on -> change { it.copy(loupe = on) } }
                                    DividerLine()
                                    Toggle("Размер в пикселях", settings.dimensions) { on -> change { it.copy(dimensions = on) } }
                                    DividerLine()
                                    Toggle("Виброотклик", settings.haptic) { on -> change { it.copy(haptic = on) } }
                                }
                            }
                            val system: @Composable () -> Unit = {
                                Heading("Система")
                                Group {
                                    Action("Специальные возможности", if (service != null) "Служба подключена" else "Требуется подключение",
                                        if (service != null) ::access else permission)
                                    DividerLine()
                                    Action("О приложении", "Разрешения и работа с буфером", help)
                                }
                            }
                            if (wide) Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                                Column(Modifier.weight(1f)) { intro(); settingsPanel(); system() }
                                Column(Modifier.weight(1f)) { controls(); display() }
                            } else { intro(); settingsPanel(); controls(); display(); system() }
                        }
                    }
                }
                if (dialog.isNotEmpty()) {
                    val asking = dialog == "access"
                    AlertDialog(containerColor = MaterialTheme.colorScheme.surface, onDismissRequest = { dialog = "" },
                        title = { Text(if (asking) "Доступ к снимкам экрана" else "Как пользоваться") },
                        text = {
                            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                if (asking) {
                                    Text("«Фрагмент» использует службу специальных возможностей, чтобы по вашей команде сделать снимок и показать рамку поверх приложения.")
                                    Text("Если включите запуск кнопкой, служба получит события клавиш. Обрабатываются только кнопки громкости. Нажатия не записываются.")
                                    Text("Полный кадр остаётся в памяти. В буфер копируется только выделенная область. Приложение не передаёт данные в сеть.")
                                    Text("В настройках выберите «Фрагмент» и включите службу. Отключить её можно там же.", fontWeight = FontWeight.Medium)
                                } else {
                                    Text("Если телефон отключает службу, нажмите плитку или «Разовый снимок». Подтвердите показ экрана в системном окне. Приложение получит один кадр и остановит захват до выделения. На защищённых экранах часть изображения может быть скрыта.")
                                    Text("1. Включите «Фрагмент» в специальных возможностях. Если переключатель недоступен, проверьте меню ⋮ в сведениях о приложении и ограничения на установленные APK.")
                                    Text("2. Нажмите «Добавить плитку» или откройте шторку, нажмите карандаш и перетащите «Фрагмент» в активные плитки. Если шторка видна на снимке, увеличьте задержку.")
                                    Text("3. Нажмите плитку и проведите пальцем по диагонали. Отпустите, чтобы скопировать. Для отмены нажмите × или «Назад».")
                                    Text("Вставляйте снимок в приложениях, поддерживающих изображения. Доступ к буферу есть у системы, клавиатуры и приложений с соответствующим доступом. Временный PNG очищается примерно через час, возможна задержка Android.")
                                    Text("На vivo и Xiaomi проверьте автозапуск, если служба отключается. Для диагностики кнопки попробуйте два нажатия здесь. Если прошивка мешает регулировке, выключите привязку и используйте боковой жест.")
                                    TextButton(onClick = { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                        "package:$packageName".toUri())) }) { Text("Сведения о приложении") }
                                }
                            }
                        },
                        confirmButton = { TextButton(onClick = { dialog = ""; if (asking) access() }) {
                            Text(if (asking) "Согласен, открыть настройки" else "Понятно")
                        } },
                        dismissButton = { if (asking) TextButton(onClick = { dialog = "" }) { Text("Отмена") } }
                    )
                }
            }
        }
    }

    private fun access() {
        try { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        catch (_: ActivityNotFoundException) { startActivity(Intent(Settings.ACTION_SETTINGS)) }
    }
    private fun notice(text: String) = Toast.makeText(this, text, Toast.LENGTH_SHORT).show()
    private fun addTile(manual: () -> Unit) {
        if (Build.VERSION.SDK_INT < 33) return manual()
        try {
            getSystemService(StatusBarManager::class.java).requestAddTileService(
                ComponentName(this, ClipTile::class.java), "Фрагмент",
                Icon.createWithResource(this, R.drawable.ic_frame), mainExecutor
            ) { result ->
                when (result) {
                    StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED,
                    StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED -> tileAdded = true
                    StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_NOT_ADDED -> notice("Плитку можно добавить через карандаш в шторке")
                    else -> manual()
                }
            }
        } catch (_: RuntimeException) { manual() }
    }
}

@Composable
private fun Hero(active: Boolean, action: () -> Unit) {
    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp))
        .background(Brush.linearGradient(listOf(Color(0xFF12352F), Color(0xFF185B4E))))) {
        Canvas(Modifier.align(Alignment.TopEnd).padding(top=20.dp, end=15.dp).size(84.dp, 70.dp)) {
            val w = size.width; val h = size.height
            rotate(-9f) {
                drawRoundRect(Color(0xFF4D9383), Offset(0.1f*w, 0.1f*h), Size(w*.8f,h*.8f), CornerRadius(10.dp.toPx()))
                drawCircle(lime, w*.105f, Offset(w*.65f,h*.34f))
                val hills = Path().apply {
                    moveTo(.1f*w,.69f*h); lineTo(.36f*w,.39f*h); lineTo(.62f*w,.7f*h)
                    lineTo(.78f*w,.54f*h); lineTo(.9f*w,.7f*h); lineTo(.9f*w,.83f*h)
                    lineTo(.1f*w,.83f*h); close()
                }
                drawPath(hills, mint)
                for (i in 0..3) rotate(i * 90f) {
                    val start = Offset(w*.065f,h*.006f)
                    drawLine(Color.White, start, start + Offset(w*.18f,0f), 2.dp.toPx(), StrokeCap.Round)
                    drawLine(Color.White, start, start + Offset(0f,h*.18f), 2.dp.toPx(), StrokeCap.Round)
                }
            }
        }
        Column(Modifier.padding(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(8.dp).background(if (active) lime else Color(0xFFFFCB8A), CircleShape))
                Spacer(Modifier.width(7.dp))
                Text(if (active) "Служба активна" else "Служба выключена", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
            }
            Text("Выделите часть экрана, чтобы скопировать её в буфер.", color = mint, fontSize = 14.sp,
                lineHeight = 19.sp, modifier = Modifier.padding(top = 8.dp, end = 80.dp, bottom = 18.dp).heightIn(min = 45.dp))
            Button(action, Modifier.fillMaxWidth().heightIn(min = 48.dp), colors = ButtonDefaults.buttonColors(
                containerColor = lime, contentColor = ink)) {
                Text(if (active) "Попробовать выделение" else "Включить службу", fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
            }
        }
    }
}

@Composable
private fun Controls(s: Options, change: Change, active: Boolean) {
    Heading("Быстрый запуск")
    if (!active) Hint("Кнопка громкости и боковой жест заработают после подключения службы.")
    Group {
        Toggle("Кнопка громкости", s.keys, "Двойное нажатие") { on -> change { it.copy(keys = on) } }
        if (s.keys) {
            Choices(listOf("Громче", "Тише"), if (s.up) 0 else 1) { n -> change { it.copy(up = n == 0) } }
            SliderRow("Интервал", s.interval, 200..500, 25, " мс") { n -> change { it.copy(interval = n) } }
            Hint("Служба получает события клавиш. Одиночное нажатие изменит громкость с задержкой. Проверьте оба варианта на этом устройстве.")
        }
        DividerLine()
        Toggle("Боковой жест", s.edge, "Полоска у края экрана") { on -> change { it.copy(edge = on) } }
        if (s.edge) {
            Choices(listOf("Слева", "Справа"), if (s.right) 1 else 0) { n -> change { it.copy(right = n == 1) } }
            Choices(listOf("Внутрь", "Вниз", "Дважды"), s.gesture.ordinal) { n -> change { it.copy(gesture = Trigger.entries[n]) } }
            Hint(when (s.gesture) {
                Trigger.INWARD -> "Проведите от полоски к центру экрана."
                Trigger.DOWN -> "Проведите вниз по полоске."
                Trigger.DOUBLE -> "Дважды коснитесь полоски."
            })
            SliderRow("Положение", s.position, 10..90, 2, "%") { n -> change { it.copy(position = n) } }
            SliderRow("Высота", s.height, 48..192, 8, " dp") { n -> change { it.copy(height = n) } }
            SliderRow("Непрозрачность", s.opacity, 0..100, 5, "%") { n -> change { it.copy(opacity = n) } }
        }
    }
}

@Composable
private fun Heading(title: String) {
    Text(title, Modifier.padding(start = 4.dp, top = 23.dp, bottom = 10.dp), fontSize = 17.sp,
        fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
}

@Composable
private fun Group(content: @Composable ColumnScope.() -> Unit) {
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(21.dp)) { Column(content = content) }
}

@Composable
private fun DividerLine() = HorizontalDivider(Modifier.padding(horizontal = 18.dp))

@Composable
private fun Hint(text: String) {
    Text(text, Modifier.padding(start = 18.dp, end = 18.dp, bottom = 14.dp),
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun RowScope.Label(title: String, subtitle: String?) {
    Column(Modifier.weight(1f).padding(end = 8.dp)) {
        Text(title, fontSize = 16.sp, fontWeight = FontWeight.Medium)
        if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun Action(title: String, subtitle: String, click: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = click).padding(horizontal = 18.dp, vertical = 15.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Label(title, subtitle)
        Text("›", fontSize = 26.sp, color = MaterialTheme.colorScheme.primary)
    }
}

@Composable
private fun Toggle(title: String, value: Boolean, subtitle: String? = null, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { onChange(!value) }.padding(horizontal = 18.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Label(title, subtitle)
        Switch(checked = value, onCheckedChange = onChange)
    }
}

@Composable
private fun Choices(labels: List<String>, index: Int, select: (Int) -> Unit) {
    Row(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp).fillMaxWidth()
        .clip(CircleShape).background(MaterialTheme.colorScheme.background).padding(4.dp)) {
        labels.forEachIndexed { i, label ->
            val selected = index == i
            Box(Modifier.weight(1f).clip(CircleShape)
                .background(if (selected) MaterialTheme.colorScheme.primary else Color.Transparent)
                .clickable { select(i) }.padding(vertical = 10.dp), contentAlignment = Alignment.Center) {
                Text(label, fontSize = 14.sp, color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface)
            }
        }
    }
}

@Composable
private fun SliderRow(name: String, value: Int, range: IntRange, step: Int, suffix: String, update: (Int) -> Unit) {
    var temp by remember(value) { mutableFloatStateOf(value.toFloat()) }
    Column(Modifier.padding(horizontal = 18.dp, vertical = 7.dp)) {
        Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Label(name, null)
            Text("${temp.toInt()}$suffix", fontSize = 14.sp, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
        }
        Slider(temp, { temp = it }, valueRange = range.first.toFloat()..range.last.toFloat(),
            steps = (range.last-range.first)/step-1, onValueChangeFinished = { update(kotlin.math.round(temp).toInt()) })
    }
}
