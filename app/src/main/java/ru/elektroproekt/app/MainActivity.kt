package ru.elektroproekt.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private enum class Page(val label: String, val icon: String) {
    BOARD("Щит", "▦"), PLAN("План", "⌂"), SCHEME("Схема", "≡"), AI("AI", "✦")
}
private data class Device(val name: String, val type: String, val current: String, val modules: Int)
private data class SymbolPoint(val x: Float, val y: Float, val type: String)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { ProjectApp() }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ProjectApp() {
    var page by remember { mutableStateOf(Page.BOARD) }
    val devices = remember { mutableStateListOf(
        Device("Вводной автомат", "Автомат", "25", 2),
        Device("Защита группы", "УЗО", "40", 2)
    ) }
    val points = remember { mutableStateListOf<SymbolPoint>() }
    MaterialTheme(colorScheme = darkColorScheme(primary = Color(0xFF70C7FF))) {
        Scaffold(
            topBar = { TopAppBar(title = {
                Column {
                    Text("ЭлектроПроект", fontWeight = FontWeight.Bold)
                    Text("Проектирование электрики", style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }) },
            bottomBar = { NavigationBar {
                Page.entries.forEach { item ->
                    NavigationBarItem(selected = page == item, onClick = { page = item },
                        icon = { Text(item.icon, fontSize = 20.sp) }, label = { Text(item.label) })
                }
            } }
        ) { padding ->
            when (page) {
                Page.BOARD -> BoardPage(Modifier.padding(padding), devices)
                Page.PLAN -> PlanPage(Modifier.padding(padding), points)
                Page.SCHEME -> SchemePage(Modifier.padding(padding), devices)
                Page.AI -> AiPage(Modifier.padding(padding))
            }
        }
    }
}

@Composable
private fun BoardPage(modifier: Modifier, devices: SnapshotStateList<Device>) {
    var add by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("Новый аппарат") }
    var type by remember { mutableStateOf("Автомат") }
    var amps by remember { mutableStateOf("16") }
    var modules by remember { mutableIntStateOf(1) }
    val used = devices.sumOf { it.modules }
    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("КОНСТРУКТОР ЭЛЕКТРОЩИТА", color = MaterialTheme.colorScheme.primary,
            style = MaterialTheme.typography.labelLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Stat("Аппараты", devices.size.toString(), Modifier.weight(1f))
            Stat("Занято", "$used / 24", Modifier.weight(1f))
            Stat("Свободно", (24 - used).coerceAtLeast(0).toString(), Modifier.weight(1f))
        }
        Text("Корпус: 2 ряда по 12 модулей", style = MaterialTheme.typography.titleMedium)
        PanelPicture(devices)
        Button(onClick = { add = true }, modifier = Modifier.fillMaxWidth()) {
            Text("+ Добавить аппарат")
        }
        Text("Оборудование", style = MaterialTheme.typography.titleMedium)
        devices.forEachIndexed { index, item ->
            Card(Modifier.fillMaxWidth()) {
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(item.name, fontWeight = FontWeight.SemiBold)
                        Text("${item.type} · ${item.current} А · ${item.modules} мод.",
                            style = MaterialTheme.typography.bodySmall)
                    }
                    TextButton(onClick = { devices.removeAt(index) }) { Text("Удалить") }
                }
            }
        }
        Text("Внимание: расчёты нагрузок, подбор защит и проверка норм пока не реализованы. Это черновой конструктор, не готовая рабочая схема.",
            color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
    }
    if (add) AlertDialog(
        onDismissRequest = { add = false },
        title = { Text("Новый аппарат") },
        text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(name, { name = it }, label = { Text("Название") }, singleLine = true)
            OutlinedTextField(type, { type = it }, label = { Text("Тип") }, singleLine = true)
            OutlinedTextField(amps, { amps = it }, label = { Text("Номинал, А") }, singleLine = true)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Модулей: $modules", Modifier.weight(1f))
                TextButton(onClick = { modules = (modules - 1).coerceAtLeast(1) }) { Text("−") }
                TextButton(onClick = { modules = (modules + 1).coerceAtMost(4) }) { Text("+") }
            }
        } },
        confirmButton = { TextButton(onClick = {
            devices.add(Device(name.ifBlank { "Аппарат" }, type.ifBlank { "Устройство" }, amps, modules))
            name = "Новый аппарат"; type = "Автомат"; amps = "16"; modules = 1; add = false
        }) { Text("Добавить") } },
        dismissButton = { TextButton(onClick = { add = false }) { Text("Отмена") } }
    )
}

@Composable
private fun Stat(title: String, value: String, modifier: Modifier) {
    Card(modifier) { Column(Modifier.padding(10.dp)) {
        Text(value, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Text(title, style = MaterialTheme.typography.labelSmall)
    } }
}

@Composable
private fun PanelPicture(devices: List<Device>) {
    val filled = devices.sumOf { it.modules }
    Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp)) {
        repeat(2) { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                repeat(12) { col ->
                    val idx = row * 12 + col
                    Box(Modifier.weight(1f).height(42.dp).background(
                        if (idx < filled) Color(0xFF315D76) else Color(0xFF27313B),
                        RoundedCornerShape(4.dp)), contentAlignment = Alignment.Center) {
                        Text(if (idx < filled) "■" else "·", color = Color.White)
                    }
                }
            }
        }
        Text("Слоты DIN показаны условно; точное позиционирование аппаратов будет добавлено позже.",
            style = MaterialTheme.typography.bodySmall)
    } }
}

@Composable
private fun PlanPage(modifier: Modifier, points: SnapshotStateList<SymbolPoint>) {
    var selected by remember { mutableStateOf("Розетка") }
    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("ПЛАН КВАРТИРЫ · 2D", color = MaterialTheme.colorScheme.primary,
            style = MaterialTheme.typography.labelLarge)
        Text("Выбери символ и нажми на поле, чтобы разместить его.")
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            listOf("Розетка", "Выключатель", "Светильник").forEach { kind ->
                FilterChip(selected == kind, { selected = kind }, label = { Text(kind) })
            }
        }
        Canvas(Modifier.fillMaxWidth().height(340.dp).background(Color(0xFF202832),
            RoundedCornerShape(8.dp)).pointerInput(selected) {
            detectTapGestures { p ->
                points.add(SymbolPoint((p.x / size.width).coerceIn(0.06f, 0.94f),
                    (p.y / size.height).coerceIn(0.06f, 0.94f), selected))
            }
        }) {
            val pad = 22f
            drawRect(Color(0xFFB7C7D8), Offset(pad, pad),
                Size(size.width - 2 * pad, size.height - 2 * pad),
                style = androidx.compose.ui.graphics.drawscope.Stroke(5f))
            points.forEach { p ->
                val color = when (p.type) {
                    "Розетка" -> Color(0xFF55B8E8)
                    "Выключатель" -> Color(0xFFFFC35B)
                    else -> Color(0xFFFFE58A)
                }
                drawCircle(color, 9f, Offset(size.width * p.x, size.height * p.y))
            }
        }
        Text("Элементов на плане: ${points.size}")
        points.forEachIndexed { i, p ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${i + 1}. ${p.type}", Modifier.weight(1f))
                TextButton(onClick = { points.removeAt(i) }) { Text("Удалить") }
            }
        }
        Text("Стены, двери, окна, точные размеры и кабельные трассы ещё не добавлены.",
            color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun SchemePage(modifier: Modifier, devices: List<Device>) {
    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("ВЕДОМОСТЬ АППАРАТОВ", color = MaterialTheme.colorScheme.primary,
            style = MaterialTheme.typography.labelLarge)
        devices.forEachIndexed { i, d ->
            Card(Modifier.fillMaxWidth()) { Row(Modifier.padding(12.dp)) {
                Text("Q${i + 1}", Modifier.width(42.dp), color = MaterialTheme.colorScheme.primary)
                Column {
                    Text(d.name, fontWeight = FontWeight.SemiBold)
                    Text("${d.type} · ${d.current} А · ${d.modules} мод.",
                        style = MaterialTheme.typography.bodySmall)
                }
            } }
        }
        Text("Это ведомость, не проверенная однолинейная схема. Соединения и электрические проверки не подключены.",
            color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun AiPage(modifier: Modifier) {
    Column(modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("AI-ПОМОЩНИК", color = MaterialTheme.colorScheme.primary,
            style = MaterialTheme.typography.labelLarge)
        Text("Помощь по проекту", style = MaterialTheme.typography.headlineSmall)
        Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(14.dp)) {
            Text("Здесь будет чат с анализом состава щита, линий и плана квартиры.")
            Spacer(Modifier.height(8.dp))
            Text("AI API пока не подключён. Ключ доступа должен храниться на сервере, не внутри APK.",
                color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        } }
    }
}
