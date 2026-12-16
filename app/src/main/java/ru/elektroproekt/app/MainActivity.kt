package ru.elektroproekt.app

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.nativeCanvas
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
private const val KEY_ROOM_PLAN = "room_plan"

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

private data class PlanElement(
    val id: Long,
    val x: Float,
    val y: Float,
    val type: String,
    val wall: String = ""
)

private data class RoutePoint(val x: Float, val y: Float)

private data class PlanCable(
    val id: Long,
    val fromElementId: Long,
    val toElementId: Long,
    val groupName: String,
    val deviceId: Long? = null,
    val routePoints: List<RoutePoint> = emptyList(),
    val cableType: String = "ВВГнг(А)-LS",
    val crossSection: String = "3×2.5 мм²"
)

private data class RoomPlan(
    val id: Long = 1L,
    val name: String = "Комната 1",
    val width: Float = 4.2f,
    val height: Float = 3.6f,
    val positionX: Float = 0f,
    val positionY: Float = 0f,
    val elements: List<PlanElement> = emptyList(),
    val cables: List<PlanCable> = emptyList()
)

private data class ApartmentCable(
    val id: Long,
    val fromRoomId: Long,
    val fromElementId: Long,
    val toRoomId: Long,
    val toElementId: Long,
    val groupName: String,
    val estimatedLength: Float,
    val routeKind: String = "Межкомнатная трасса",
    val deviceId: Long? = null,
    val cableType: String = "ВВГнг(А)-LS",
    val crossSection: String = "3×2.5 мм²"
)

private data class ApartmentPlan(
    val rooms: List<RoomPlan> = listOf(RoomPlan()),
    val selectedRoomId: Long = 1L,
    val interRoomCables: List<ApartmentCable> = emptyList()
)

private data class ImportedProject(
    val devices: List<Device>,
    val apartment: ApartmentPlan
)

private data class RoomRect(
    val left: Float,
    val top: Float,
    val width: Float,
    val height: Float
)

private fun calculateRoomRect(
    viewWidth: Float,
    viewHeight: Float,
    roomWidth: Float,
    roomHeight: Float
): RoomRect {
    val padding = 34f
    val availableWidth = (viewWidth - padding * 2).coerceAtLeast(1f)
    val availableHeight = (viewHeight - padding * 2).coerceAtLeast(1f)
    val scale = minOf(availableWidth / roomWidth.coerceAtLeast(0.1f),
        availableHeight / roomHeight.coerceAtLeast(0.1f))
    val drawWidth = roomWidth * scale
    val drawHeight = roomHeight * scale
    return RoomRect(
        left = (viewWidth - drawWidth) / 2f,
        top = (viewHeight - drawHeight) / 2f,
        width = drawWidth,
        height = drawHeight
    )
}

private fun roomToJson(room: RoomPlan) = JSONObject().apply {
    put("id", room.id)
    put("name", room.name)
    put("width", room.width)
    put("height", room.height)
    put("positionX", room.positionX)
    put("positionY", room.positionY)
    val items = JSONArray()
    room.elements.forEach { element ->
        items.put(JSONObject().apply {
            put("id", element.id)
            put("x", element.x)
            put("y", element.y)
            put("type", element.type)
            put("wall", element.wall)
        })
    }
    put("elements", items)
    val connections = JSONArray()
    room.cables.forEach { cable ->
        connections.put(JSONObject().apply {
            put("id", cable.id)
            put("fromElementId", cable.fromElementId)
            put("toElementId", cable.toElementId)
            put("groupName", cable.groupName)
            if (cable.deviceId == null) put("deviceId", JSONObject.NULL)
            else put("deviceId", cable.deviceId)
            put("cableType", cable.cableType)
            put("crossSection", cable.crossSection)
            val route = JSONArray()
            cable.routePoints.forEach { point ->
                route.put(JSONObject().apply {
                    put("x", point.x)
                    put("y", point.y)
                })
            }
            put("routePoints", route)
        })
    }
    put("cables", connections)
}

private fun parseRoom(root: JSONObject, index: Int): RoomPlan {
    val elements = root.optJSONArray("elements") ?: JSONArray()
    val connections = root.optJSONArray("cables") ?: JSONArray()
    return RoomPlan(
        id = root.optLong("id", index.toLong() + 1).coerceAtLeast(1L),
        name = root.optString("name", "Комната ${index + 1}").ifBlank { "Комната ${index + 1}" },
        width = root.optDouble("width", 4.2).toFloat().coerceIn(1f, 30f),
        height = root.optDouble("height", 3.6).toFloat().coerceIn(1f, 30f),
        positionX = root.optDouble("positionX", (index % 2) * 5.2).toFloat().coerceIn(-100f, 100f),
        positionY = root.optDouble("positionY", (index / 2) * 4.6).toFloat().coerceIn(-100f, 100f),
        elements = buildList {
            for (i in 0 until elements.length()) {
                val item = elements.optJSONObject(i) ?: continue
                add(PlanElement(
                    id = item.optLong("id", i.toLong() + 1).coerceAtLeast(1L),
                    x = item.optDouble("x", 0.5).toFloat().coerceIn(0f, 1f),
                    y = item.optDouble("y", 0.5).toFloat().coerceIn(0f, 1f),
                    type = item.optString("type", "Розетка"),
                    wall = item.optString("wall", "")
                ))
            }
        },
        cables = buildList {
            for (i in 0 until connections.length()) {
                val item = connections.optJSONObject(i) ?: continue
                val fromId = item.optLong("fromElementId", -1L)
                val toId = item.optLong("toElementId", -1L)
                if (fromId == toId || fromId < 0L || toId < 0L) continue
                add(PlanCable(
                    id = item.optLong("id", i.toLong() + 1).coerceAtLeast(1L),
                    fromElementId = fromId,
                    toElementId = toId,
                    groupName = item.optString("groupName", "Группа 1"),
                    deviceId = if (item.has("deviceId") && !item.isNull("deviceId"))
                        item.optLong("deviceId") else null,
                    routePoints = buildList {
                        val route = item.optJSONArray("routePoints") ?: JSONArray()
                        for (pointIndex in 0 until route.length()) {
                            val point = route.optJSONObject(pointIndex) ?: continue
                            add(RoutePoint(
                                point.optDouble("x", 0.5).toFloat().coerceIn(0f, 1f),
                                point.optDouble("y", 0.5).toFloat().coerceIn(0f, 1f)
                            ))
                        }
                    },
                    cableType = item.optString("cableType", "ВВГнг(А)-LS"),
                    crossSection = item.optString("crossSection", "3×2.5 мм²")
                ))
            }
        }
    )
}

private fun apartmentToJson(apartment: ApartmentPlan) = JSONObject().apply {
    val rooms = JSONArray()
    apartment.rooms.forEach { rooms.put(roomToJson(it)) }
    put("rooms", rooms)
    put("selectedRoomId", apartment.selectedRoomId)
    val interRoomCables = JSONArray()
    apartment.interRoomCables.forEach { cable ->
        interRoomCables.put(JSONObject().apply {
            put("id", cable.id)
            put("fromRoomId", cable.fromRoomId)
            put("fromElementId", cable.fromElementId)
            put("toRoomId", cable.toRoomId)
            put("toElementId", cable.toElementId)
            put("groupName", cable.groupName)
            put("estimatedLength", cable.estimatedLength)
            put("routeKind", cable.routeKind)
            if (cable.deviceId == null) put("deviceId", JSONObject.NULL)
            else put("deviceId", cable.deviceId)
            put("cableType", cable.cableType)
            put("crossSection", cable.crossSection)
        })
    }
    put("interRoomCables", interRoomCables)
}

private fun parseApartment(root: JSONObject): ApartmentPlan {
    val roomsArray = root.optJSONArray("rooms")
    val rooms = if (roomsArray != null) {
        buildList {
            for (i in 0 until roomsArray.length()) {
                val item = roomsArray.optJSONObject(i) ?: continue
                add(parseRoom(item, i))
            }
        }
    } else {
        // Migration from v0.4: a single room was stored at the root level.
        listOf(parseRoom(root, 0))
    }.ifEmpty { listOf(RoomPlan()) }

    val requestedId = root.optLong("selectedRoomId", rooms.first().id)
    val selectedId = rooms.firstOrNull { it.id == requestedId }?.id ?: rooms.first().id
    val linksArray = root.optJSONArray("interRoomCables") ?: JSONArray()
    val interRoomCables = buildList {
        for (i in 0 until linksArray.length()) {
            val item = linksArray.optJSONObject(i) ?: continue
            val fromRoomId = item.optLong("fromRoomId", -1L)
            val toRoomId = item.optLong("toRoomId", -1L)
            val fromElementId = item.optLong("fromElementId", -1L)
            val toElementId = item.optLong("toElementId", -1L)
            val fromRoom = rooms.firstOrNull { it.id == fromRoomId }
            val toRoom = rooms.firstOrNull { it.id == toRoomId }
            val length = item.optDouble("estimatedLength", -1.0).toFloat()
            if (fromRoom == null || toRoom == null || fromRoomId == toRoomId ||
                fromRoom.elements.none { it.id == fromElementId } ||
                toRoom.elements.none { it.id == toElementId } ||
                !length.isFinite() || length <= 0f) continue
            add(ApartmentCable(
                id = item.optLong("id", i.toLong() + 1).coerceAtLeast(1L),
                fromRoomId = fromRoomId,
                fromElementId = fromElementId,
                toRoomId = toRoomId,
                toElementId = toElementId,
                groupName = item.optString("groupName", "Межкомнатная линия"),
                estimatedLength = length.coerceAtMost(10000f),
                routeKind = item.optString("routeKind", "Межкомнатная трасса"),
                deviceId = if (item.has("deviceId") && !item.isNull("deviceId"))
                    item.optLong("deviceId") else null,
                cableType = item.optString("cableType", "ВВГнг(А)-LS"),
                crossSection = item.optString("crossSection", "3×2.5 мм²")
            ))
        }
    }
    return ApartmentPlan(
        rooms = rooms,
        selectedRoomId = selectedId,
        interRoomCables = interRoomCables
    )
}

private fun loadApartmentPlan(context: Context): ApartmentPlan {
    val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        .getString(KEY_ROOM_PLAN, null) ?: return ApartmentPlan()
    return runCatching { parseApartment(JSONObject(raw)) }.getOrElse { ApartmentPlan() }
}

private fun saveApartmentPlan(context: Context, apartment: ApartmentPlan) {
    context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        .edit().putString(KEY_ROOM_PLAN, apartmentToJson(apartment).toString()).apply()
}

private fun deviceToJson(device: Device) = JSONObject().apply {
    put("id", device.id); put("name", device.name); put("type", device.type)
    put("manufacturer", device.manufacturer); put("model", device.model)
    put("current", device.current); put("modules", device.modules)
    put("poles", device.poles); put("curve", device.curve); put("breaking", device.breaking)
    put("diffType", device.diffType); put("residual", device.residual); put("line", device.line)
    put("row", device.row); put("start", device.start)
}

private fun parseDeviceArray(array: JSONArray): List<Device> = buildList {
    for (i in 0 until array.length()) {
        val o = array.optJSONObject(i) ?: continue
        add(Device(
            id = o.optLong("id", i.toLong() + 1).coerceAtLeast(1L),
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

private fun loadDevices(context: Context): List<Device> {
    val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        .getString(KEY_DEVICES, null) ?: return defaultDevices()
    return runCatching { parseDeviceArray(JSONArray(raw)) }.getOrElse { defaultDevices() }
}

private fun saveDevices(context: Context, devices: List<Device>) {
    val array = JSONArray()
    devices.forEach { array.put(deviceToJson(it)) }
    context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        .edit().putString(KEY_DEVICES, array.toString()).apply()
}

private fun exportProjectJson(devices: List<Device>, apartment: ApartmentPlan): String {
    val items = JSONArray()
    devices.forEach { items.put(deviceToJson(it)) }
    return JSONObject().apply {
        put("format", "ElektroProekt")
        put("formatVersion", 1)
        put("devices", items)
        put("apartment", apartmentToJson(apartment))
    }.toString(2)
}

private fun importProjectJson(raw: String): ImportedProject? = runCatching {
    val root = JSONObject(raw)
    require(root.optString("format") == "ElektroProekt") { "Неизвестный формат файла" }
    val version = root.optInt("formatVersion", 0)
    require(version == 1) { "Версия файла проекта не поддерживается" }
    val devices = parseDeviceArray(root.optJSONArray("devices") ?: JSONArray())
    val apartmentObject = root.optJSONObject("apartment")
        ?: throw IllegalArgumentException("В файле нет плана квартиры")
    ImportedProject(devices, parseApartment(apartmentObject))
}.getOrNull()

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
    var apartmentPlan by remember(context) { mutableStateOf(loadApartmentPlan(context)) }
    var nextPlanElementId by remember {
        mutableLongStateOf(((apartmentPlan.rooms.flatMap { room ->
            room.elements.map { it.id } + room.cables.map { it.id }
        } + apartmentPlan.interRoomCables.map { it.id }).maxOrNull() ?: 0L) + 1L)
    }
    var nextRoomId by remember {
        mutableLongStateOf((apartmentPlan.rooms.maxOfOrNull { it.id } ?: 0L) + 1L)
    }
    var nextId by remember { mutableLongStateOf((devices.maxOfOrNull { it.id } ?: 0L) + 1L) }
    var page by remember { mutableStateOf(Page.BOARD) }
    var editorId by remember { mutableStateOf<Long?>(null) }
    var message by remember { mutableStateOf("") }

    LaunchedEffect(devices.toList()) { saveDevices(context, devices.toList()) }
    LaunchedEffect(apartmentPlan) { saveApartmentPlan(context, apartmentPlan) }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            runCatching {
                val json = exportProjectJson(devices.toList(), apartmentPlan)
                context.contentResolver.openOutputStream(uri)?.use { stream ->
                    stream.write(json.toByteArray(Charsets.UTF_8))
                } ?: error("Не удалось открыть файл для записи")
            }.onSuccess {
                message = "Проект экспортирован в JSON"
            }.onFailure {
                message = "Ошибка экспорта: ${it.message ?: "неизвестная ошибка"}"
            }
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            val imported = runCatching {
                val raw = context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)
                    ?.use { it.readText() } ?: error("Не удалось прочитать файл")
                importProjectJson(raw) ?: error("Неверный формат или версия файла проекта")
            }.getOrNull()
            if (imported == null) {
                message = "Не удалось импортировать проект. Проверь JSON-файл."
            } else {
                devices.clear()
                devices.addAll(imported.devices)
                apartmentPlan = imported.apartment
                nextId = (devices.maxOfOrNull { it.id } ?: 0L) + 1L
                nextRoomId = (apartmentPlan.rooms.maxOfOrNull { it.id } ?: 0L) + 1L
                nextPlanElementId = ((apartmentPlan.rooms.flatMap { room ->
                    room.elements.map { it.id } + room.cables.map { it.id }
                } + apartmentPlan.interRoomCables.map { it.id }).maxOrNull() ?: 0L) + 1L
                message = "Проект импортирован"
            }
        }
    }

    val cableCsvLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/csv")
    ) { uri ->
        if (uri != null) {
            runCatching {
                val csv = cableJournalCsv(apartmentPlan, devices.toList())
                context.contentResolver.openOutputStream(uri)?.use { stream ->
                    stream.write(csv.toByteArray(Charsets.UTF_8))
                } ?: error("Не удалось открыть файл для записи")
            }.onSuccess {
                message = "Кабельный журнал экспортирован в CSV"
            }.onFailure {
                message = "Ошибка экспорта CSV: ${it.message ?: "неизвестная ошибка"}"
            }
        }
    }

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
                        Text("Проектирование электрики · v1.1",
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
                Page.PLAN -> PlanPage(
                    Modifier.padding(padding),
                    apartment = apartmentPlan,
                    onChange = { apartmentPlan = it },
                    nextElementId = { nextPlanElementId++ },
                    nextRoomId = { nextRoomId++ },
                    devices = devices,
                    onExport = { exportLauncher.launch("ElektroProekt-project.json") },
                    onImport = { importLauncher.launch(arrayOf("application/json", "text/json", "text/plain")) },
                    message = message
                )
                Page.SCHEME -> SchemePage(
                    Modifier.padding(padding), devices, apartmentPlan,
                    onChange = { apartmentPlan = it },
                    onExportCableJournal = { cableCsvLauncher.launch("ElektroProekt-cables.csv") },
                    nextCableId = { nextPlanElementId++ }
                )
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
private fun PlanPage(
    modifier: Modifier,
    apartment: ApartmentPlan,
    onChange: (ApartmentPlan) -> Unit,
    nextElementId: () -> Long,
    nextRoomId: () -> Long,
    devices: List<Device>,
    onExport: () -> Unit,
    onImport: () -> Unit,
    message: String
) {
    val plan = apartment.rooms.firstOrNull { it.id == apartment.selectedRoomId }
        ?: apartment.rooms.firstOrNull() ?: RoomPlan()
    var selected by remember { mutableStateOf("Розетка") }
    var roomName by remember(plan.id, plan.name) { mutableStateOf(plan.name) }
    var widthText by remember(plan.id, plan.width) { mutableStateOf(plan.width.toString()) }
    var heightText by remember(plan.id, plan.height) { mutableStateOf(plan.height.toString()) }
    var roomXText by remember(plan.id, plan.positionX) { mutableStateOf(plan.positionX.toString()) }
    var roomYText by remember(plan.id, plan.positionY) { mutableStateOf(plan.positionY.toString()) }
    var cableGroupName by remember(plan.id) { mutableStateOf("Группа 1") }
    var cableType by remember(plan.id) { mutableStateOf("ВВГнг(А)-LS") }
    var crossSection by remember(plan.id) { mutableStateOf("3×2.5 мм²") }
    var snapToWall by remember(plan.id) { mutableStateOf(true) }
    var pendingCableStart by remember(plan.id) { mutableStateOf<Long?>(null) }
    var pendingCableWaypoints by remember(plan.id) { mutableStateOf<List<RoutePoint>>(emptyList()) }
    var menuCableId by remember { mutableStateOf<Long?>(null) }

    fun updateRoom(updated: RoomPlan) {
        val validInterRoomCables = apartment.interRoomCables.filterNot { cable ->
            (cable.fromRoomId == updated.id &&
                updated.elements.none { it.id == cable.fromElementId }) ||
                (cable.toRoomId == updated.id &&
                    updated.elements.none { it.id == cable.toElementId })
        }
        onChange(apartment.copy(
            rooms = apartment.rooms.map { if (it.id == updated.id) updated else it },
            selectedRoomId = updated.id,
            interRoomCables = validInterRoomCables
        ))
    }

    fun wallSnap(x: Float, y: Float): RoutePoint {
        val distances = listOf(
            (y * plan.height) to RoutePoint(x, 0f),
            ((1f - y) * plan.height) to RoutePoint(x, 1f),
            (x * plan.width) to RoutePoint(0f, y),
            ((1f - x) * plan.width) to RoutePoint(1f, y)
        )
        return distances.minBy { it.first }.second
    }

    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("ПЛАН КВАРТИРЫ · 2D", color = MaterialTheme.colorScheme.primary,
            style = MaterialTheme.typography.labelLarge)
        Text("В квартире можно вести несколько комнат. Размеры и элементы сохраняются отдельно.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)

        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Файл проекта", style = MaterialTheme.typography.titleMedium)
                Text("Экспорт сохраняет щит и все комнаты в один JSON-файл. Импорт заменяет открытый проект данными из файла.",
                    style = MaterialTheme.typography.bodySmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = onExport, modifier = Modifier.weight(1f)) { Text("Экспорт") }
                    OutlinedButton(onClick = onImport, modifier = Modifier.weight(1f)) { Text("Импорт") }
                }
                if (message.isNotBlank()) {
                    Text(message, color = MaterialTheme.colorScheme.primary,
                        style = MaterialTheme.typography.labelSmall)
                }
            }
        }

        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Комнаты квартиры · ${apartment.rooms.size}",
                    style = MaterialTheme.typography.titleMedium)
                apartment.rooms.chunked(2).forEach { pair ->
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        pair.forEach { room ->
                            FilterChip(
                                selected = room.id == plan.id,
                                onClick = {
                                    onChange(apartment.copy(selectedRoomId = room.id))
                                },
                                label = { Text(room.name, maxLines = 1) }
                            )
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            val id = nextRoomId()
                            val nextX = (apartment.rooms.maxOfOrNull { it.positionX + it.width } ?: 0f) + 1f
                            val room = RoomPlan(
                                id = id,
                                name = "Комната ${apartment.rooms.size + 1}",
                                positionX = nextX,
                                positionY = 0f
                            )
                            onChange(apartment.copy(
                                rooms = apartment.rooms + room,
                                selectedRoomId = id
                            ))
                        },
                        modifier = Modifier.weight(1f)
                    ) { Text("+ Комната") }
                    OutlinedButton(
                        onClick = {
                            if (apartment.rooms.size > 1) {
                                val remaining = apartment.rooms.filterNot { it.id == plan.id }
                                onChange(apartment.copy(
                                    rooms = remaining,
                                    selectedRoomId = remaining.first().id,
                                    interRoomCables = apartment.interRoomCables.filter {
                                        it.fromRoomId != plan.id && it.toRoomId != plan.id
                                    }
                                ))
                            }
                        },
                        enabled = apartment.rooms.size > 1,
                        modifier = Modifier.weight(1f)
                    ) { Text("Удалить комнату") }
                }
                OutlinedTextField(
                    value = roomName,
                    onValueChange = { roomName = it.take(32) },
                    label = { Text("Название выбранной комнаты") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedButton(
                    onClick = {
                        if (roomName.isNotBlank()) updateRoom(plan.copy(name = roomName.trim()))
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Сохранить название") }
            }
        }

        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Размеры: ${plan.name}", style = MaterialTheme.typography.titleMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = widthText,
                        onValueChange = { widthText = it.filter { ch -> ch.isDigit() || ch == '.' || ch == ',' } },
                        modifier = Modifier.weight(1f),
                        label = { Text("Ширина, м") },
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = heightText,
                        onValueChange = { heightText = it.filter { ch -> ch.isDigit() || ch == '.' || ch == ',' } },
                        modifier = Modifier.weight(1f),
                        label = { Text("Длина, м") },
                        singleLine = true
                    )
                }
                Button(
                    onClick = {
                        val w = widthText.replace(',', '.').toFloatOrNull()
                        val h = heightText.replace(',', '.').toFloatOrNull()
                        if (w != null && h != null && w in 1f..30f && h in 1f..30f) {
                            updateRoom(plan.copy(width = w, height = h))
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Применить размеры") }
                Divider()
                Text("Положение комнаты на общем плане, метры от условного начала")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = roomXText,
                        onValueChange = { roomXText = it.filter { ch -> ch.isDigit() || ch == '.' || ch == ',' || ch == '-' } },
                        modifier = Modifier.weight(1f),
                        label = { Text("X · влево/вправо") },
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = roomYText,
                        onValueChange = { roomYText = it.filter { ch -> ch.isDigit() || ch == '.' || ch == ',' || ch == '-' } },
                        modifier = Modifier.weight(1f),
                        label = { Text("Y · сверху вниз") },
                        singleLine = true
                    )
                }
                OutlinedButton(
                    onClick = {
                        val x = roomXText.replace(',', '.').toFloatOrNull()
                        val y = roomYText.replace(',', '.').toFloatOrNull()
                        if (x != null && y != null && x.isFinite() && y.isFinite() &&
                            x in -100f..100f && y in -100f..100f) {
                            updateRoom(plan.copy(positionX = x, positionY = y))
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Сохранить положение комнаты") }
                Text("Новые комнаты добавляются справа. Координаты можно менять, чтобы разложить их на схеме.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        Text("Элементы", style = MaterialTheme.typography.titleMedium)
        val tools = listOf("Розетка", "Выключатель", "Светильник", "Коробка", "Дверь", "Окно", "Кабель")
        tools.chunked(4).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                row.forEach { kind ->
                    FilterChip(
                        selected = selected == kind,
                        onClick = {
                            selected = kind
                            pendingCableStart = null
                            pendingCableWaypoints = emptyList()
                        },
                        label = { Text(kind) }
                    )
                }
            }
        }

        if (selected == "Кабель") {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    OutlinedTextField(
                        value = cableGroupName,
                        onValueChange = { cableGroupName = it.take(40) },
                        label = { Text("Название линии / группы") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = cableType,
                        onValueChange = { cableType = it.take(40) },
                        label = { Text("Марка кабеля (запись вручную)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = crossSection,
                        onValueChange = { crossSection = it.take(24) },
                        label = { Text("Сечение (запись вручную)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = snapToWall, onCheckedChange = { snapToWall = it })
                        Text("Промежуточные точки привязывать к стене",
                            style = MaterialTheme.typography.bodySmall)
                    }
                    Text(
                        when {
                            pendingCableStart == null ->
                                "1) Нажми на начальную электрическую точку."
                            else ->
                                "2) Добавь повороты касанием пустых мест на плане. 3) Нажми на конечную точку."
                        },
                        color = MaterialTheme.colorScheme.primary,
                        style = MaterialTheme.typography.bodySmall
                    )
                    if (pendingCableStart != null) {
                        Text("Промежуточных поворотов: ${pendingCableWaypoints.size}",
                            style = MaterialTheme.typography.labelSmall)
                        TextButton(onClick = {
                            pendingCableStart = null
                            pendingCableWaypoints = emptyList()
                        }) { Text("Отменить прокладку") }
                    }
                    Text("Тап по пустому месту добавляет угол маршрута. При включённой привязке он переносится на ближайшую стену.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        } else {
            Text("Выбери символ и нажми на чертёж, чтобы разместить его. Дверь и окно привязываются к ближайшей стене.",
                style = MaterialTheme.typography.bodySmall)
        }

        Canvas(
            Modifier.fillMaxWidth()
                .height(330.dp)
                .background(Color(0xFF202832), RoundedCornerShape(8.dp))
                .pointerInput(
                    selected, plan.id, plan.width, plan.height, plan.elements,
                    pendingCableStart, pendingCableWaypoints, cableGroupName,
                    cableType, crossSection, snapToWall
                ) {
                    detectTapGestures { point ->
                        val rect = calculateRoomRect(
                            size.width.toFloat(), size.height.toFloat(), plan.width, plan.height
                        )
                        val x = ((point.x - rect.left) / rect.width).coerceIn(0f, 1f)
                        val y = ((point.y - rect.top) / rect.height).coerceIn(0f, 1f)
                        if (point.x in rect.left..(rect.left + rect.width) &&
                            point.y in rect.top..(rect.top + rect.height)) {
                            if (selected == "Кабель") {
                                val candidate = plan.elements
                                    .filter { it.type !in listOf("Дверь", "Окно") }
                                    .map { element ->
                                        val ex = rect.left + element.x * rect.width
                                        val ey = rect.top + element.y * rect.height
                                        val dx = point.x - ex
                                        val dy = point.y - ey
                                        element to (dx * dx + dy * dy)
                                    }
                                    .minByOrNull { it.second }
                                    ?.takeIf { it.second <= 34f * 34f }?.first

                                if (candidate == null) {
                                    if (pendingCableStart != null) {
                                        val bend = if (snapToWall) wallSnap(x, y)
                                            else RoutePoint(x, y)
                                        if (pendingCableWaypoints.lastOrNull() != bend) {
                                            pendingCableWaypoints = pendingCableWaypoints + bend
                                        }
                                    }
                                } else {
                                    val firstId = pendingCableStart
                                    if (firstId == null) {
                                        pendingCableStart = candidate.id
                                        pendingCableWaypoints = emptyList()
                                    } else if (firstId == candidate.id) {
                                        pendingCableStart = null
                                        pendingCableWaypoints = emptyList()
                                    } else {
                                        val alreadyExists = plan.cables.any {
                                            (it.fromElementId == firstId && it.toElementId == candidate.id) ||
                                                (it.fromElementId == candidate.id && it.toElementId == firstId)
                                        }
                                        if (!alreadyExists && cableGroupName.isNotBlank()) {
                                            updateRoom(plan.copy(cables = plan.cables + PlanCable(
                                                id = nextElementId(),
                                                fromElementId = firstId,
                                                toElementId = candidate.id,
                                                groupName = cableGroupName.trim(),
                                                routePoints = buildCableWaypoints(
                                                    plan, fromElement = plan.elements.first { it.id == firstId },
                                                    toElement = candidate,
                                                    waypoints = pendingCableWaypoints,
                                                    followWalls = snapToWall
                                                ),
                                                cableType = cableType.ifBlank { "Не указано" },
                                                crossSection = crossSection.ifBlank { "Не указано" }
                                            )))
                                        }
                                        pendingCableStart = null
                                        pendingCableWaypoints = emptyList()
                                    }
                                }
                            } else if (selected == "Дверь" || selected == "Окно") {
                                val distances = listOf(
                                    (y * plan.height) to "Север",
                                    ((1f - y) * plan.height) to "Юг",
                                    (x * plan.width) to "Запад",
                                    ((1f - x) * plan.width) to "Восток"
                                )
                                val wall = distances.minBy { it.first }.second
                                val element = when (wall) {
                                    "Север" -> PlanElement(nextElementId(), x, 0f, selected, wall)
                                    "Юг" -> PlanElement(nextElementId(), x, 1f, selected, wall)
                                    "Запад" -> PlanElement(nextElementId(), 0f, y, selected, wall)
                                    else -> PlanElement(nextElementId(), 1f, y, selected, wall)
                                }
                                updateRoom(plan.copy(elements = plan.elements + element))
                            } else {
                                updateRoom(plan.copy(elements = plan.elements +
                                    PlanElement(nextElementId(), x, y, selected)))
                            }
                        }
                    }
                }
        ) {
            val rect = calculateRoomRect(size.width, size.height, plan.width, plan.height)
            val roomColor = Color(0xFFE6EDF3)
            val gridColor = Color(0xFF344553)
            val stepX = rect.width / (plan.width / 0.5f).coerceAtLeast(1f)
            val stepY = rect.height / (plan.height / 0.5f).coerceAtLeast(1f)
            var gx = rect.left
            while (gx <= rect.left + rect.width + 0.5f) {
                drawLine(gridColor, Offset(gx, rect.top), Offset(gx, rect.top + rect.height), 1f)
                gx += stepX
            }
            var gy = rect.top
            while (gy <= rect.top + rect.height + 0.5f) {
                drawLine(gridColor, Offset(rect.left, gy), Offset(rect.left + rect.width, gy), 1f)
                gy += stepY
            }
            drawRect(roomColor, Offset(rect.left, rect.top), Size(rect.width, rect.height),
                style = androidx.compose.ui.graphics.drawscope.Stroke(5f))

            plan.cables.forEach { cable ->
                val from = plan.elements.firstOrNull { it.id == cable.fromElementId }
                val to = plan.elements.firstOrNull { it.id == cable.toElementId }
                if (from != null && to != null) {
                    val route = listOf(RoutePoint(from.x, from.y)) +
                        cable.routePoints + RoutePoint(to.x, to.y)
                    route.zipWithNext().forEach { (a, b) ->
                        drawLine(
                            Color(0xFF36CFA1),
                            Offset(rect.left + a.x * rect.width, rect.top + a.y * rect.height),
                            Offset(rect.left + b.x * rect.width, rect.top + b.y * rect.height),
                            strokeWidth = 3.5f
                        )
                    }
                }
            }

            val pendingStart = plan.elements.firstOrNull { it.id == pendingCableStart }
            if (pendingStart != null) {
                val route = listOf(RoutePoint(pendingStart.x, pendingStart.y)) +
                    pendingCableWaypoints
                route.zipWithNext().forEach { (a, b) ->
                    drawLine(
                        Color(0xFFFFB74D),
                        Offset(rect.left + a.x * rect.width, rect.top + a.y * rect.height),
                        Offset(rect.left + b.x * rect.width, rect.top + b.y * rect.height),
                        strokeWidth = 2.5f
                    )
                }
                route.lastOrNull()?.let { last ->
                    drawCircle(Color(0xFFFFB74D), 5f,
                        Offset(rect.left + last.x * rect.width, rect.top + last.y * rect.height))
                }
            }

            plan.elements.forEach { element ->
                val px = rect.left + element.x * rect.width
                val py = rect.top + element.y * rect.height
                if (element.type == "Дверь" || element.type == "Окно") {
                    val openingColor = if (element.type == "Дверь") Color(0xFFFFB74D)
                        else Color(0xFF55C8E8)
                    val half = 17f
                    val gapColor = Color(0xFF202832)
                    when (element.wall) {
                        "Север", "Юг" -> {
                            drawLine(gapColor, Offset(px - half, py), Offset(px + half, py), 9f)
                            if (element.type == "Окно") {
                                drawLine(openingColor, Offset(px - half, py - 3f),
                                    Offset(px + half, py - 3f), 3f)
                                drawLine(openingColor, Offset(px - half, py + 3f),
                                    Offset(px + half, py + 3f), 3f)
                            } else {
                                val direction = if (element.wall == "Север") 1f else -1f
                                drawLine(openingColor, Offset(px, py),
                                    Offset(px, py + 30f * direction), 3f)
                            }
                        }
                        else -> {
                            drawLine(gapColor, Offset(px, py - half), Offset(px, py + half), 9f)
                            if (element.type == "Окно") {
                                drawLine(openingColor, Offset(px - 3f, py - half),
                                    Offset(px - 3f, py + half), 3f)
                                drawLine(openingColor, Offset(px + 3f, py - half),
                                    Offset(px + 3f, py + half), 3f)
                            } else {
                                val direction = if (element.wall == "Запад") 1f else -1f
                                drawLine(openingColor, Offset(px, py),
                                    Offset(px + 30f * direction, py), 3f)
                            }
                        }
                    }
                } else {
                    val color = when (element.type) {
                        "Розетка" -> Color(0xFF55B8E8)
                        "Выключатель" -> Color(0xFFFFC35B)
                        "Светильник" -> Color(0xFFFFE58A)
                        else -> Color(0xFF7ED6A5)
                    }
                    val radius = if (element.type == "Светильник") 10f else 8f
                    drawCircle(color, radius, Offset(px, py))
                    drawCircle(Color.White, radius, Offset(px, py),
                        style = androidx.compose.ui.graphics.drawscope.Stroke(2f))
                    if (pendingCableStart == element.id) {
                        drawCircle(Color(0xFF36CFA1), 15f, Offset(px, py),
                            style = androidx.compose.ui.graphics.drawscope.Stroke(2.5f))
                    }
                }
            }
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Ширина: ${plan.width} м", style = MaterialTheme.typography.labelSmall)
            Text("Длина: ${plan.height} м", style = MaterialTheme.typography.labelSmall)
        }

        Text("ВЕДОМОСТЬ КАБЕЛЬНЫХ ЛИНИЙ · ${plan.cables.size}",
            style = MaterialTheme.typography.titleMedium)
        val totalLength = plan.cables.sumOf { cable ->
            val from = plan.elements.firstOrNull { it.id == cable.fromElementId }
            val to = plan.elements.firstOrNull { it.id == cable.toElementId }
            if (from == null || to == null) 0.0
            else cableRouteLength(plan, cable, from, to).toDouble()
        }
        Text("Суммарная длина по нарисованным маршрутам: ${totalLength.toFloat().formatMeters()} м",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.primary)
        if (plan.cables.isEmpty()) {
            Text("Выбери режим «Кабель»: первая точка — начало, пустые места — повороты, последняя точка — конец.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        plan.cables.forEach { cable ->
            val from = plan.elements.firstOrNull { it.id == cable.fromElementId }
            val to = plan.elements.firstOrNull { it.id == cable.toElementId }
            val linkedDevice = devices.firstOrNull { it.id == cable.deviceId }
            val length = if (from != null && to != null)
                cableRouteLength(plan, cable, from, to) else 0f
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(cable.groupName, fontWeight = FontWeight.SemiBold)
                    Text(
                        "${from?.type ?: "Точка"} → ${to?.type ?: "Точка"} · ${length.formatMeters()} м",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text("${cable.cableType} · ${cable.crossSection}",
                        style = MaterialTheme.typography.labelMedium)
                    Text("Аппарат: ${linkedDevice?.let { "Q${it.id} · ${it.name}" } ?: "не назначен"}",
                        style = MaterialTheme.typography.labelSmall)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box {
                            TextButton(onClick = { menuCableId = cable.id }) {
                                Text(if (linkedDevice == null) "Назначить аппарат щита"
                                    else "Изменить аппарат")
                            }
                            DropdownMenu(
                                expanded = menuCableId == cable.id,
                                onDismissRequest = { menuCableId = null }
                            ) {
                                DropdownMenuItem(
                                    text = { Text("Не назначен") },
                                    onClick = {
                                        updateRoom(plan.copy(cables = plan.cables.map {
                                            if (it.id == cable.id) it.copy(deviceId = null) else it
                                        }))
                                        menuCableId = null
                                    }
                                )
                                devices.forEach { device ->
                                    DropdownMenuItem(
                                        text = { Text("Q${device.id} · ${device.name}") },
                                        onClick = {
                                            updateRoom(plan.copy(cables = plan.cables.map {
                                                if (it.id == cable.id) it.copy(deviceId = device.id) else it
                                            }))
                                            menuCableId = null
                                        }
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.weight(1f))
                        TextButton(onClick = {
                            updateRoom(plan.copy(cables = plan.cables.filterNot { it.id == cable.id }))
                        }) { Text("Удалить") }
                    }
                }
            }
        }

        Text("Элементы комнаты · ${plan.elements.size}",
            style = MaterialTheme.typography.titleMedium)
        plan.elements.forEach { element ->
            Card(Modifier.fillMaxWidth()) {
                Row(Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    val location = if (element.wall.isNotBlank()) " · стена ${element.wall}"
                        else " · ${(element.x * plan.width).formatMeters()} м, ${(element.y * plan.height).formatMeters()} м"
                    Column(Modifier.weight(1f)) {
                        Text(element.type, fontWeight = FontWeight.SemiBold)
                        Text(location, style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    TextButton(onClick = {
                        updateRoom(plan.copy(
                            elements = plan.elements.filterNot { it.id == element.id },
                            cables = plan.cables.filterNot {
                                it.fromElementId == element.id || it.toElementId == element.id
                            }
                        ))
                        if (pendingCableStart == element.id) {
                            pendingCableStart = null
                            pendingCableWaypoints = emptyList()
                        }
                    }) { Text("Удалить") }
                }
            }
        }
        Text("Длины рассчитаны по геометрии нарисованной линии на плане. Не учитываются вертикальные подъёмы/спуски, запас кабеля, обход препятствий и фактический способ прокладки. Марка и сечение — введённые пользователем значения; электротехническая допустимость не проверяется. Не используй ведомость как основание для покупки и монтажа без проверки специалистом.",
            color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
    }
}

private fun buildCableWaypoints(
    room: RoomPlan,
    fromElement: PlanElement,
    toElement: PlanElement,
    waypoints: List<RoutePoint>,
    followWalls: Boolean
): List<RoutePoint> {
    if (waypoints.isEmpty()) {
        val elbowA = RoutePoint(toElement.x, fromElement.y)
        val elbowB = RoutePoint(fromElement.x, toElement.y)
        val firstLength = kotlin.math.abs(toElement.x - fromElement.x) * room.width +
            kotlin.math.abs(toElement.y - fromElement.y) * room.height
        val secondLength = firstLength
        return listOf(if (firstLength <= secondLength) elbowA else elbowB)
    }
    if (!followWalls || waypoints.size < 2) return waypoints

    val w = room.width
    val h = room.height
    val perimeter = 2f * (w + h)
    val epsilon = 0.0005f

    fun isOnBoundary(p: RoutePoint): Boolean =
        kotlin.math.abs(p.x) < epsilon || kotlin.math.abs(p.x - 1f) < epsilon ||
            kotlin.math.abs(p.y) < epsilon || kotlin.math.abs(p.y - 1f) < epsilon

    fun perimeterPosition(p: RoutePoint): Float = when {
        kotlin.math.abs(p.y) < epsilon -> p.x * w
        kotlin.math.abs(p.x - 1f) < epsilon -> w + p.y * h
        kotlin.math.abs(p.y - 1f) < epsilon -> w + h + (1f - p.x) * w
        else -> 2f * w + h + (1f - p.y) * h
    }

    fun cornerPoint(position: Float): RoutePoint {
        val normalized = ((position % perimeter) + perimeter) % perimeter
        return when {
            normalized < epsilon || perimeter - normalized < epsilon -> RoutePoint(0f, 0f)
            kotlin.math.abs(normalized - w) < epsilon -> RoutePoint(1f, 0f)
            kotlin.math.abs(normalized - (w + h)) < epsilon -> RoutePoint(1f, 1f)
            else -> RoutePoint(0f, 1f)
        }
    }

    fun cornersBetween(a: RoutePoint, b: RoutePoint): List<RoutePoint> {
        if (!isOnBoundary(a) || !isOnBoundary(b)) return emptyList()
        val start = perimeterPosition(a)
        val end = perimeterPosition(b)
        val clockwise = (end - start + perimeter) % perimeter
        val counterClockwise = perimeter - clockwise
        if (clockwise <= epsilon || counterClockwise <= epsilon) return emptyList()

        val candidates = listOf(0f, w, w + h, 2f * w + h)
        return if (clockwise <= counterClockwise) {
            candidates.flatMap { base ->
                (-1..1).map { turn -> base + turn * perimeter }
            }.filter { it > start + epsilon && it < start + clockwise - epsilon }
                .sorted()
                .map(::cornerPoint)
        } else {
            candidates.flatMap { base ->
                (-1..1).map { turn -> base + turn * perimeter }
            }.filter { it < start - epsilon && it > start - counterClockwise + epsilon }
                .sortedDescending()
                .map(::cornerPoint)
        }
    }

    val expanded = mutableListOf<RoutePoint>()
    expanded.add(waypoints.first())
    waypoints.zipWithNext().forEach { (a, b) ->
        expanded.addAll(cornersBetween(a, b))
        expanded.add(b)
    }
    return expanded.distinctConsecutivePoints()
}

private fun List<RoutePoint>.distinctConsecutivePoints(): List<RoutePoint> {
    val result = mutableListOf<RoutePoint>()
    for (point in this) {
        val last = result.lastOrNull()
        if (last == null ||
            kotlin.math.abs(last.x - point.x) > 0.0005f ||
            kotlin.math.abs(last.y - point.y) > 0.0005f) {
            result.add(point)
        }
    }
    return result
}

private fun cableRouteLength(
    room: RoomPlan,
    cable: PlanCable,
    from: PlanElement,
    to: PlanElement
): Float {
    val points = listOf(RoutePoint(from.x, from.y)) +
        cable.routePoints + RoutePoint(to.x, to.y)
    return points.zipWithNext().sumOf { (a, b) ->
        val dx = (b.x - a.x) * room.width
        val dy = (b.y - a.y) * room.height
        kotlin.math.sqrt((dx * dx + dy * dy).toDouble())
    }.toFloat()
}

private fun Float.formatMeters(): String =
    String.format(java.util.Locale.US, "%.2f", this)

private fun cableJournalCsv(apartment: ApartmentPlan, devices: List<Device>): String {
    val rows = mutableListOf(
        listOf("Комната / маршрут", "Вид трассы", "Группа", "Начальная точка", "Конечная точка",
            "Тип/марка кабеля", "Сечение", "Аппарат щита", "Длина, м")
    )
    apartment.rooms.forEach { room ->
        room.cables.forEach { cable ->
            val from = room.elements.firstOrNull { it.id == cable.fromElementId }
            val to = room.elements.firstOrNull { it.id == cable.toElementId }
            val length = if (from != null && to != null)
                cableRouteLength(room, cable, from, to).formatMeters() else "0.00"
            val apparatus = devices.firstOrNull { it.id == cable.deviceId }
                ?.let { "Q${it.id} · ${it.name}" } ?: ""
            rows.add(listOf(
                room.name,
                "Внутри комнаты",
                cable.groupName,
                from?.type ?: "Точка не найдена",
                to?.type ?: "Точка не найдена",
                cable.cableType,
                cable.crossSection,
                apparatus,
                length
            ))
        }
    }
    apartment.interRoomCables.forEach { cable ->
        val fromRoom = apartment.rooms.firstOrNull { it.id == cable.fromRoomId }
        val toRoom = apartment.rooms.firstOrNull { it.id == cable.toRoomId }
        val from = fromRoom?.elements?.firstOrNull { it.id == cable.fromElementId }
        val to = toRoom?.elements?.firstOrNull { it.id == cable.toElementId }
        val apparatus = devices.firstOrNull { it.id == cable.deviceId }
            ?.let { "Q${it.id} · ${it.name}" } ?: ""
        rows.add(listOf(
            "${fromRoom?.name ?: "Комната не найдена"} → ${toRoom?.name ?: "Комната не найдена"}",
            cable.routeKind,
            cable.groupName,
            from?.type ?: "Точка не найдена",
            to?.type ?: "Точка не найдена",
            cable.cableType,
            cable.crossSection,
            apparatus,
            cable.estimatedLength.formatMeters()
        ))
    }
    fun escapeCell(value: String): String = "\"" + value.replace("\"", "\"\"") + "\""
    return "\uFEFF" + rows.joinToString("\r\n") { row ->
        row.joinToString(";") { escapeCell(it) }
    }
}



@Composable
private fun CableChoice(
    label: String,
    selectedValue: String,
    options: List<Pair<Long, String>>,
    onSelect: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    var expanded by remember { mutableStateOf(false) }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(label, style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        Box(Modifier.fillMaxWidth()) {
            OutlinedButton(
                onClick = { expanded = true },
                enabled = options.isNotEmpty(),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(selectedValue.ifBlank { "Выбрать" }, maxLines = 1)
            }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                options.forEach { option ->
                    DropdownMenuItem(
                        text = { Text(option.second) },
                        onClick = {
                            onSelect(option.first)
                            expanded = false
                        }
                    )
                }
            }
        }
    }
}



@Composable
private fun Apartment3DView(apartment: ApartmentPlan) {
    var cameraAngle by remember { mutableFloatStateOf(35f) }
    var wallHeight by remember { mutableFloatStateOf(2.7f) }
    var showWalls by remember { mutableStateOf(true) }
    val rooms = apartment.rooms

    Card(Modifier.fillMaxWidth()) {
        Column(
            Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text("3D-МОДЕЛЬ КВАРТИРЫ",
                color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.labelLarge)
            Text("Изометрический вид по размерам комнат и их координатам X/Y.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Canvas(Modifier.fillMaxWidth().height(330.dp)) {
                if (rooms.isNotEmpty()) {
                    val angle = cameraAngle * (Math.PI.toFloat() / 180f)
                    val cosA = kotlin.math.cos(angle)
                    val sinA = kotlin.math.sin(angle)
                    val centerWorldX = rooms.minOf { it.positionX } +
                        (rooms.maxOf { it.positionX + it.width } - rooms.minOf { it.positionX }) / 2f
                    val centerWorldY = rooms.minOf { it.positionY } +
                        (rooms.maxOf { it.positionY + it.height } - rooms.minOf { it.positionY }) / 2f

                    fun rawPoint(x: Float, y: Float, z: Float): Offset {
                        val dx = x - centerWorldX
                        val dy = y - centerWorldY
                        val rx = dx * cosA - dy * sinA
                        val ry = dx * sinA + dy * cosA
                        return Offset((rx - ry) * 0.866f, (rx + ry) * 0.5f - z * 0.95f)
                    }

                    val bounds = buildList {
                        rooms.forEach { room ->
                            val x0 = room.positionX
                            val y0 = room.positionY
                            val x1 = x0 + room.width
                            val y1 = y0 + room.height
                            listOf(
                                Offset(x0, y0), Offset(x1, y0),
                                Offset(x1, y1), Offset(x0, y1)
                            ).forEach { corner ->
                                add(rawPoint(corner.x, corner.y, 0f))
                                add(rawPoint(corner.x, corner.y, wallHeight))
                            }
                        }
                    }
                    val minX = bounds.minOf { it.x }
                    val maxX = bounds.maxOf { it.x }
                    val minY = bounds.minOf { it.y }
                    val maxY = bounds.maxOf { it.y }
                    val spanX = (maxX - minX).coerceAtLeast(1f)
                    val spanY = (maxY - minY).coerceAtLeast(1f)
                    val margin = 26f
                    val scale = minOf(
                        (size.width - margin * 2f).coerceAtLeast(1f) / spanX,
                        (size.height - margin * 2f).coerceAtLeast(1f) / spanY
                    )
                    val shiftX = (size.width - spanX * scale) / 2f - minX * scale
                    val shiftY = (size.height - spanY * scale) / 2f - minY * scale

                    fun project(x: Float, y: Float, z: Float = 0f): Offset {
                        val p = rawPoint(x, y, z)
                        return Offset(p.x * scale + shiftX, p.y * scale + shiftY)
                    }

                    rooms.forEach { room ->
                        val x0 = room.positionX
                        val y0 = room.positionY
                        val x1 = x0 + room.width
                        val y1 = y0 + room.height
                        val corners = listOf(
                            project(x0, y0), project(x1, y0),
                            project(x1, y1), project(x0, y1)
                        )
                        val floor = Path().apply {
                            moveTo(corners[0].x, corners[0].y)
                            corners.drop(1).forEach { lineTo(it.x, it.y) }
                            close()
                        }
                        drawPath(floor, Color(0xFF29485F))
                        drawPath(
                            floor,
                            Color(0xFF8CB5D0),
                            style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.5f)
                        )
                    }

                    if (showWalls) {
                        rooms.forEach { room ->
                            val x0 = room.positionX
                            val y0 = room.positionY
                            val x1 = x0 + room.width
                            val y1 = y0 + room.height
                            val corners = listOf(
                                Offset(x0, y0), Offset(x1, y0),
                                Offset(x1, y1), Offset(x0, y1)
                            )
                            for (i in 0 until 4) {
                                val a = corners[i]
                                val b = corners[(i + 1) % 4]
                                val af = project(a.x, a.y)
                                val bf = project(b.x, b.y)
                                val at = project(a.x, a.y, wallHeight)
                                val bt = project(b.x, b.y, wallHeight)
                                val wall = Path().apply {
                                    moveTo(af.x, af.y)
                                    lineTo(bf.x, bf.y)
                                    lineTo(bt.x, bt.y)
                                    lineTo(at.x, at.y)
                                    close()
                                }
                                drawPath(wall, Color(0xFF64849B).copy(alpha = 0.72f))
                                drawPath(
                                    wall,
                                    Color(0xFFA8C5D8).copy(alpha = 0.85f),
                                    style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.2f)
                                )
                            }
                        }
                    }

                    rooms.forEach { room ->
                        room.cables.forEach { cable ->
                            val from = room.elements.firstOrNull { it.id == cable.fromElementId }
                            val to = room.elements.firstOrNull { it.id == cable.toElementId }
                            if (from != null && to != null) {
                                val route = listOf(RoutePoint(from.x, from.y)) +
                                    cable.routePoints + RoutePoint(to.x, to.y)
                                route.zipWithNext().forEach { (a, b) ->
                                    drawLine(
                                        color = Color(0xFF55B9F0),
                                        start = project(room.positionX + a.x * room.width,
                                            room.positionY + a.y * room.height, 0.12f),
                                        end = project(room.positionX + b.x * room.width,
                                            room.positionY + b.y * room.height, 0.12f),
                                        strokeWidth = 3.2f
                                    )
                                }
                            }
                        }
                    }

                    apartment.interRoomCables.forEach { cable ->
                        val fromRoom = rooms.firstOrNull { it.id == cable.fromRoomId }
                        val toRoom = rooms.firstOrNull { it.id == cable.toRoomId }
                        val from = fromRoom?.elements?.firstOrNull { it.id == cable.fromElementId }
                        val to = toRoom?.elements?.firstOrNull { it.id == cable.toElementId }
                        if (fromRoom != null && toRoom != null && from != null && to != null) {
                            val sx = fromRoom.positionX + from.x * fromRoom.width
                            val sy = fromRoom.positionY + from.y * fromRoom.height
                            val ex = toRoom.positionX + to.x * toRoom.width
                            val ey = toRoom.positionY + to.y * toRoom.height
                            val color = if (cable.routeKind.contains("Стояк", ignoreCase = true))
                                Color(0xFFFFB35C) else Color(0xFF66D7A5)
                            if (cable.routeKind.contains("Стояк", ignoreCase = true)) {
                                val z = wallHeight * 0.85f
                                val startFloor = project(sx, sy, 0.12f)
                                val startTop = project(sx, sy, z)
                                val endTop = project(ex, ey, z)
                                val endFloor = project(ex, ey, 0.12f)
                                drawLine(color, startFloor, startTop, 4f)
                                drawLine(color, startTop, endTop, 4f)
                                drawLine(color, endTop, endFloor, 4f)
                            } else {
                                val elbowX = ex
                                val elbowY = sy
                                val p1 = project(sx, sy, 0.16f)
                                val p2 = project(elbowX, elbowY, 0.16f)
                                val p3 = project(ex, ey, 0.16f)
                                drawLine(color, p1, p2, 3.6f)
                                drawLine(color, p2, p3, 3.6f)
                            }
                        }
                    }

                    rooms.forEach { room ->
                        room.elements.forEach { element ->
                            val wx = room.positionX + element.x * room.width
                            val wy = room.positionY + element.y * room.height
                            val point = project(wx, wy, 0.2f)
                            val color = when (element.type) {
                                "Розетка" -> Color(0xFF52C7F4)
                                "Выключатель" -> Color(0xFFFFC45B)
                                "Светильник" -> Color(0xFFFFE58A)
                                "Дверь" -> Color(0xFFFFA65B)
                                "Окно" -> Color(0xFF72D7F2)
                                else -> Color(0xFF9CE2B8)
                            }
                            if (element.type == "Дверь" || element.type == "Окно") {
                                drawLine(color, point + Offset(-7f, 0f), point + Offset(7f, 0f), 5f)
                            } else {
                                drawCircle(color, 6f, point)
                                drawCircle(
                                    Color.White,
                                    6f,
                                    point,
                                    style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.2f)
                                )
                            }
                        }
                        val labelPoint = project(
                            room.positionX + room.width / 2f,
                            room.positionY + room.height / 2f,
                            0.28f
                        )
                        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                            color = android.graphics.Color.WHITE
                            textSize = 13f
                            typeface = android.graphics.Typeface.create(
                                android.graphics.Typeface.DEFAULT,
                                android.graphics.Typeface.BOLD
                            )
                            textAlign = android.graphics.Paint.Align.CENTER
                        }
                        drawContext.canvas.nativeCanvas.drawText(
                            room.name.take(16),
                            labelPoint.x,
                            labelPoint.y,
                            paint
                        )
                    }
                }
            }

            Text("Поворот камеры · ${cameraAngle.roundToInt()}°")
            Slider(
                value = cameraAngle,
                onValueChange = { cameraAngle = it },
                valueRange = 0f..360f
            )
            Text("Условная высота стен · ${wallHeight} м")
            Slider(
                value = wallHeight,
                onValueChange = { wallHeight = it },
                valueRange = 2.2f..3.5f
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = showWalls, onCheckedChange = { showWalls = it })
                Text("Показывать стены")
            }
            Text("Синие — линии внутри комнат, зелёные — межкомнатные, оранжевые — стояки. Высота стен задаётся только для визуализации; конструкция, толщина стен и проёмы пока условные.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun ApartmentOverview(apartment: ApartmentPlan) {
    val rooms = apartment.rooms
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("ОБЩИЙ ПЛАН КВАРТИРЫ", color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.labelLarge)
            Canvas(Modifier.fillMaxWidth().height(250.dp)) {
                if (rooms.isNotEmpty()) {
                    val minX = rooms.minOf { it.positionX }
                    val minY = rooms.minOf { it.positionY }
                    val maxX = rooms.maxOf { it.positionX + it.width }
                    val maxY = rooms.maxOf { it.positionY + it.height }
                    val spanX = (maxX - minX).coerceAtLeast(1f)
                    val spanY = (maxY - minY).coerceAtLeast(1f)
                    val margin = 30f
                    val scale = minOf(
                        (size.width - margin * 2f).coerceAtLeast(1f) / spanX,
                        (size.height - margin * 2f).coerceAtLeast(1f) / spanY
                    )
                    val usedWidth = spanX * scale
                    val usedHeight = spanY * scale
                    val originX = (size.width - usedWidth) / 2f - minX * scale
                    val originY = (size.height - usedHeight) / 2f - minY * scale

                    fun screenPosition(room: RoomPlan, x: Float, y: Float): Offset =
                        Offset(
                            originX + (room.positionX + x * room.width) * scale,
                            originY + (room.positionY + y * room.height) * scale
                        )
                    fun screenPoint(room: RoomPlan, element: PlanElement): Offset =
                        screenPosition(room, element.x, element.y)

                    apartment.interRoomCables.forEach { cable ->
                        val startRoom = rooms.firstOrNull { it.id == cable.fromRoomId }
                        val endRoom = rooms.firstOrNull { it.id == cable.toRoomId }
                        val startElement = startRoom?.elements?.firstOrNull { it.id == cable.fromElementId }
                        val endElement = endRoom?.elements?.firstOrNull { it.id == cable.toElementId }
                        if (startRoom != null && endRoom != null &&
                            startElement != null && endElement != null) {
                            val start = screenPoint(startRoom, startElement)
                            val end = screenPoint(endRoom, endElement)
                            val elbow = Offset(end.x, start.y)
                            drawLine(
                                color = Color(0xFF57D6A4),
                                start = start,
                                end = elbow,
                                strokeWidth = 4f
                            )
                            drawLine(
                                color = Color(0xFF57D6A4),
                                start = elbow,
                                end = end,
                                strokeWidth = 4f
                            )
                        }
                    }

                    rooms.forEach { room ->
                        val left = originX + room.positionX * scale
                        val top = originY + room.positionY * scale
                        val roomWidthPx = room.width * scale
                        val roomHeightPx = room.height * scale
                        drawRect(
                            color = Color(0xFF20394C),
                            topLeft = Offset(left, top),
                            size = Size(roomWidthPx, roomHeightPx)
                        )
                        room.cables.forEach { cable ->
                            val from = room.elements.firstOrNull { it.id == cable.fromElementId }
                            val to = room.elements.firstOrNull { it.id == cable.toElementId }
                            if (from != null && to != null) {
                                val route = listOf(RoutePoint(from.x, from.y)) +
                                    cable.routePoints + RoutePoint(to.x, to.y)
                                route.zipWithNext().forEach { (a, b) ->
                                    drawLine(
                                        color = Color(0xFF5CA8E8),
                                        start = screenPosition(room, a.x, a.y),
                                        end = screenPosition(room, b.x, b.y),
                                        strokeWidth = 2.5f
                                    )
                                }
                            }
                        }
                        drawRect(
                            color = Color(0xFF78BFE8),
                            topLeft = Offset(left, top),
                            size = Size(roomWidthPx, roomHeightPx),
                            style = androidx.compose.ui.graphics.drawscope.Stroke(width = 3f)
                        )
                        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                            color = android.graphics.Color.WHITE
                            textSize = 15f
                            typeface = android.graphics.Typeface.create(
                                android.graphics.Typeface.DEFAULT,
                                android.graphics.Typeface.BOLD
                            )
                        }
                        drawContext.canvas.nativeCanvas.drawText(
                            room.name.take(18),
                            left + 6f,
                            top + 18f.coerceAtMost(roomHeightPx - 3f).coerceAtLeast(12f),
                            paint
                        )
                        room.elements.forEach { element ->
                            val point = screenPoint(room, element)
                            drawCircle(
                                color = when (element.type) {
                                    "Розетка" -> Color(0xFF65C8F0)
                                    "Выключатель" -> Color(0xFFFFC45B)
                                    "Светильник" -> Color(0xFFFFE58A)
                                    else -> Color(0xFFB4E6C7)
                                },
                                radius = 4.5f,
                                center = point
                            )
                            drawCircle(
                                color = Color.White,
                                radius = 4.5f,
                                center = point,
                                style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.2f)
                            )
                        }
                    }
                }
            }
            Text("Синие линии — кабели внутри комнат, зелёные — связи между комнатами. Координаты X/Y задаются в настройках каждой комнаты. Схема условная, не является исполнительным чертежом трасс.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            rooms.forEach { room ->
                Text("\${room.name}: X=\${room.positionX} м, Y=\${room.positionY} м · \${room.width} × \${room.height} м",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}


private data class CableCircuit(
    val id: String,
    val deviceId: Long?,
    val groupName: String,
    val endpoints: String,
    val cableSpec: String,
    val lengthLabel: String,
    val routeKind: String
)

private fun buildCableCircuits(apartment: ApartmentPlan): List<CableCircuit> = buildList {
    apartment.rooms.forEach { room ->
        room.cables.forEach { cable ->
            val from = room.elements.firstOrNull { it.id == cable.fromElementId }
            val to = room.elements.firstOrNull { it.id == cable.toElementId }
            val length = if (from != null && to != null) {
                cableRouteLength(room, cable, from, to).formatMeters() + " м"
            } else {
                "не рассчитано"
            }
            add(CableCircuit(
                id = "room-${room.id}-${cable.id}",
                deviceId = cable.deviceId,
                groupName = cable.groupName,
                endpoints = "${room.name}: ${from?.type ?: "точка?"} → ${to?.type ?: "точка?"}",
                cableSpec = "${cable.cableType} · ${cable.crossSection}",
                lengthLabel = length,
                routeKind = "Внутри комнаты"
            ))
        }
    }
    apartment.interRoomCables.forEach { cable ->
        val fromRoom = apartment.rooms.firstOrNull { it.id == cable.fromRoomId }
        val toRoom = apartment.rooms.firstOrNull { it.id == cable.toRoomId }
        val from = fromRoom?.elements?.firstOrNull { it.id == cable.fromElementId }
        val to = toRoom?.elements?.firstOrNull { it.id == cable.toElementId }
        add(CableCircuit(
            id = "inter-${cable.id}",
            deviceId = cable.deviceId,
            groupName = cable.groupName,
            endpoints = "${fromRoom?.name ?: "комната?"}: ${from?.type ?: "точка?"} → ${toRoom?.name ?: "комната?"}: ${to?.type ?: "точка?"}",
            cableSpec = "${cable.cableType} · ${cable.crossSection}",
            lengthLabel = "${cable.estimatedLength.formatMeters()} м · вручную",
            routeKind = cable.routeKind
        ))
    }
}

@Composable
private fun CableCircuitDetails(circuit: CableCircuit) {
    Column(
        Modifier.fillMaxWidth().padding(vertical = 5.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(circuit.groupName, fontWeight = FontWeight.SemiBold)
        Text(circuit.endpoints, style = MaterialTheme.typography.bodySmall)
        Text("${circuit.cableSpec} · ${circuit.lengthLabel}",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(circuit.routeKind, style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun OneLineDiagram(devices: List<Device>, apartment: ApartmentPlan) {
    val orderedDevices = devices.sortedWith(compareBy<Device> { it.row }.thenBy { it.start })
    val circuits = buildCableCircuits(apartment)
    val mainDevice = orderedDevices.firstOrNull {
        "${it.name} ${it.line} ${it.type}".contains("ввод", ignoreCase = true)
    }
    val mainCircuits = circuits.filter { mainDevice != null && it.deviceId == mainDevice.id }
    val branchDevices = orderedDevices.filter { it.id != mainDevice?.id }
    val knownDeviceIds = orderedDevices.map { it.id }.toSet()
    val unassigned = circuits.filter { it.deviceId == null || it.deviceId !in knownDeviceIds }
    val assignedCount = circuits.size - unassigned.size

    Card(Modifier.fillMaxWidth()) {
        Column(
            Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text("ОДНОЛИНЕЙНАЯ СХЕМА ЩИТА",
                color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.labelLarge)
            Text("Линий: ${circuits.size} · назначено аппаратам: $assignedCount · без назначения: ${unassigned.size}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)

            if (mainDevice != null) {
                Card(
                    Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text("ВВОД · Q${mainDevice.id}", color = MaterialTheme.colorScheme.primary,
                            style = MaterialTheme.typography.labelMedium)
                        Text(mainDevice.name, fontWeight = FontWeight.Bold)
                        Text("${mainDevice.type} · ${mainDevice.current} А · ${mainDevice.poles}P",
                            style = MaterialTheme.typography.bodySmall)
                        Text("${mainDevice.manufacturer} · ${mainDevice.model}",
                            style = MaterialTheme.typography.labelSmall)
                    }
                }
                Canvas(Modifier.fillMaxWidth().height(22.dp)) {
                    drawLine(
                        color = Color(0xFF75BFEA),
                        start = Offset(size.width / 2f, 0f),
                        end = Offset(size.width / 2f, size.height),
                        strokeWidth = 3f
                    )
                }
                if (mainCircuits.isNotEmpty()) {
                    Text("Линии, назначенные вводному аппарату",
                        style = MaterialTheme.typography.labelMedium)
                    mainCircuits.forEach { circuit -> CableCircuitDetails(circuit) }
                }
            } else {
                Text("Вводной аппарат не распознан. Назови его «Вводной автомат» или укажи слово «Ввод» в поле линии на вкладке «Щит».",
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall)
            }

            branchDevices.forEach { device ->
                val branchCircuits = circuits.filter { it.deviceId == device.id }
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Canvas(Modifier.width(34.dp).height(92.dp)) {
                        val branchY = size.height / 2f
                        drawLine(
                            color = Color(0xFF75BFEA),
                            start = Offset(4f, 0f),
                            end = Offset(4f, size.height),
                            strokeWidth = 3f
                        )
                        drawLine(
                            color = Color(0xFF75BFEA),
                            start = Offset(4f, branchY),
                            end = Offset(size.width, branchY),
                            strokeWidth = 3f
                        )
                        drawCircle(
                            color = Color(0xFF75BFEA),
                            radius = 4f,
                            center = Offset(4f, branchY)
                        )
                    }
                    Card(Modifier.weight(1f)) {
                        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text("Q${device.id} · ${device.type}", color = MaterialTheme.colorScheme.primary,
                                style = MaterialTheme.typography.labelMedium)
                            Text(device.name, fontWeight = FontWeight.SemiBold)
                            Text("${device.current} А · ${device.poles}P · ${device.diffType.ifBlank { "тип не указан" }}",
                                style = MaterialTheme.typography.bodySmall)
                            if (branchCircuits.isEmpty()) {
                                Text("Отходящие линии не назначены",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            } else {
                                Divider()
                                branchCircuits.forEach { circuit ->
                                    CableCircuitDetails(circuit)
                                }
                            }
                        }
                    }
                }
            }

            if (unassigned.isNotEmpty()) {
                Divider()
                Text("ЛИНИИ БЕЗ НАЗНАЧЕННОГО АППАРАТА",
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.labelMedium)
                unassigned.forEach { circuit ->
                    CableCircuitDetails(circuit)
                }
            }
            if (circuits.isEmpty()) {
                Text("Добавь кабельные линии на вкладке «План», затем назначь им аппараты. Здесь они появятся в виде ветвей.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text("Схема строится по назначению линий в проекте. Она не моделирует электрические контакты, шины N/PE/PEN, фазировку, селективность и не проверяет соответствие соединений нормам.",
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun SchemePage(
    modifier: Modifier,
    devices: List<Device>,
    apartment: ApartmentPlan,
    onChange: (ApartmentPlan) -> Unit,
    onExportCableJournal: () -> Unit,
    nextCableId: () -> Long
) {
    var fromRoomId by remember(apartment.rooms) {
        mutableLongStateOf(apartment.rooms.firstOrNull()?.id ?: -1L)
    }
    val fromRoom = apartment.rooms.firstOrNull { it.id == fromRoomId }
    var toRoomId by remember(apartment.rooms, fromRoomId) {
        mutableLongStateOf(apartment.rooms.firstOrNull { it.id != fromRoomId }?.id ?: -1L)
    }
    val toRoom = apartment.rooms.firstOrNull { it.id == toRoomId }
    var fromElementId by remember(fromRoom?.id, fromRoom?.elements) {
        mutableLongStateOf(fromRoom?.elements?.firstOrNull()?.id ?: -1L)
    }
    var toElementId by remember(toRoom?.id, toRoom?.elements) {
        mutableLongStateOf(toRoom?.elements?.firstOrNull()?.id ?: -1L)
    }
    var interGroupName by remember { mutableStateOf("Межкомнатная линия 1") }
    var interLengthText by remember { mutableStateOf("") }
    var interCableType by remember { mutableStateOf("ВВГнг(А)-LS") }
    var interCrossSection by remember { mutableStateOf("3×2.5 мм²") }
    var interRouteKind by remember { mutableStateOf("Межкомнатная трасса") }
    var menuInterCableId by remember { mutableStateOf<Long?>(null) }
    val cableRows = apartment.rooms.flatMap { room -> room.cables.map { room to it } }
    fun rowLength(room: RoomPlan, cable: PlanCable): Float {
        val from = room.elements.firstOrNull { it.id == cable.fromElementId }
        val to = room.elements.firstOrNull { it.id == cable.toElementId }
        return if (from != null && to != null) cableRouteLength(room, cable, from, to) else 0f
    }
    val localCableLength = cableRows.sumOf { (room, cable) -> rowLength(room, cable).toDouble() }
    val interRoomCableLength = apartment.interRoomCables.sumOf { it.estimatedLength.toDouble() }
    val totalCableLength = localCableLength + interRoomCableLength
    val totalCableCount = cableRows.size + apartment.interRoomCables.size

    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Apartment3DView(apartment)
        ApartmentOverview(apartment)
        OneLineDiagram(devices, apartment)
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


        Divider()
        Text("СОЕДИНЕНИЯ МЕЖДУ КОМНАТАМИ И СТОЯКИ",
            color = MaterialTheme.colorScheme.primary,
            style = MaterialTheme.typography.labelLarge)
        Text("Выбери точки в разных комнатах и укажи длину трассы вручную по замеру или проекту.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CableChoice(
                label = "Откуда · комната",
                selectedValue = fromRoom?.name ?: "Нет комнаты",
                options = apartment.rooms.map { it.id to it.name },
                onSelect = { fromRoomId = it },
                modifier = Modifier.weight(1f)
            )
            CableChoice(
                label = "Куда · комната",
                selectedValue = toRoom?.name ?: "Выбрать комнату",
                options = apartment.rooms.filter { it.id != fromRoomId }.map { it.id to it.name },
                onSelect = { toRoomId = it },
                modifier = Modifier.weight(1f)
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CableChoice(
                label = "Начальная точка",
                selectedValue = fromRoom?.elements?.firstOrNull { it.id == fromElementId }?.type ?: "Нет точек",
                options = fromRoom?.elements?.mapIndexed { index, element ->
                    element.id to "${index + 1}. ${element.type}"
                }.orEmpty(),
                onSelect = { fromElementId = it },
                modifier = Modifier.weight(1f)
            )
            CableChoice(
                label = "Конечная точка",
                selectedValue = toRoom?.elements?.firstOrNull { it.id == toElementId }?.type ?: "Нет точек",
                options = toRoom?.elements?.mapIndexed { index, element ->
                    element.id to "${index + 1}. ${element.type}"
                }.orEmpty(),
                onSelect = { toElementId = it },
                modifier = Modifier.weight(1f)
            )
        }
        OutlinedTextField(
            value = interGroupName,
            onValueChange = { interGroupName = it.take(50) },
            label = { Text("Название линии / группы") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = interLengthText,
                onValueChange = { interLengthText = it.filter { ch -> ch.isDigit() || ch == '.' || ch == ',' } },
                label = { Text("Длина трассы, м") },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            OutlinedTextField(
                value = interCrossSection,
                onValueChange = { interCrossSection = it.take(24) },
                label = { Text("Сечение") },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
        }
        OutlinedTextField(
            value = interCableType,
            onValueChange = { interCableType = it.take(40) },
            label = { Text("Тип / марка кабеля") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = interRouteKind == "Межкомнатная трасса",
                onClick = { interRouteKind = "Межкомнатная трасса" },
                label = { Text("Межкомнатная") }
            )
            FilterChip(
                selected = interRouteKind == "Стояк / вертикальный участок",
                onClick = { interRouteKind = "Стояк / вертикальный участок" },
                label = { Text("Стояк / вертикаль") }
            )
        }
        val enteredLength = interLengthText.replace(',', '.').toFloatOrNull()
        val selectedFrom = fromRoom?.elements?.firstOrNull { it.id == fromElementId }
        val selectedTo = toRoom?.elements?.firstOrNull { it.id == toElementId }
        val canAddInterRoomCable = fromRoom != null && toRoom != null &&
            fromRoom.id != toRoom.id && selectedFrom != null && selectedTo != null &&
            enteredLength != null && enteredLength.isFinite() && enteredLength > 0f &&
            enteredLength <= 10000f && interGroupName.isNotBlank() &&
            interCableType.isNotBlank() && interCrossSection.isNotBlank()
        Button(
            onClick = {
                val length = enteredLength ?: 0f
                onChange(apartment.copy(interRoomCables = apartment.interRoomCables + ApartmentCable(
                    id = nextCableId(),
                    fromRoomId = fromRoom!!.id,
                    fromElementId = selectedFrom!!.id,
                    toRoomId = toRoom!!.id,
                    toElementId = selectedTo!!.id,
                    groupName = interGroupName.trim(),
                    estimatedLength = length,
                    routeKind = interRouteKind,
                    cableType = interCableType.trim(),
                    crossSection = interCrossSection.trim()
                )))
                interGroupName = "Межкомнатная линия ${apartment.interRoomCables.size + 2}"
                interLengthText = ""
            },
            enabled = canAddInterRoomCable,
            modifier = Modifier.fillMaxWidth()
        ) { Text("+ Добавить межкомнатное соединение") }
        if (apartment.rooms.size < 2) {
            Text("Сначала создай минимум две комнаты на вкладке «План».",
                style = MaterialTheme.typography.bodySmall)
        } else if (fromRoom?.elements.isNullOrEmpty() || toRoom?.elements.isNullOrEmpty()) {
            Text("Добавь электрические точки в обе выбранные комнаты.",
                style = MaterialTheme.typography.bodySmall)
        }
        apartment.interRoomCables.forEach { cable ->
            val startRoom = apartment.rooms.firstOrNull { it.id == cable.fromRoomId }
            val endRoom = apartment.rooms.firstOrNull { it.id == cable.toRoomId }
            val startPoint = startRoom?.elements?.firstOrNull { it.id == cable.fromElementId }
            val endPoint = endRoom?.elements?.firstOrNull { it.id == cable.toElementId }
            val linkedDevice = devices.firstOrNull { it.id == cable.deviceId }
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(cable.groupName, fontWeight = FontWeight.SemiBold)
                    Text("${startRoom?.name ?: "Комната?"} · ${startPoint?.type ?: "Точка?"} → ${endRoom?.name ?: "Комната?"} · ${endPoint?.type ?: "Точка?"}",
                        style = MaterialTheme.typography.bodySmall)
                    Text("${cable.routeKind} · ${cable.estimatedLength.formatMeters()} м (введено вручную)",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary)
                    Text("${cable.cableType} · ${cable.crossSection}",
                        style = MaterialTheme.typography.labelMedium)
                    Text("Аппарат: ${linkedDevice?.let { "Q${it.id} · ${it.name}" } ?: "не назначен"}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box {
                            TextButton(onClick = { menuInterCableId = cable.id }) {
                                Text(if (linkedDevice == null) "Назначить аппарат" else "Изменить аппарат")
                            }
                            DropdownMenu(
                                expanded = menuInterCableId == cable.id,
                                onDismissRequest = { menuInterCableId = null }
                            ) {
                                DropdownMenuItem(
                                    text = { Text("Не назначен") },
                                    onClick = {
                                        onChange(apartment.copy(interRoomCables = apartment.interRoomCables.map {
                                            if (it.id == cable.id) it.copy(deviceId = null) else it
                                        }))
                                        menuInterCableId = null
                                    }
                                )
                                devices.forEach { device ->
                                    DropdownMenuItem(
                                        text = { Text("Q${device.id} · ${device.name}") },
                                        onClick = {
                                            onChange(apartment.copy(interRoomCables = apartment.interRoomCables.map {
                                                if (it.id == cable.id) it.copy(deviceId = device.id) else it
                                            }))
                                            menuInterCableId = null
                                        }
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.weight(1f))
                        TextButton(onClick = {
                            onChange(apartment.copy(interRoomCables = apartment.interRoomCables.filterNot {
                                it.id == cable.id
                            }))
                        }) { Text("Удалить") }
                    }
                }
            }
        }

        Divider()
        Text("КАБЕЛЬНЫЙ ЖУРНАЛ ПО КВАРТИРЕ", color = MaterialTheme.colorScheme.primary,
            style = MaterialTheme.typography.labelLarge)
        Text("Линий: ${totalCableCount} · Указанная / расчётная длина: ${totalCableLength.toFloat().formatMeters()} м",
            style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Button(
            onClick = onExportCableJournal,
            enabled = totalCableCount > 0,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Экспорт кабельного журнала в CSV")
        }
        Text("CSV открывается в Excel и других табличных редакторах. В файл входят комнаты, группы, точки, тип и сечение кабеля, аппарат щита и оценочная длина.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)

        if (cableRows.isEmpty() && apartment.interRoomCables.isEmpty()) {
            Text("Кабельных линий пока нет. Добавь их на вкладке «План» или создай межкомнатное соединение выше.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            apartment.rooms.filter { it.cables.isNotEmpty() }.forEach { room ->
                Text("${room.name} · ${room.cables.size} линий",
                    style = MaterialTheme.typography.titleMedium)
                room.cables.forEach { cable ->
                    val from = room.elements.firstOrNull { it.id == cable.fromElementId }
                    val to = room.elements.firstOrNull { it.id == cable.toElementId }
                    val linkedDevice = devices.firstOrNull { it.id == cable.deviceId }
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(cable.groupName, fontWeight = FontWeight.SemiBold)
                            Text("${from?.type ?: "Точка не найдена"} → ${to?.type ?: "Точка не найдена"} · ${rowLength(room, cable).formatMeters()} м",
                                style = MaterialTheme.typography.bodySmall)
                            Text("${cable.cableType} · ${cable.crossSection}",
                                style = MaterialTheme.typography.labelMedium)
                            Text("Аппарат: ${linkedDevice?.let { "Q${it.id} · ${it.name}" } ?: "не назначен"}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }

            Text("СВОДКА ПО ТИПУ И СЕЧЕНИЮ", color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.labelLarge)
            cableRows.groupBy { (_, cable) -> "${cable.cableType} · ${cable.crossSection}" }
                .toSortedMap()
                .forEach { (description, entries) ->
                    val groupLength = entries.sumOf { (room, cable) -> rowLength(room, cable).toDouble() }
                    Text("$description — ${entries.size} линий · ${groupLength.toFloat().formatMeters()} м",
                        style = MaterialTheme.typography.bodyMedium)
                }

            if (apartment.interRoomCables.isNotEmpty()) {
                Text("МЕЖКОМНАТНЫЕ СОЕДИНЕНИЯ · ${apartment.interRoomCables.size}",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary)
                apartment.interRoomCables.forEach { cable ->
                    val startRoom = apartment.rooms.firstOrNull { it.id == cable.fromRoomId }
                    val endRoom = apartment.rooms.firstOrNull { it.id == cable.toRoomId }
                    val startPoint = startRoom?.elements?.firstOrNull { it.id == cable.fromElementId }
                    val endPoint = endRoom?.elements?.firstOrNull { it.id == cable.toElementId }
                    val linkedDevice = devices.firstOrNull { it.id == cable.deviceId }
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(cable.groupName, fontWeight = FontWeight.SemiBold)
                            Text("${startRoom?.name ?: "Комната?"} · ${startPoint?.type ?: "Точка?"} → ${endRoom?.name ?: "Комната?"} · ${endPoint?.type ?: "Точка?"}",
                                style = MaterialTheme.typography.bodySmall)
                            Text("${cable.routeKind} · ${cable.estimatedLength.formatMeters()} м · длина задана вручную",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary)
                            Text("${cable.cableType} · ${cable.crossSection}",
                                style = MaterialTheme.typography.labelMedium)
                            Text("Аппарат: ${linkedDevice?.let { "Q${it.id} · ${it.name}" } ?: "не назначен"}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                Text("Межкомнатные линии по типу и сечению",
                    color = MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.labelLarge)
                apartment.interRoomCables.groupBy { "${it.cableType} · ${it.crossSection}" }
                    .toSortedMap()
                    .forEach { (description, entries) ->
                        val groupLength = entries.sumOf { it.estimatedLength.toDouble() }
                        Text("$description — ${entries.size} линий · ${groupLength.toFloat().formatMeters()} м",
                            style = MaterialTheme.typography.bodyMedium)
                    }
            }
        }

        Text("Это ведомости проекта, а не проверенная однолинейная схема. Внутри комнат длина считается по нарисованному пути; межкомнатные трассы и стояки имеют вручную заданную длину и не рисуются на общем плане. Не учитываются запас и реальные условия прокладки. Сечение и марка не проверяются на допустимый ток, падение напряжения или защиту. Перед покупкой и монтажом требуется инженерная проверка.",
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
