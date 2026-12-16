package ru.elektroproekt.app

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.roundToInt

private const val ROWS = 2
private const val MODULES_PER_ROW = 12
private const val PREFS = "electro_project"
private const val KEY_DEVICES = "devices"

private enum class Page(val label: String, val icon: String) {
    BOARD("Щит", "▦"), PLAN("План", "⌂"), SCHEME("Схема", "≡"), AI("AI", "✦")
}

private data class Device(
    val id: Long,
    val name: String,
    val type: String,
    val manufacturer: String,
    val model: String,
    val current: String,
    val modules: Int,
    val poles: String,
    val curve: String,
    val breaking: String,
    val diffType: String,
    val residual: String,
    val line: String,
    val row: Int,
    val start: Int
)

private data class PlanSymbol(val x: Float, val y: Float, val type: String)

private data class CatalogTemplate(
    val name: String,
    val type: String,
    val manufacturer: String,
    val model: String,
    val current: String,
    val modules: Int,
    val poles: String,
    val curve: String = "",
    val breaking: String = "",
    val diffType: String = "",
    val residual: String = ""
)

private val catalogTemplates = listOf(
    CatalogTemplate("Автомат 1P C16", "Автомат", "Systeme Electric", "Артикул не указан", "16", 1, "1", "C"),
    CatalogTemplate("Автомат 2P C25", "Автомат", "Systeme Electric", "Артикул не указан", "25", 2, "2", "C"),
    CatalogTemplate("УЗО 2P 40A 30mA тип A", "УЗО", "Systeme Electric", "Артикул не указан", "40", 2, "2", diffType = "A", residual = "30"),
    CatalogTemplate("Автомат 1P C16", "Автомат", "Schneider Electric", "Артикул не указан", "16", 1, "1", "C"),
    CatalogTemplate("Автомат 2P C25", "Автомат", "Schneider Electric", "Артикул не указан", "25", 2, "2", "C"),
    CatalogTemplate("Дифавтомат 1P+N C16 30mA тип A", "Дифавтомат", "Schneider Electric", "Артикул не указан", "16", 2, "2", "C", diffType = "A", residual = "30"),
    CatalogTemplate("Автомат 1P C16", "Автомат", "ABB", "Артикул не указан", "16", 1, "1", "C"),
    CatalogTemplate("Автомат 2P C25", "Автомат", "ABB", "Артикул не указан", "25", 2, "2", "C"),
    CatalogTemplate("УЗО 2P 40A 30mA тип A", "УЗО", "ABB", "Артикул не указан", "40", 2, "2", diffType = "A", residual = "30")
)

private fun defaultDevices() = listOf(
    Device(1, "Вводной автомат", "Автомат", "Systeme Electric", "Артикул не указан", "25", 2,
        "2", "C", "6", "", "", "Ввод", 0, 0),
    Device(2, "Защита группы", "УЗО", "Systeme Electric", "Артикул не указан", "40", 2,
        "2", "", "", "A", "30", "Группы", 0, 2)
)

private fun loadDevices(context: Context): List<Device> {
    val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        .getString(KEY_DEVICES, null) ?: return defaultDevices()
    return runCatching {
        val array = JSONArray(raw)
        buildList {
            for (i in 0 until array.length()) {
                val o = array.getJSONObject(i)
                add(Device(
                    id = o.optLong("id", i.toLong() + 1),
                    name = o.optString("name", "Аппарат"),
                    type = o.optString("type", "Автомат"),
                    manufacturer = o.optString("manufacturer", ""),
                    model = o.optString("model", "Артикул не указан"),
                    current = o.optString("current", ""),
                    modules = o.optInt("modules", 1).coerceIn(1, MODULES_PER_ROW),
                    poles = o.optString("poles", ""),
                    curve = o.optString("curve", ""),
                    breaking = o.optString("breaking", ""),
                    diffType = o.optString("diffType", ""),
                    residual = o.optString("residual", ""),
                    line = o.optString("line", ""),
                    row = o.optInt("row", 0).coerceIn(0, ROWS - 1),
                    start = o.optInt("start", 0).coerceIn(0, MODULES_PER_ROW - 1)
                ))
            }
        }
    }.getOrElse { defaultDevices() }
}

private fun saveDevices(context: Context, devices: List<Device>) {
    val array = JSONArray()
    devices.forEach { d ->
        array.put(JSONObject().apply {
            put("id", d.id); put("name", d.name); put("type", d.type)
            put("manufacturer", d.manufacturer); put("model", d.model); put("current", d.current)
            put("modules", d.modules); put("poles", d.poles); put("curve", d.curve)
            put("breaking", d.breaking); put("diffType", d.diffType)
            put("residual", d.residual); put("line", d.line)
            put("row", d.row); put("start", d.start)
        })
    }
    context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        .edit().putString(KEY_DEVICES, array.toString()).apply()
}

private fun isFree(
    devices: List<Device>, movingId: Long, row: Int, start: Int, width: Int
): Boolean {
    if (row !in 0 until ROWS || width !in 1..MODULES_PER_ROW ||
        start < 0 || start + width > MODULES_PER_ROW) return false
    return devices.none { d ->
        d.id != movingId && d.row == row &&
            start < d.start + d.modules && d.start < start + width
    }
}

private fun firstFree(devices: List<Device>, width: Int): Pair<Int, Int>? {
    if (width !in 1..MODULES_PER_ROW) return null
    for (row in 0 until ROWS) {
        for (start in 0..MODULES_PER_ROW - width) {
            if (isFree(devices, -1L, row, start, width)) return row to start
        }
    }
    return null
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { ElectroApp() }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ElectroApp() {
    val context = LocalContext.current
    val devices = remember(context) {
        mutableStateListOf<Device>().apply { addAll(loadDevices(context)) }
    }
    val planSymbols = remember { mutableStateListOf<PlanSymbol>() }
    var nextId by remember { mutableLongStateOf((devices.maxOfOrNull { it.id } ?: 0L) + 1L) }
    var page by remember { mutableStateOf(Page.BOARD) }
    var editorId by remember { mutableStateOf<Long?>(null) }
    var message by remember { mutableStateOf("") }

    LaunchedEffect(devices.toList()) { saveDevices(context, devices.toList()) }

    fun move(id: Long, row: Int, start: Int): Boolean {
        val index = devices.indexOfFirst { it.id == id }
        if (index < 0) return false
        val old = devices[index]
        if (!isFree(devices, id, row, start, old.modules)) return false
        devices[index] = old.copy(row = row, start = start)
        return true
    }

    MaterialTheme(colorScheme = darkColorScheme(primary = Color(0xFF70C7FF))) {
        Scaffold(
            topBar = {
                TopAppBar(title = {
                    Column {
                        Text("ЭлектроПроект", fontWeight = FontWeight.Bold)
                        Text("Проектирование электрики · v0.2",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                })
            },
            bottomBar = {
                NavigationBar {
                    Page.entries.forEach { item ->
                        NavigationBarItem(
                            selected = page == item,
                            onClick = { page = item },
                            icon = { Text(item.icon, fontSize = 20.sp) },
                            label = { Text(item.label) }
                        )
                    }
                }
            }
        ) { padding ->
            when (page) {
                Page.BOARD -> BoardPage(
                    Modifier.padding(padding), devices,
                    onAdd = { editorId = -1L; message = "" },
                    onCatalogAdd = { template ->
                        val pos = firstFree(devices, template.modules)
                        if (pos == null) {
                            message = "В щите нет свободного места для шаблона шириной ${template.modules} мод."
                        } else {
                            devices.add(Device(
                                id = nextId++,
                                name = template.name,
                                type = template.type,
                                manufacturer = template.manufacturer,
                                model = template.model,
                                current = template.current,
                                modules = template.modules,
                                poles = template.poles,
                                curve = template.curve,
                                breaking = template.breaking,
                                diffType = template.diffType,
                                residual = template.residual,
                                line = "",
                                row = pos.first,
                                start = pos.second
                            ))
                            message = "Шаблон добавлен. Проверь паспортные данные и артикул."
                        }
                    },
                    onEdit = { editorId = it.id; message = "" },
                    onDelete = {
                        devices.removeAll { d -> d.id == it.id }
                        message = "Аппарат удалён"
                    },
                    onMove = { id, row, start ->
                        val ok = move(id, row, start)
                        message = if (ok) "Новое положение сохранено"
                            else "Место занято или аппарат выходит за границы щита"
                        ok
                    },
                    message = message
                )
                Page.PLAN -> PlanPage(Modifier.padding(padding), planSymbols)
                Page.SCHEME -> SchemePage(Modifier.padding(padding), devices)
                Page.AI -> AiPage(Modifier.padding(padding))
            }
        }
    }

    val targetId = editorId
    if (targetId != null) {
        val currentDevice = devices.firstOrNull { it.id == targetId }
        DeviceDialog(
            device = currentDevice,
            onDismiss = { editorId = null },
            onSave = { draft ->
                if (currentDevice == null) {
                    val pos = firstFree(devices, draft.modules)
                    if (pos == null) {
                        message = "В щите нет свободного места для аппарата шириной ${draft.modules} мод."
                    } else {
                        devices.add(draft.copy(id = nextId++, row = pos.first, start = pos.second))
                        message = "Аппарат добавлен"
                    }
                } else {
                    val pos = if (isFree(devices, currentDevice.id, currentDevice.row,
                            currentDevice.start, draft.modules)) {
                        currentDevice.row to currentDevice.start
                    } else {
                        firstFree(devices.filterNot { it.id == currentDevice.id }, draft.modules)
                    }
                    if (pos == null) {
                        message = "Не хватает свободных модулей для изменения ширины"
                    } else {
                        val index = devices.indexOfFirst { it.id == currentDevice.id }
                        if (index >= 0) devices[index] = draft.copy(
                            id = currentDevice.id, row = pos.first, start = pos.second
                        )
                        message = "Параметры аппарата сохранены"
                    }
                }
                editorId = null
            }
        )
    }
}

@Composable
private fun BoardPage(
    modifier: Modifier,
    devices: SnapshotStateList<Device>,
    onAdd: () -> Unit,
    onCatalogAdd: (CatalogTemplate) -> Unit,
    onEdit: (Device) -> Unit,
    onDelete: (Device) -> Unit,
    onMove: (Long, Int, Int) -> Boolean,
    message: String
) {
    var catalogOpen by remember { mutableStateOf(false) }
    val occupied = devices.sumOf { it.modules }
    val free = ROWS * MODULES_PER_ROW - occupied
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("КОНСТРУКТОР ЭЛЕКТРОЩИТА", color = MaterialTheme.colorScheme.primary,
            style = MaterialTheme.typography.labelLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatCard("Аппараты", devices.size.toString(), Modifier.weight(1f))
            StatCard("Занято", "$occupied / 24", Modifier.weight(1f))
            StatCard("Свободно", free.toString(), Modifier.weight(1f))
        }
        Text("Корпус: 2 ряда по 12 DIN-модулей", style = MaterialTheme.typography.titleMedium)
        Text("Перетащи аппарат пальцем на нужную позицию. Занятые места недоступны.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        PanelLayout(devices, onMove)
        if (message.isNotBlank()) {
            Text(message, color = if (message.contains("занято") ||
                message.contains("Не хватает") || message.contains("нет свободного"))
                MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.bodySmall)
        }
        Button(onClick = onAdd, modifier = Modifier.fillMaxWidth()) {
            Text("+ Добавить аппарат вручную")
        }
        OutlinedButton(onClick = { catalogOpen = true }, modifier = Modifier.fillMaxWidth()) {
            Text("Открыть каталог оборудования")
        }
        Text("ОБОРУДОВАНИЕ", style = MaterialTheme.typography.titleMedium)
        devices.sortedWith(compareBy<Device> { it.row }.thenBy { it.start }).forEach { d ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(d.name, fontWeight = FontWeight.SemiBold)
                            Text("${d.type} · ${d.current} А · ${d.poles.ifBlank { "?" }}P · ${d.modules} мод.",
                                style = MaterialTheme.typography.bodySmall)
                        }
                        Text("Q${d.id}", color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Bold)
                    }
                    Text("${d.manufacturer.ifBlank { "Производитель не указан" }} · ${d.model} · ряд ${d.row + 1}, модуль ${d.start + 1}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = { onEdit(d) }) { Text("Изменить") }
                        TextButton(onClick = { onDelete(d) }) {
                            Text("Удалить", color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        }
        Text("Проверяется только расположение и пересечение аппаратов. Электрические расчёты и соответствие нормам не проверяются.",
            color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        Text("Состав и положение щита автоматически сохраняются на этом телефоне.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (catalogOpen) {
        CatalogDialog(
            onDismiss = { catalogOpen = false },
            onSelect = { template ->
                onCatalogAdd(template)
                catalogOpen = false
            }
        )
    }
}

@Composable
private fun StatCard(label: String, value: String, modifier: Modifier) {
    Card(modifier) {
        Column(Modifier.padding(10.dp)) {
            Text(value, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text(label, style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
private fun PanelLayout(
    devices: List<Device>,
    onMove: (Long, Int, Int) -> Boolean
) {
    val rowHeight = 62.dp
    val rowGap = 9.dp
    BoxWithConstraints(Modifier.fillMaxWidth().height(rowHeight * ROWS.toFloat() + rowGap)) {
        val density = androidx.compose.ui.platform.LocalDensity.current
        val moduleWidth = maxWidth / MODULES_PER_ROW
        val modulePx = with(density) { moduleWidth.toPx() }
        val rowPitchPx = with(density) { (rowHeight + rowGap).toPx() }
        Column(verticalArrangement = Arrangement.spacedBy(rowGap)) {
            repeat(ROWS) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(1.dp)) {
                    repeat(MODULES_PER_ROW) { slot ->
                        Box(
                            Modifier.weight(1f).height(rowHeight)
                                .background(Color(0xFF25313B), RoundedCornerShape(4.dp))
                                .border(1.dp, Color(0xFF3B4B59), RoundedCornerShape(4.dp)),
                            contentAlignment = Alignment.TopStart
                        ) {
                            Text((slot + 1).toString(), Modifier.padding(3.dp),
                                color = Color(0xFF718493), fontSize = 8.sp)
                        }
                    }
                }
            }
        }
        devices.forEach { d ->
            var dragX by remember(d.id) { mutableFloatStateOf(0f) }
            var dragY by remember(d.id) { mutableFloatStateOf(0f) }
            Box(
                Modifier.offset {
                    IntOffset(
                        (d.start * modulePx + dragX).roundToInt(),
                        (d.row * rowPitchPx + dragY).roundToInt()
                    )
                }
                    .width(moduleWidth * d.modules)
                    .height(rowHeight)
                    .padding(horizontal = 1.dp)
                    .background(Color(0xFF276487), RoundedCornerShape(5.dp))
                    .border(1.dp, Color(0xFF70C7FF), RoundedCornerShape(5.dp))
                    .pointerInput(d.id, d.row, d.start, d.modules) {
                        detectDragGestures(
                            onDragStart = { dragX = 0f; dragY = 0f },
                            onDragEnd = {
                                val start = ((d.start * modulePx + dragX) / modulePx)
                                    .roundToInt().coerceIn(0, MODULES_PER_ROW - d.modules)
                                val row = ((d.row * rowPitchPx + dragY) / rowPitchPx)
                                    .roundToInt().coerceIn(0, ROWS - 1)
                                onMove(d.id, row, start)
                                dragX = 0f; dragY = 0f
                            },
                            onDragCancel = { dragX = 0f; dragY = 0f },
                            onDrag = { change, amount ->
                                dragX += amount.x
                                dragY += amount.y
                                change.consume()
                            }
                        )
                    },
                contentAlignment = Alignment.Center
            ) {
                Text("Q${d.id}", color = Color.White, fontWeight = FontWeight.Bold,
                    fontSize = if (d.modules == 1) 9.sp else 12.sp)
            }
        }
    }
}

@Composable
private fun CatalogDialog(
    onDismiss: () -> Unit,
    onSelect: (CatalogTemplate) -> Unit
) {
    var manufacturer by remember { mutableStateOf("Все") }
    var category by remember { mutableStateOf("Все") }
    var query by remember { mutableStateOf("") }
    val manufacturers = listOf("Все", "Systeme Electric", "Schneider Electric", "ABB")
    val categories = listOf("Все", "Автомат", "УЗО", "Дифавтомат")
    val filtered = catalogTemplates.filter { item ->
        (manufacturer == "Все" || item.manufacturer == manufacturer) &&
            (category == "Все" || item.type == category) &&
            (query.isBlank() || item.name.contains(query, true) ||
                item.manufacturer.contains(query, true))
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Каталог оборудования") },
        text = {
            Column(
                Modifier.heightIn(max = 540.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(9.dp)
            ) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text("Поиск по названию или производителю") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Text("Производитель", style = MaterialTheme.typography.labelLarge)
                manufacturers.forEach { brand ->
                    FilterChip(
                        selected = manufacturer == brand,
                        onClick = { manufacturer = brand },
                        label = { Text(brand) }
                    )
                }
                Text("Тип аппарата", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    categories.forEach { kind ->
                        FilterChip(
                            selected = category == kind,
                            onClick = { category = kind },
                            label = { Text(kind) }
                        )
                    }
                }
                Text("Найдено: ${filtered.size}", style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                filtered.forEach { item ->
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(item.name, fontWeight = FontWeight.SemiBold)
                            Text(item.manufacturer, color = MaterialTheme.colorScheme.primary,
                                style = MaterialTheme.typography.labelMedium)
                            Text("${item.current} А · ${item.poles}P · ${item.modules} DIN-мод.",
                                style = MaterialTheme.typography.bodySmall)
                            if (item.type == "Автомат") {
                                Text("Характеристика ${item.curve}",
                                    style = MaterialTheme.typography.bodySmall)
                            } else {
                                Text("${item.type} · тип ${item.diffType} · IΔn ${item.residual} мА",
                                    style = MaterialTheme.typography.bodySmall)
                            }
                            Text("Типовой шаблон. Артикул и паспортные параметры не подтверждены — сверить с документацией производителя.",
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.labelSmall)
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                TextButton(onClick = { onSelect(item) }) { Text("Добавить в щит") }
                            }
                        }
                    }
                }
                if (filtered.isEmpty()) {
                    Text("По этому запросу ничего не найдено.")
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Закрыть") } }
    )
}

@Composable
private fun DeviceDialog(
    device: Device?,
    onDismiss: () -> Unit,
    onSave: (Device) -> Unit
) {
    var name by remember(device?.id) { mutableStateOf(device?.name ?: "Новый аппарат") }
    var type by remember(device?.id) { mutableStateOf(device?.type ?: "Автомат") }
    var manufacturer by remember(device?.id) { mutableStateOf(device?.manufacturer ?: "Systeme Electric") }
    var model by remember(device?.id) { mutableStateOf(device?.model ?: "Артикул не указан") }
    var current by remember(device?.id) { mutableStateOf(device?.current ?: "16") }
    var width by remember(device?.id) { mutableStateOf((device?.modules ?: 1).toString()) }
    var poles by remember(device?.id) { mutableStateOf(device?.poles ?: "1") }
    var curve by remember(device?.id) { mutableStateOf(device?.curve ?: "C") }
    var breaking by remember(device?.id) { mutableStateOf(device?.breaking ?: "6") }
    var diffType by remember(device?.id) { mutableStateOf(device?.diffType ?: "A") }
    var residual by remember(device?.id) { mutableStateOf(device?.residual ?: "30") }
    var line by remember(device?.id) { mutableStateOf(device?.line ?: "") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (device == null) "Добавить аппарат" else "Изменить аппарат") },
        text = {
            Column(Modifier.heightIn(max = 510.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(7.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("Название") }, singleLine = true)
                OutlinedTextField(type, { type = it }, label = { Text("Тип аппарата") }, singleLine = true)
                OutlinedTextField(manufacturer, { manufacturer = it }, label = { Text("Производитель") }, singleLine = true)
                OutlinedTextField(model, { model = it }, label = { Text("Модель / артикул") }, singleLine = true)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(current, { current = it }, Modifier.weight(1f),
                        label = { Text("Ток, А") }, singleLine = true)
                    OutlinedTextField(width, { width = it.filter(Char::isDigit).take(2) },
                        Modifier.weight(1f), label = { Text("Модули DIN") }, singleLine = true)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(poles, { poles = it }, Modifier.weight(1f),
                        label = { Text("Полюсов") }, singleLine = true)
                    OutlinedTextField(curve, { curve = it }, Modifier.weight(1f),
                        label = { Text("Характеристика") }, singleLine = true)
                }
                OutlinedTextField(breaking, { breaking = it }, label = { Text("Отключающая способность, кА") }, singleLine = true)
                OutlinedTextField(diffType, { diffType = it }, label = { Text("Тип дифзащиты AC/A/F/B") }, singleLine = true)
                OutlinedTextField(residual, { residual = it }, label = { Text("IΔn, мА") }, singleLine = true)
                OutlinedTextField(line, { line = it }, label = { Text("Линия / нагрузка") }, singleLine = true)
                Text("Параметры вводятся вручную. Проверка правильности выбора аппарата ещё не реализована.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val modules = width.toIntOrNull()?.coerceIn(1, MODULES_PER_ROW) ?: 1
                onSave(Device(
                    id = device?.id ?: 0L,
                    name = name.ifBlank { "Аппарат" },
                    type = type.ifBlank { "Устройство" },
                    manufacturer = manufacturer,
                    model = model,
                    current = current,
                    modules = modules,
                    poles = poles,
                    curve = curve,
                    breaking = breaking,
                    diffType = diffType,
                    residual = residual,
                    line = line,
                    row = device?.row ?: 0,
                    start = device?.start ?: 0
                ))
            }) { Text("Сохранить") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } }
    )
}

@Composable
private fun PlanPage(modifier: Modifier, points: SnapshotStateList<PlanSymbol>) {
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
                points.add(PlanSymbol((p.x / size.width).coerceIn(0.06f, 0.94f),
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
        points.forEachIndexed { index, p ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${index + 1}. ${p.type}", Modifier.weight(1f))
                TextButton(onClick = { points.removeAt(index) }) { Text("Удалить") }
            }
        }
        Text("Стены, двери, окна, точные размеры и кабельные трассы пока не добавлены.",
            color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun SchemePage(modifier: Modifier, devices: List<Device>) {
    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("ВЕДОМОСТЬ АППАРАТОВ", color = MaterialTheme.colorScheme.primary,
            style = MaterialTheme.typography.labelLarge)
        devices.sortedWith(compareBy<Device> { it.row }.thenBy { it.start }).forEachIndexed { i, d ->
            Card(Modifier.fillMaxWidth()) {
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Q${i + 1}", Modifier.width(42.dp),
                        color = MaterialTheme.colorScheme.primary)
                    Column {
                        Text(d.name, fontWeight = FontWeight.SemiBold)
                        Text("${d.type} · ${d.current} А · ${d.modules} мод. · ряд ${d.row + 1}",
                            style = MaterialTheme.typography.bodySmall)
                        Text("${d.manufacturer} · ${d.model} · ${d.line}",
                            style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
        Text("Это ведомость оборудования, а не проверенная однолинейная схема. Соединения и электрические проверки не подключены.",
            color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun AiPage(modifier: Modifier) {
    Column(modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("AI-ПОМОЩНИК", color = MaterialTheme.colorScheme.primary,
            style = MaterialTheme.typography.labelLarge)
        Text("Помощь по проекту", style = MaterialTheme.typography.headlineSmall)
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp)) {
                Text("Здесь будет чат с анализом состава щита, линий и плана квартиры.")
                Spacer(Modifier.height(8.dp))
                Text("AI API пока не подключён. Ключ доступа должен храниться на сервере, не внутри APK.",
                    color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
