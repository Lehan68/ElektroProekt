package ru.elektroproekt.app

import android.content.Context
import android.content.Intent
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
private const val KEY_BUS_N = "bus_n"
private const val KEY_BUS_PE = "bus_pe"
private const val KEY_BUS_PEN = "bus_pen"
private const val KEY_PANEL_CONNECTIONS = "panel_connections"
private const val KEY_PROJECT_LIBRARY = "project_library_v1"
private const val KEY_ACTIVE_PROJECT_ID = "active_project_id"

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
    val start: Int,
    val terminalLabelsTop: List<String> = emptyList(),
    val terminalLabelsBottom: List<String> = emptyList(),
    val series: String = "",
    val article: String = "",
    val ratedVoltage: String = "",
    val widthMm: Float = 0f,
    val heightMm: Float = 0f,
    val depthMm: Float = 0f,
    val dimensionNote: String = "",
    val sourceName: String = "",
    val sourceUrl: String = "",
    val catalogVerified: Boolean = false
)

private data class PlanElement(
    val id: Long,
    val x: Float,
    val y: Float,
    val type: String,
    val wall: String = "",
    val openingWidthM: Float = 0.84f,
    val openingHeightM: Float = 2.05f,
    val sillHeightM: Float = 0f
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

private data class BusConfiguration(
    val showN: Boolean = false,
    val showPe: Boolean = false,
    val showPen: Boolean = false
)

private data class PanelConnection(
    val id: Long,
    val fromDeviceId: Long,
    val fromSide: String = "Низ",
    val fromTerminal: Int = 1,
    val toKind: String = "Шина",
    val toDeviceId: Long = 0L,
    val toSide: String = "Верх",
    val toTerminal: Int = 1,
    val busbar: String = "N",
    val conductor: String = "L",
    val crossSection: String = "2.5 мм²",
    val label: String = ""
)

private data class ImportedProject(
    val devices: List<Device>,
    val apartment: ApartmentPlan,
    val busConfiguration: BusConfiguration = BusConfiguration(),
    val panelConnections: List<PanelConnection> = emptyList()
)

private data class SavedProject(
    val id: String,
    val name: String,
    val data: ImportedProject,
    val archived: Boolean = false,
    val createdAtMillis: Long = System.currentTimeMillis(),
    val updatedAtMillis: Long = System.currentTimeMillis()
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
            put("openingWidthM", element.openingWidthM)
            put("openingHeightM", element.openingHeightM)
            put("sillHeightM", element.sillHeightM)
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
                val elementType = item.optString("type", "Розетка")
                add(PlanElement(
                    id = item.optLong("id", i.toLong() + 1).coerceAtLeast(1L),
                    x = item.optDouble("x", 0.5).toFloat().coerceIn(0f, 1f),
                    y = item.optDouble("y", 0.5).toFloat().coerceIn(0f, 1f),
                    type = elementType,
                    wall = item.optString("wall", ""),
                    openingWidthM = item.optDouble(
                        "openingWidthM", if (elementType == "Дверь") 0.84 else 1.20
                    ).toFloat().coerceIn(0.35f, 3f),
                    openingHeightM = item.optDouble(
                        "openingHeightM", if (elementType == "Дверь") 2.05 else 1.20
                    ).toFloat().coerceIn(0.3f, 3.2f),
                    sillHeightM = item.optDouble(
                        "sillHeightM", if (elementType == "Дверь") 0.0 else 0.85
                    ).toFloat().coerceIn(0f, 2.5f)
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
    put("terminalLabelsTop", JSONArray().apply { device.terminalLabelsTop.forEach { put(it) } })
    put("terminalLabelsBottom", JSONArray().apply { device.terminalLabelsBottom.forEach { put(it) } })
    put("series", device.series)
    put("article", device.article)
    put("ratedVoltage", device.ratedVoltage)
    put("widthMm", device.widthMm.toDouble())
    put("heightMm", device.heightMm.toDouble())
    put("depthMm", device.depthMm.toDouble())
    put("dimensionNote", device.dimensionNote)
    put("sourceName", device.sourceName)
    put("sourceUrl", device.sourceUrl)
    put("catalogVerified", device.catalogVerified)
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
            start = o.optInt("start", 0).coerceIn(0, MODULES_PER_ROW - 1),
            terminalLabelsTop = parseTerminalLabels(o.optJSONArray("terminalLabelsTop")),
            terminalLabelsBottom = parseTerminalLabels(o.optJSONArray("terminalLabelsBottom")),
            series = o.optString("series", ""),
            article = o.optString("article", ""),
            ratedVoltage = o.optString("ratedVoltage", ""),
            widthMm = o.optDouble("widthMm", 0.0).toFloat().coerceIn(0f, 500f),
            heightMm = o.optDouble("heightMm", 0.0).toFloat().coerceIn(0f, 500f),
            depthMm = o.optDouble("depthMm", 0.0).toFloat().coerceIn(0f, 500f),
            dimensionNote = o.optString("dimensionNote", ""),
            sourceName = o.optString("sourceName", ""),
            sourceUrl = o.optString("sourceUrl", ""),
            catalogVerified = o.optBoolean("catalogVerified", false)
        ))
    }
}

private fun parseTerminalLabels(array: JSONArray?): List<String> {
    if (array == null) return emptyList()
    return buildList {
        for (index in 0 until minOf(array.length(), 4)) {
            add(array.optString(index, "").trim().take(16))
        }
    }
}

private fun parseTerminalLabelsInput(raw: String): List<String> =
    raw.split(',', ';', '\n').map { it.trim().take(16) }.take(4)

private fun terminalLabelFor(device: Device?, side: String, terminal: Int): String {
    val label = when (side) {
        "Верх" -> device?.terminalLabelsTop?.getOrNull(terminal - 1)
        else -> device?.terminalLabelsBottom?.getOrNull(terminal - 1)
    }?.trim().orEmpty()
    return if (label.isBlank()) "Клемма $terminal" else "$label (клемма $terminal)"
}

private fun terminalLabelsSummary(device: Device): String {
    val top = device.terminalLabelsTop.filter { it.isNotBlank() }
    val bottom = device.terminalLabelsBottom.filter { it.isNotBlank() }
    return listOfNotNull(
        top.takeIf { it.isNotEmpty() }?.let { "Верх: ${it.joinToString(" · ")}" },
        bottom.takeIf { it.isNotEmpty() }?.let { "Низ: ${it.joinToString(" · ")}" }
    ).joinToString("  |  ")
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

private fun loadBusConfiguration(context: Context): BusConfiguration {
    val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    return BusConfiguration(
        showN = prefs.getBoolean(KEY_BUS_N, false),
        showPe = prefs.getBoolean(KEY_BUS_PE, false),
        showPen = prefs.getBoolean(KEY_BUS_PEN, false)
    )
}

private fun saveBusConfiguration(context: Context, configuration: BusConfiguration) {
    context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
        .putBoolean(KEY_BUS_N, configuration.showN)
        .putBoolean(KEY_BUS_PE, configuration.showPe)
        .putBoolean(KEY_BUS_PEN, configuration.showPen)
        .apply()
}

private fun panelConnectionToJson(connection: PanelConnection) = JSONObject().apply {
    put("id", connection.id)
    put("fromDeviceId", connection.fromDeviceId)
    put("fromSide", connection.fromSide)
    put("fromTerminal", connection.fromTerminal)
    put("toKind", connection.toKind)
    put("toDeviceId", connection.toDeviceId)
    put("toSide", connection.toSide)
    put("toTerminal", connection.toTerminal)
    put("busbar", connection.busbar)
    put("conductor", connection.conductor)
    put("crossSection", connection.crossSection)
    put("label", connection.label)
}

private fun parsePanelConnections(array: JSONArray?): List<PanelConnection> {
    if (array == null) return emptyList()
    return buildList {
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            val toKind = item.optString("toKind", "Шина")
            add(PanelConnection(
                id = item.optLong("id", i.toLong() + 1).coerceAtLeast(1L),
                fromDeviceId = item.optLong("fromDeviceId", -1L),
                fromSide = item.optString("fromSide", "Низ").let {
                    if (it == "Верх") "Верх" else "Низ"
                },
                fromTerminal = item.optInt("fromTerminal", 1).coerceIn(1, 4),
                toKind = if (toKind == "Аппарат") "Аппарат" else "Шина",
                toDeviceId = item.optLong("toDeviceId", 0L),
                toSide = item.optString("toSide", "Верх").let {
                    if (it == "Низ") "Низ" else "Верх"
                },
                toTerminal = item.optInt("toTerminal", 1).coerceIn(1, 4),
                busbar = item.optString("busbar", "N"),
                conductor = item.optString("conductor", "L"),
                crossSection = item.optString("crossSection", "2.5 мм²"),
                label = item.optString("label", "")
            ))
        }
    }
}

private fun loadPanelConnections(context: Context): List<PanelConnection> {
    val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        .getString(KEY_PANEL_CONNECTIONS, null) ?: return emptyList()
    return runCatching { parsePanelConnections(JSONArray(raw)) }.getOrElse { emptyList() }
}

private fun savePanelConnections(context: Context, connections: List<PanelConnection>) {
    val array = JSONArray()
    connections.forEach { array.put(panelConnectionToJson(it)) }
    context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        .edit().putString(KEY_PANEL_CONNECTIONS, array.toString()).apply()
}

private fun conductorColorKey(conductor: String): Long = when (conductor.uppercase()) {
    "L" -> 0xFF8A4F32
    "N" -> 0xFF4F9ED8
    "PE" -> 0xFFB7C94A
    "PEN" -> 0xFFC9A85B
    else -> 0xFFB0B8BE
}

private fun endpointKey(deviceId: Long, side: String, terminal: Int): String =
    "${deviceId}:${side}:${terminal}"

private fun panelConnectionWarnings(
    devices: List<Device>,
    busConfiguration: BusConfiguration,
    connections: List<PanelConnection>
): List<String> {
    val warnings = mutableListOf<String>()
    val terminalUse = mutableMapOf<String, Int>()
    connections.forEach { connection ->
        val from = devices.firstOrNull { it.id == connection.fromDeviceId }
        if (from == null) {
            warnings += "Соединение #${connection.id}: не найден исходный аппарат."
        } else if (connection.fromTerminal !in 1..terminalCountFor(from)) {
            warnings += "Соединение #${connection.id}: исходная клемма выходит за число полюсов Q${from.id}."
        } else {
            val key = endpointKey(from.id, connection.fromSide, connection.fromTerminal)
            terminalUse[key] = (terminalUse[key] ?: 0) + 1
        }
        if (connection.toKind == "Аппарат") {
            val to = devices.firstOrNull { it.id == connection.toDeviceId }
            if (to == null) {
                warnings += "Соединение #${connection.id}: не найден конечный аппарат."
            } else if (connection.toTerminal !in 1..terminalCountFor(to)) {
                warnings += "Соединение #${connection.id}: конечная клемма выходит за число полюсов Q${to.id}."
            } else {
                val key = endpointKey(to.id, connection.toSide, connection.toTerminal)
                terminalUse[key] = (terminalUse[key] ?: 0) + 1
            }
        } else {
            val enabled = when (connection.busbar) {
                "N" -> busConfiguration.showN
                "PE" -> busConfiguration.showPe
                "PEN" -> busConfiguration.showPen
                else -> false
            }
            if (!enabled) warnings += "Соединение #${connection.id}: шина ${connection.busbar} не включена в конфигурации."
            if (connection.conductor != connection.busbar) {
                warnings += "Соединение #${connection.id}: проводник ${connection.conductor} не совпадает с шиной ${connection.busbar}."
            }
        }
        if (connection.toKind == "Аппарат" &&
            connection.fromDeviceId == connection.toDeviceId &&
            connection.fromSide == connection.toSide &&
            connection.fromTerminal == connection.toTerminal
        ) warnings += "Соединение #${connection.id}: клемма соединена сама с собой."
    }
    terminalUse.filterValues { it > 1 }.forEach { (key, count) ->
        warnings += "Клемма $key задействована в $count соединениях. Проверь допустимое число проводников на клемме."
    }
    val duplicates = connections.groupBy {
        val a = endpointKey(it.fromDeviceId, it.fromSide, it.fromTerminal)
        val b = if (it.toKind == "Аппарат")
            endpointKey(it.toDeviceId, it.toSide, it.toTerminal) else "BUS:${it.busbar}"
        listOf(a, b).sorted().joinToString("|") + "|${it.conductor}"
    }.filterValues { it.size > 1 }
    if (duplicates.isNotEmpty()) warnings += "Есть повторяющиеся связи между одинаковыми клеммами."
    return warnings.distinct()
}


private fun exportProjectJson(
    devices: List<Device>,
    apartment: ApartmentPlan,
    busConfiguration: BusConfiguration,
    panelConnections: List<PanelConnection>
): String {
    val items = JSONArray()
    devices.forEach { items.put(deviceToJson(it)) }
    return JSONObject().apply {
        put("format", "ElektroProekt")
        put("formatVersion", 1)
        put("devices", items)
        put("apartment", apartmentToJson(apartment))
        put("busConfiguration", JSONObject().apply {
            put("showN", busConfiguration.showN)
            put("showPe", busConfiguration.showPe)
            put("showPen", busConfiguration.showPen)
        })
        put("panelConnections", JSONArray().apply {
            panelConnections.forEach { put(panelConnectionToJson(it)) }
        })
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
    val busObject = root.optJSONObject("busConfiguration")
    val busConfiguration = BusConfiguration(
        showN = busObject?.optBoolean("showN", false) ?: false,
        showPe = busObject?.optBoolean("showPe", false) ?: false,
        showPen = busObject?.optBoolean("showPen", false) ?: false
    )
    ImportedProject(
        devices = devices,
        apartment = parseApartment(apartmentObject),
        busConfiguration = busConfiguration,
        panelConnections = parsePanelConnections(root.optJSONArray("panelConnections"))
    )
}.getOrNull()


private fun saveProjectLibrary(context: Context, projects: List<SavedProject>) {
    val array = JSONArray()
    projects.forEach { project ->
        val payload = exportProjectJson(
            project.data.devices,
            project.data.apartment,
            project.data.busConfiguration,
            project.data.panelConnections
        )
        array.put(JSONObject().apply {
            put("id", project.id)
            put("name", project.name)
            put("archived", project.archived)
            put("createdAtMillis", project.createdAtMillis)
            put("updatedAtMillis", project.updatedAtMillis)
            put("data", JSONObject(payload))
        })
    }
    context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        .edit().putString(KEY_PROJECT_LIBRARY, array.toString()).apply()
}

private fun loadProjectLibrary(context: Context): List<SavedProject> {
    val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    val raw = prefs.getString(KEY_PROJECT_LIBRARY, null)
    if (!raw.isNullOrBlank()) {
        val stored = runCatching {
            val array = JSONArray(raw)
            buildList {
                for (index in 0 until array.length()) {
                    val item = array.optJSONObject(index) ?: continue
                    val payload = item.optJSONObject("data") ?: continue
                    val data = importProjectJson(payload.toString()) ?: continue
                    val id = item.optString("id").ifBlank {
                        java.util.UUID.randomUUID().toString()
                    }
                    add(
                        SavedProject(
                            id = id,
                            name = item.optString("name", "Проект").ifBlank { "Проект" },
                            data = data,
                            archived = item.optBoolean("archived", false),
                            createdAtMillis = item.optLong("createdAtMillis", System.currentTimeMillis()),
                            updatedAtMillis = item.optLong("updatedAtMillis", System.currentTimeMillis())
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
        if (stored.isNotEmpty()) return stored
    }

    // Migrate the single-project storage used by versions before project management.
    val migrated = SavedProject(
        id = java.util.UUID.randomUUID().toString(),
        name = "Мой проект",
        data = ImportedProject(
            devices = loadDevices(context),
            apartment = loadApartmentPlan(context),
            busConfiguration = loadBusConfiguration(context),
            panelConnections = loadPanelConnections(context)
        )
    )
    val projects = listOf(migrated)
    saveProjectLibrary(context, projects)
    ChatGptPlanClient.migrateLegacyHistoryToProject(context, migrated.id)
    prefs.edit().putString(KEY_ACTIVE_PROJECT_ID, migrated.id).apply()
    return projects
}

private fun loadActiveProjectId(context: Context, projects: List<SavedProject>): String {
    val saved = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        .getString(KEY_ACTIVE_PROJECT_ID, null)
    return projects.firstOrNull { it.id == saved && !it.archived }?.id
        ?: projects.firstOrNull { !it.archived }?.id
        ?: projects.first().id
}

private fun saveActiveProjectId(context: Context, projectId: String) {
    context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        .edit().putString(KEY_ACTIVE_PROJECT_ID, projectId).apply()
}


private fun buildProjectReportPdf(
    projectName: String,
    devices: List<Device>,
    apartment: ApartmentPlan,
    busConfiguration: BusConfiguration,
    panelConnections: List<PanelConnection>
): ByteArray {
    val document = android.graphics.pdf.PdfDocument()
    val pageWidth = 595
    val pageHeight = 842
    val margin = 36f
    val contentWidth = pageWidth - margin * 2f
    val bottomLimit = pageHeight - 54f
    val bodyPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.rgb(38, 48, 58)
        textSize = 9f
        typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.NORMAL)
    }
    val smallPaint = android.graphics.Paint(bodyPaint).apply { textSize = 8f }
    val tableHeaderPaint = android.graphics.Paint(smallPaint).apply {
        typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.BOLD)
    }
    val headingPaint = android.graphics.Paint(bodyPaint).apply {
        color = android.graphics.Color.rgb(21, 65, 92)
        textSize = 17f
        typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.BOLD)
    }
    val sectionPaint = android.graphics.Paint(bodyPaint).apply {
        color = android.graphics.Color.rgb(21, 65, 92)
        textSize = 11f
        typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.BOLD)
    }
    val boldPaint = android.graphics.Paint(bodyPaint).apply {
        typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.BOLD)
    }
    val headerFill = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.rgb(229, 238, 245)
        style = android.graphics.Paint.Style.FILL
    }
    val rulePaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.rgb(190, 202, 212)
        strokeWidth = 0.7f
    }
    var page: android.graphics.pdf.PdfDocument.Page? = null
    var canvas: android.graphics.Canvas? = null
    var pageNumber = 0
    var y = 0f

    fun openPage(title: String) {
        pageNumber++
        page = document.startPage(
            android.graphics.pdf.PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNumber).create()
        )
        canvas = page!!.canvas
        y = 42f
        canvas!!.drawText("ЭЛЕКТРОПРОЕКТ", margin, y, boldPaint.apply { textSize = 9f })
        canvas!!.drawText(java.time.LocalDate.now().toString(), pageWidth - margin - 72f, y, smallPaint)
        y += 28f
        canvas!!.drawText(title, margin, y, headingPaint)
        y += 14f
        canvas!!.drawLine(margin, y, pageWidth - margin, y, rulePaint)
        y += 20f
    }

    fun closePage() {
        val active = page ?: return
        val activeCanvas = canvas ?: return
        activeCanvas.drawLine(margin, pageHeight - 38f, pageWidth - margin, pageHeight - 38f, rulePaint)
        activeCanvas.drawText("ЭлектроПроект · Отчёт сформирован автоматически", margin, pageHeight - 23f, smallPaint)
        activeCanvas.drawText("Стр. " + pageNumber, pageWidth - margin - 38f, pageHeight - 23f, smallPaint)
        document.finishPage(active)
        page = null
        canvas = null
    }

    fun wrappedLines(text: String, paint: android.graphics.Paint, maxWidth: Float): List<String> {
        val result = mutableListOf<String>()
        val words = text.replace('\n', ' ').split(Regex("\\s+")).filter { it.isNotBlank() }
        var line = ""
        words.forEach { word ->
            val candidate = if (line.isEmpty()) word else line + " " + word
            if (line.isNotEmpty() && paint.measureText(candidate) > maxWidth) {
                result.add(line)
                line = word
            } else {
                line = candidate
            }
        }
        if (line.isNotEmpty()) result.add(line)
        return result.ifEmpty { listOf("") }
    }

    fun paragraph(text: String, paint: android.graphics.Paint = bodyPaint, indent: Float = 0f) {
        val lineHeight = paint.textSize + 5f
        wrappedLines(text, paint, contentWidth - indent).forEach { line ->
            if (y + lineHeight > bottomLimit) {
                closePage()
                openPage("Продолжение")
            }
            canvas!!.drawText(line, margin + indent, y, paint)
            y += lineHeight
        }
    }

    fun section(title: String) {
        if (y + 28f > bottomLimit) {
            closePage()
            openPage("Продолжение")
        }
        y += 5f
        canvas!!.drawText(title, margin, y, sectionPaint)
        y += 17f
    }

    fun table(
        title: String,
        headers: List<String>,
        rows: List<List<String>>,
        widths: List<Float>
    ) {
        require(headers.size == widths.size)
        require(rows.all { it.size == headers.size })
        var continued = false

        fun openTablePage() {
            if (page != null) closePage()
            openPage(if (continued) title + " — продолжение" else title)
            continued = true
            val headerHeight = 26f
            canvas!!.drawRect(margin, y - 15f, pageWidth - margin, y + 9f, headerFill)
            var x = margin
            headers.forEachIndexed { index, text ->
                canvas!!.drawText(text.take(34), x + 4f, y, tableHeaderPaint)
                x += widths[index]
            }
            y += headerHeight
        }

        if (rows.isEmpty()) {
            if (page != null) closePage()
            openPage(title)
            paragraph("Нет данных для включения в этот раздел.")
            return
        }

        openTablePage()
        rows.forEach { row ->
            val cellLines = row.mapIndexed { index, value ->
                wrappedLines(value.ifBlank { "—" }, smallPaint, widths[index] - 8f)
            }
            val maxLines = cellLines.maxOfOrNull { it.size } ?: 1
            val rowHeight = maxLines * 11f + 9f
            if (y + rowHeight > bottomLimit) openTablePage()

            var x = margin
            cellLines.forEachIndexed { index, lines ->
                lines.forEachIndexed { lineIndex, line ->
                    canvas!!.drawText(line.take(100), x + 4f, y + lineIndex * 11f, smallPaint)
                }
                x += widths[index]
            }
            y += rowHeight
            canvas!!.drawLine(margin, y - 4f, pageWidth - margin, y - 4f, rulePaint)
        }
    }

    try {
        openPage("Сводка проекта")
        val localCableRows = apartment.rooms.sumOf { it.cables.size }
        val interCableRows = apartment.interRoomCables.size
        val cableCount = localCableRows + interCableRows
        val localLength = apartment.rooms.sumOf { room ->
            room.cables.sumOf { cable ->
                val from = room.elements.firstOrNull { it.id == cable.fromElementId }
                val to = room.elements.firstOrNull { it.id == cable.toElementId }
                if (from == null || to == null) 0.0
                else cableRouteLength(room, cable, from, to).toDouble()
            }
        }
        val interLength = apartment.interRoomCables.sumOf { it.estimatedLength.toDouble() }
        val totalLength = (localLength + interLength).toFloat()
        val pointCount = apartment.rooms.sumOf { it.elements.size }
        val warnings = panelConnectionWarnings(devices, busConfiguration, panelConnections)

        paragraph("Проект: " + projectName, boldPaint)
        paragraph("Отчёт по составу электрического щита, плану помещений, кабельным линиям и ручным соединениям.")
        y += 5f
        section("Состав проекта")
        paragraph("Аппаратов в щите: " + devices.size)
        paragraph("Помещений: " + apartment.rooms.size)
        paragraph("Электрических точек: " + pointCount)
        paragraph("Кабельных линий: " + cableCount)
        paragraph("Общая оценочная / введённая длина трасс: " + totalLength.formatMeters() + " м")
        paragraph("Ручных соединений щита: " + panelConnections.size)
        y += 5f
        section("Помещения")
        apartment.rooms.forEach { room ->
            paragraph("• " + room.name + ": " + room.width + " × " + room.height +
                " м; точек: " + room.elements.size + "; линий: " + room.cables.size)
        }
        y += 5f
        section("Логическая проверка соединений")
        if (warnings.isEmpty()) {
            paragraph("По текущим проверкам ссылок и простых конфликтов замечания не найдены.")
        } else {
            paragraph("Найдено замечаний: " + warnings.size)
            warnings.forEach { paragraph("• " + it, smallPaint, 8f) }
        }
        y += 5f
        section("Ограничения отчёта")
        paragraph("Данные и маркировки перенесены из проекта без независимой проверки паспортов оборудования.")
        paragraph("Длины трасс являются геометрическими оценками либо значениями, введёнными пользователем; они не учитывают все условия монтажа и технологический запас.")
        paragraph("Отчёт и логическая проверка не рассчитывают токи короткого замыкания, допустимые токи кабелей, падение напряжения, селективность и соответствие ПУЭ, ГОСТ или местным нормам.")
        paragraph("Перед закупкой, монтажом и подачей документации проект должен проверить квалифицированный специалист по фактическим условиям и документации изготовителей.")

        val orderedDevices = devices.sortedWith(compareBy<Device> { it.row }.thenBy { it.start })
        val deviceRows = orderedDevices.mapIndexed { index, device ->
            val modelAndArticle = buildString {
                append(device.manufacturer)
                if (device.series.isNotBlank()) append(" " + device.series)
                append(" " + device.model)
                if (device.article.isNotBlank()) append(" / " + device.article)
            }
            val parameters = buildString {
                append(device.current + " А; " + device.poles + "P")
                if (device.curve.isNotBlank()) append("; " + device.curve)
                if (device.breaking.isNotBlank()) append("; " + device.breaking + " кА")
                if (device.ratedVoltage.isNotBlank()) append("; " + device.ratedVoltage)
                append(if (device.catalogVerified) "; данные по каталогу" else "; ручной ввод / шаблон")
            }
            val dimensions = if (device.widthMm > 0f && device.heightMm > 0f && device.depthMm > 0f) {
                device.heightMm.toString() + "×" + device.depthMm + "×" + device.widthMm + " мм" +
                    if (device.dimensionNote.isNotBlank()) " · " + device.dimensionNote else ""
            } else {
                "не указаны"
            }
            listOf(
                "Q" + (index + 1),
                device.name,
                device.type,
                modelAndArticle,
                parameters,
                dimensions,
                "Ряд " + (device.row + 1) + "; мод. " + (device.start + 1) +
                    "–" + (device.start + device.modules)
            )
        }
        table(
            "Ведомость аппаратов",
            listOf("Поз.", "Наименование", "Тип", "Модель / артикул", "Параметры", "Габариты В×Г×Ш", "Положение"),
            deviceRows,
            listOf(24f, 76f, 38f, 110f, 100f, 80f, 95f)
        )

        val roomNames = apartment.rooms.associateBy { it.id }
        val cableRows = mutableListOf<List<String>>()
        apartment.rooms.forEach { room ->
            room.cables.forEach { cable ->
                val from = room.elements.firstOrNull { it.id == cable.fromElementId }
                val to = room.elements.firstOrNull { it.id == cable.toElementId }
                val device = devices.firstOrNull { it.id == cable.deviceId }
                val length = if (from != null && to != null) cableRouteLength(room, cable, from, to) else 0f
                cableRows.add(
                    listOf(
                        cable.groupName,
                        room.name + ": " + (from?.type ?: "точка?") + " → " + (to?.type ?: "точка?"),
                        device?.name ?: "не назначен",
                        cable.cableType,
                        cable.crossSection,
                        length.formatMeters()
                    )
                )
            }
        }
        apartment.interRoomCables.forEach { cable ->
            val fromRoom = roomNames[cable.fromRoomId]
            val toRoom = roomNames[cable.toRoomId]
            val from = fromRoom?.elements?.firstOrNull { it.id == cable.fromElementId }
            val to = toRoom?.elements?.firstOrNull { it.id == cable.toElementId }
            val device = devices.firstOrNull { it.id == cable.deviceId }
            cableRows.add(
                listOf(
                    cable.groupName,
                    (fromRoom?.name ?: "комната?") + " / " + (from?.type ?: "точка?") +
                        " → " + (toRoom?.name ?: "комната?") + " / " + (to?.type ?: "точка?"),
                    device?.name ?: "не назначен",
                    cable.cableType,
                    cable.crossSection,
                    cable.estimatedLength.formatMeters()
                )
            )
        }
        table(
            "Кабельный журнал",
            listOf("Группа", "Маршрут", "Аппарат", "Кабель", "Сечение", "Длина, м"),
            cableRows,
            listOf(84f, 143f, 82f, 85f, 55f, 74f)
        )

        val connectionRows = panelConnections.map { connection ->
            val fromDevice = devices.firstOrNull { it.id == connection.fromDeviceId }
            val fromTerminal = terminalLabelFor(fromDevice, connection.fromSide, connection.fromTerminal)
            val fromName = fromDevice?.let {
                it.name + " · " + connection.fromSide + " " + fromTerminal
            } ?: "Аппарат " + connection.fromDeviceId + " отсутствует"
            val toName = if (connection.toKind == "Шина") {
                "Шина " + connection.busbar
            } else {
                val toDevice = devices.firstOrNull { it.id == connection.toDeviceId }
                val toTerminal = terminalLabelFor(toDevice, connection.toSide, connection.toTerminal)
                toDevice?.let {
                    it.name + " · " + connection.toSide + " " + toTerminal
                } ?: "Аппарат " + connection.toDeviceId + " отсутствует"
            }
            listOf(
                fromName,
                toName,
                connection.conductor,
                connection.crossSection,
                connection.label
            )
        }
        table(
            "Журнал соединений щита",
            listOf("Откуда", "Куда", "Проводник", "Сечение", "Маркировка"),
            connectionRows,
            listOf(148f, 148f, 65f, 72f, 90f)
        )

        closePage()
        val output = java.io.ByteArrayOutputStream()
        document.writeTo(output)
        return output.toByteArray()
    } finally {
        if (page != null) closePage()
        document.close()
    }
}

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
    val residual: String = "",
    val series: String = "",
    val article: String = "",
    val ratedVoltage: String = "",
    val widthMm: Float = 0f,
    val heightMm: Float = 0f,
    val depthMm: Float = 0f,
    val dimensionNote: String = "",
    val sourceName: String = "",
    val sourceUrl: String = "",
    val catalogVerified: Boolean = false
)

private const val ABB_S200_CATALOG_URL =
    "https://library.e.abb.com/public/4337e906d80c4cf9a3a159611a3cc3ce/A_ELSB_Cat_2022_01_MCBs.pdf?x-sign=hhmLPSlCS8JMhUakPnVq6ucdlYCK0i3V9HdMoDRrzAyIrLtqgvkJTdeH%2BVJT44pS#page=32"

private val catalogTemplates = listOf(
    CatalogTemplate(
        name = "Автомат ABB S201-C16 · 1P · C16 · 6 кА",
        type = "Автомат",
        manufacturer = "ABB",
        model = "S201-C16",
        current = "16",
        modules = 1,
        poles = "1",
        curve = "C",
        breaking = "6",
        series = "System pro M compact · S200",
        article = "2CDS251001R0164",
        ratedVoltage = "230 В AC",
        widthMm = 17.5f,
        heightMm = 88f,
        depthMm = 69f,
        dimensionNote = "Габарит одного полюса по каталогу ABB: В×Г×Ш = 88×69×17,5 мм.",
        sourceName = "ABB, каталог 9AKK107991A8329, серия S200, C-характеристика",
        sourceUrl = ABB_S200_CATALOG_URL,
        catalogVerified = true
    ),
    CatalogTemplate(
        name = "Автомат ABB S202-C16 · 2P · C16 · 6 кА",
        type = "Автомат",
        manufacturer = "ABB",
        model = "S202-C16",
        current = "16",
        modules = 2,
        poles = "2",
        curve = "C",
        breaking = "6",
        series = "System pro M compact · S200",
        article = "2CDS252001R0164",
        ratedVoltage = "400 В AC",
        widthMm = 35f,
        heightMm = 88f,
        depthMm = 69f,
        dimensionNote = "Высота и глубина по габариту полюса ABB; ширина 17,5 мм × 2 полюса.",
        sourceName = "ABB, каталог 9AKK107991A8329, серия S200, C-характеристика",
        sourceUrl = ABB_S200_CATALOG_URL,
        catalogVerified = true
    ),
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
    val initialProjects = remember(context) { loadProjectLibrary(context) }
    var projects by remember(context) { mutableStateOf(initialProjects) }
    var activeProjectId by remember(context) {
        mutableStateOf(loadActiveProjectId(context, initialProjects))
    }
    val activeProject = projects.firstOrNull { it.id == activeProjectId && !it.archived }
        ?: projects.firstOrNull { !it.archived }
        ?: projects.first()

    val devices = remember(context, activeProjectId) {
        mutableStateListOf<Device>().apply { addAll(activeProject.data.devices) }
    }
    var apartmentPlan by remember(context, activeProjectId) {
        mutableStateOf(activeProject.data.apartment)
    }
    var busConfiguration by remember(context, activeProjectId) {
        mutableStateOf(activeProject.data.busConfiguration)
    }
    var panelConnections by remember(context, activeProjectId) {
        mutableStateOf(activeProject.data.panelConnections)
    }
    var nextPanelConnectionId by remember(context, activeProjectId) {
        mutableLongStateOf((activeProject.data.panelConnections.maxOfOrNull { it.id } ?: 0L) + 1L)
    }
    var nextPlanElementId by remember(context, activeProjectId) {
        mutableLongStateOf(((activeProject.data.apartment.rooms.flatMap { room ->
            room.elements.map { it.id } + room.cables.map { it.id }
        } + activeProject.data.apartment.interRoomCables.map { it.id }).maxOrNull() ?: 0L) + 1L)
    }
    var nextRoomId by remember(context, activeProjectId) {
        mutableLongStateOf((activeProject.data.apartment.rooms.maxOfOrNull { it.id } ?: 0L) + 1L)
    }
    var nextId by remember(context, activeProjectId) {
        mutableLongStateOf((activeProject.data.devices.maxOfOrNull { it.id } ?: 0L) + 1L)
    }
    var page by remember { mutableStateOf(Page.BOARD) }
    var editorId by remember { mutableStateOf<Long?>(null) }
    var message by remember { mutableStateOf("") }
    var projectManagerOpen by remember { mutableStateOf(false) }

    LaunchedEffect(devices.toList(), apartmentPlan, busConfiguration, panelConnections, activeProjectId) {
        val currentDevices = devices.toList()
        saveDevices(context, currentDevices)
        saveApartmentPlan(context, apartmentPlan)
        saveBusConfiguration(context, busConfiguration)
        savePanelConnections(context, panelConnections)
        val snapshot = ImportedProject(
            devices = currentDevices,
            apartment = apartmentPlan,
            busConfiguration = busConfiguration,
            panelConnections = panelConnections
        )
        val updatedProjects = projects.map { project ->
            if (project.id == activeProjectId) {
                project.copy(data = snapshot, updatedAtMillis = System.currentTimeMillis())
            } else project
        }
        projects = updatedProjects
        saveProjectLibrary(context, updatedProjects)
        saveActiveProjectId(context, activeProjectId)
    }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            runCatching {
                val json = exportProjectJson(
                    devices.toList(), apartmentPlan, busConfiguration, panelConnections
                )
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
                busConfiguration = imported.busConfiguration
                panelConnections = imported.panelConnections
                nextPanelConnectionId = (panelConnections.maxOfOrNull { it.id } ?: 0L) + 1L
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

    val panelConnectionCsvLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/csv")
    ) { uri ->
        if (uri != null) {
            runCatching {
                val csv = panelConnectionJournalCsv(
                    devices.toList(), busConfiguration, panelConnections
                )
                context.contentResolver.openOutputStream(uri)?.use { stream ->
                    stream.write(csv.toByteArray(Charsets.UTF_8))
                } ?: error("Не удалось открыть файл для записи")
            }.onSuccess {
                message = "Журнал соединений щита экспортирован в CSV"
            }.onFailure {
                message = "Ошибка экспорта журнала соединений: ${it.message ?: "неизвестная ошибка"}"
            }
        }
    }

    val pdfReportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/pdf")
    ) { uri ->
        if (uri != null) {
            runCatching {
                val pdf = buildProjectReportPdf(
                    activeProject.name, devices.toList(), apartmentPlan, busConfiguration, panelConnections
                )
                context.contentResolver.openOutputStream(uri)?.use { stream ->
                    stream.write(pdf)
                    stream.flush()
                } ?: error("Не удалось открыть PDF-файл для записи")
            }.onSuccess {
                message = "PDF-отчёт проекта сформирован"
            }.onFailure {
                message = "Ошибка формирования PDF: ${it.message ?: "неизвестная ошибка"}"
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
                        Text(activeProject.name, fontWeight = FontWeight.Bold, maxLines = 1)
                        Text("ЭлектроПроект · v${BuildConfig.VERSION_NAME}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }, actions = {
                    TextButton(onClick = { projectManagerOpen = true }) {
                        Text("Проекты")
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
                                start = pos.second,
                                series = template.series,
                                article = template.article,
                                ratedVoltage = template.ratedVoltage,
                                widthMm = template.widthMm,
                                heightMm = template.heightMm,
                                depthMm = template.depthMm,
                                dimensionNote = template.dimensionNote,
                                sourceName = template.sourceName,
                                sourceUrl = template.sourceUrl,
                                catalogVerified = template.catalogVerified
                            ))
                            message = "Шаблон добавлен. Проверь паспортные данные и артикул."
                        }
                    },
                    onEdit = { editorId = it.id; message = "" },
                    onDelete = { deletedDevice ->
                        val deletedId = deletedDevice.id
                        devices.removeAll { d -> d.id == deletedId }
                        panelConnections = panelConnections.filterNot { connection ->
                            connection.fromDeviceId == deletedId ||
                                (connection.toKind == "Аппарат" && connection.toDeviceId == deletedId)
                        }
                        message = "Аппарат удалён; связанные проводники удалены"
                    },
                    onMove = { id, row, start ->
                        val ok = move(id, row, start)
                        message = if (ok) "Новое положение сохранено"
                            else "Место занято или аппарат выходит за границы щита"
                        ok
                    },
                    message = message,
                    busConfiguration = busConfiguration,
                    onBusConfigurationChange = { busConfiguration = it },
                    panelConnections = panelConnections,
                    onPanelConnectionsChange = { panelConnections = it },
                    nextPanelConnectionId = { nextPanelConnectionId++ },
                    onExportPanelConnectionJournal = {
                        panelConnectionCsvLauncher.launch("ElektroProekt-panel-connections.csv")
                    }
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
                    busConfiguration = busConfiguration,
                    panelConnections = panelConnections,
                    onChange = { apartmentPlan = it },
                    onExportCableJournal = { cableCsvLauncher.launch("ElektroProekt-cables.csv") },
                    onExportReport = { pdfReportLauncher.launch("ElektroProekt-report.pdf") },
                    nextCableId = { nextPlanElementId++ }
                )
                Page.AI -> AiPage(
                    Modifier.padding(padding), context, activeProjectId, activeProject.name,
                    devices.toList(), apartmentPlan, busConfiguration, panelConnections
                )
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

    if (projectManagerOpen) {
        ProjectManagerDialog(
            projects = projects,
            activeProjectId = activeProjectId,
            onDismiss = { projectManagerOpen = false },
            onOpenProject = { id ->
                if (id != activeProjectId) {
                    activeProjectId = id
                    page = Page.BOARD
                    editorId = null
                    message = "Проект открыт"
                }
                projectManagerOpen = false
            },
            onCreateProject = { name ->
                val now = System.currentTimeMillis()
                val created = SavedProject(
                    id = java.util.UUID.randomUUID().toString(),
                    name = name.trim().take(60),
                    data = ImportedProject(
                        devices = defaultDevices(),
                        apartment = ApartmentPlan(),
                        busConfiguration = BusConfiguration(),
                        panelConnections = emptyList()
                    ),
                    createdAtMillis = now,
                    updatedAtMillis = now
                )
                val updated = projects + created
                projects = updated
                saveProjectLibrary(context, updated)
                activeProjectId = created.id
                saveActiveProjectId(context, created.id)
                page = Page.BOARD
                editorId = null
                projectManagerOpen = false
                message = "Создан новый проект"
            },
            onRenameProject = { id, name ->
                val cleanName = name.trim().take(60)
                if (cleanName.isNotBlank()) {
                    val updated = projects.map { project ->
                        if (project.id == id) project.copy(
                            name = cleanName,
                            updatedAtMillis = System.currentTimeMillis()
                        ) else project
                    }
                    projects = updated
                    saveProjectLibrary(context, updated)
                    message = "Название проекта сохранено"
                }
            },
            onDuplicateProject = { id ->
                val source = projects.firstOrNull { it.id == id && !it.archived }
                if (source != null) {
                    val now = System.currentTimeMillis()
                    val copy = source.copy(
                        id = java.util.UUID.randomUUID().toString(),
                        name = (source.name + " — копия").take(60),
                        archived = false,
                        createdAtMillis = now,
                        updatedAtMillis = now
                    )
                    val updated = projects + copy
                    projects = updated
                    saveProjectLibrary(context, updated)
                    activeProjectId = copy.id
                    saveActiveProjectId(context, copy.id)
                    page = Page.BOARD
                    editorId = null
                    projectManagerOpen = false
                    message = "Копия проекта создана"
                }
            },
            onArchiveProject = { id ->
                val remaining = projects.filter { !it.archived && it.id != id }
                if (remaining.isEmpty()) {
                    message = "Нельзя архивировать последний активный проект"
                } else {
                    val updated = projects.map { project ->
                        if (project.id == id) project.copy(archived = true) else project
                    }
                    projects = updated
                    saveProjectLibrary(context, updated)
                    if (activeProjectId == id) {
                        activeProjectId = remaining.first().id
                        saveActiveProjectId(context, activeProjectId)
                        page = Page.BOARD
                        editorId = null
                    }
                    message = "Проект перемещён в архив"
                }
            },
            onRestoreProject = { id ->
                val updated = projects.map { project ->
                    if (project.id == id) project.copy(
                        archived = false,
                        updatedAtMillis = System.currentTimeMillis()
                    ) else project
                }
                projects = updated
                saveProjectLibrary(context, updated)
                message = "Проект восстановлен из архива"
            }
        )
    }
}

@Composable
private fun ProjectManagerDialog(
    projects: List<SavedProject>,
    activeProjectId: String,
    onDismiss: () -> Unit,
    onOpenProject: (String) -> Unit,
    onCreateProject: (String) -> Unit,
    onRenameProject: (String, String) -> Unit,
    onDuplicateProject: (String) -> Unit,
    onArchiveProject: (String) -> Unit,
    onRestoreProject: (String) -> Unit
) {
    val activeProjects = projects.filterNot { it.archived }
    val archivedProjects = projects.filter { it.archived }
    var selectedId by remember(activeProjectId) { mutableStateOf(activeProjectId) }
    val selectedProject = activeProjects.firstOrNull { it.id == selectedId }
    var renameValue by remember(selectedId, selectedProject?.name) {
        mutableStateOf(selectedProject?.name.orEmpty())
    }
    var newProjectName by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Проекты") },
        text = {
            Column(
                Modifier.fillMaxWidth().heightIn(max = 570.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("АКТИВНЫЕ ПРОЕКТЫ", style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary)
                activeProjects.forEach { project ->
                    Card(Modifier.fillMaxWidth()) {
                        Row(
                            Modifier.fillMaxWidth().padding(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = selectedId == project.id,
                                onClick = {
                                    selectedId = project.id
                                    renameValue = project.name
                                }
                            )
                            Column(Modifier.weight(1f)) {
                                Text(project.name, fontWeight = FontWeight.SemiBold)
                                Text(
                                    if (project.id == activeProjectId) "Текущий проект" else "Сохранён на устройстве",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }

                if (selectedProject != null) {
                    OutlinedTextField(
                        value = renameValue,
                        onValueChange = { renameValue = it.take(60) },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        label = { Text("Название выбранного проекта") }
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(
                            enabled = selectedId != activeProjectId,
                            onClick = { onOpenProject(selectedId) },
                            modifier = Modifier.weight(1f)
                        ) { Text("Открыть") }
                        TextButton(
                            onClick = { onDuplicateProject(selectedId) },
                            modifier = Modifier.weight(1f)
                        ) { Text("Копия") }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(
                            enabled = renameValue.trim().isNotBlank(),
                            onClick = { onRenameProject(selectedId, renameValue) },
                            modifier = Modifier.weight(1f)
                        ) { Text("Сохранить имя") }
                        TextButton(
                            enabled = activeProjects.size > 1,
                            onClick = { onArchiveProject(selectedId) },
                            modifier = Modifier.weight(1f)
                        ) { Text("В архив") }
                    }
                }

                Divider()
                Text("СОЗДАТЬ ПРОЕКТ", style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary)
                OutlinedTextField(
                    value = newProjectName,
                    onValueChange = { newProjectName = it.take(60) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text("Название нового проекта") }
                )
                Button(
                    onClick = {
                        onCreateProject(newProjectName.trim())
                        newProjectName = ""
                    },
                    enabled = newProjectName.trim().isNotBlank(),
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Создать и открыть") }

                if (archivedProjects.isNotEmpty()) {
                    Divider()
                    Text("АРХИВ", style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.secondary)
                    archivedProjects.forEach { project ->
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(project.name, Modifier.weight(1f),
                                style = MaterialTheme.typography.bodyMedium)
                            TextButton(onClick = { onRestoreProject(project.id) }) {
                                Text("Восстановить")
                            }
                        }
                    }
                }
                Text(
                    "Проекты хранятся локально на этом устройстве. Для передачи проекта на другое устройство используй экспорт JSON.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Готово") }
        }
    )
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
    message: String,
    busConfiguration: BusConfiguration,
    onBusConfigurationChange: (BusConfiguration) -> Unit,
    panelConnections: List<PanelConnection>,
    onPanelConnectionsChange: (List<PanelConnection>) -> Unit,
    nextPanelConnectionId: () -> Long,
    onExportPanelConnectionJournal: () -> Unit
) {
    var catalogOpen by remember { mutableStateOf(false) }
    var connectionDialogOpen by remember { mutableStateOf(false) }
    var connectionBeingEdited by remember { mutableStateOf<PanelConnection?>(null) }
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
        Panel3DPreview(
            devices = devices.toList(),
            busConfiguration = busConfiguration,
            onBusConfigurationChange = onBusConfigurationChange,
            connections = panelConnections
        )
        Divider()
        Text("СОЕДИНЕНИЯ КЛЕММ И ШИН", color = MaterialTheme.colorScheme.primary,
            style = MaterialTheme.typography.labelLarge)
        Text("Создавай каждую связь вручную: исходный аппарат и клемма, конечная клемма другого аппарата или выбранная шина. Цвет проводника задаётся явно.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = {
                    connectionBeingEdited = null
                    connectionDialogOpen = true
                },
                enabled = devices.isNotEmpty(),
                modifier = Modifier.weight(1f)
            ) { Text("+ Добавить связь") }
            OutlinedButton(
                onClick = onExportPanelConnectionJournal,
                enabled = panelConnections.isNotEmpty(),
                modifier = Modifier.weight(1f)
            ) { Text("Экспорт CSV") }
        }
        if (panelConnections.isEmpty()) {
            Text("Соединений пока нет. Добавь аппараты и шины выше, затем создай связи вручную.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            panelConnections.forEach { connection ->
                val from = devices.firstOrNull { it.id == connection.fromDeviceId }
                val to = devices.firstOrNull { it.id == connection.toDeviceId }
                val destination = if (connection.toKind == "Шина") {
                    "Шина ${connection.busbar}"
                } else {
                    "Q${connection.toDeviceId} · ${to?.name ?: "не найден"} · ${connection.toSide.lowercase()} · ${terminalLabelFor(to, connection.toSide, connection.toTerminal)}"
                }
                Card(Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(12.dp).background(Color(conductorColorKey(connection.conductor)), RoundedCornerShape(3.dp)))
                        Spacer(Modifier.width(8.dp))
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(connection.label.ifBlank { "Проводник ${connection.conductor} · ${connection.crossSection}" },
                                fontWeight = FontWeight.SemiBold)
                            Text(
                                "Q${connection.fromDeviceId} · ${from?.name ?: "не найден"} · ${connection.fromSide.lowercase()} · ${terminalLabelFor(from, connection.fromSide, connection.fromTerminal)}",
                                style = MaterialTheme.typography.bodySmall
                            )
                            Text("→ $destination",
                                style = MaterialTheme.typography.bodySmall)
                            Text("${connection.conductor} · ${connection.crossSection}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            TextButton(onClick = {
                                connectionBeingEdited = connection
                                connectionDialogOpen = true
                            }) { Text("Изменить") }
                            TextButton(onClick = {
                                onPanelConnectionsChange(panelConnections.filterNot { it.id == connection.id })
                            }) { Text("Удалить") }
                        }
                    }
                }
            }
        }
        val connectionWarnings = panelConnectionWarnings(devices.toList(), busConfiguration, panelConnections)
        if (connectionWarnings.isNotEmpty()) {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
                Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("ПРОВЕРКА СОЕДИНЕНИЙ · ${connectionWarnings.size}",
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        fontWeight = FontWeight.Bold)
                    connectionWarnings.forEach { warning ->
                        Text("• $warning", style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer)
                    }
                }
            }
        } else if (panelConnections.isNotEmpty()) {
            Text("Логическая проверка связей пройдена: все указанные аппараты, клеммы и выбранные шины найдены. Это не электротехнический расчёт.",
                color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.bodySmall)
        }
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
                    if (d.article.isNotBlank()) {
                        Text("Артикул: ${d.article}", style = MaterialTheme.typography.labelSmall)
                    }
                    if (d.series.isNotBlank() || d.ratedVoltage.isNotBlank()) {
                        Text(listOf(d.series, d.ratedVoltage).filter { it.isNotBlank() }.joinToString(" · "),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (d.widthMm > 0f && d.heightMm > 0f && d.depthMm > 0f) {
                        Text("Габариты В×Г×Ш: ${d.heightMm}×${d.depthMm}×${d.widthMm} мм",
                            style = MaterialTheme.typography.labelSmall)
                        if (d.dimensionNote.isNotBlank()) {
                            Text(d.dimensionNote, style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    if (d.catalogVerified && d.sourceName.isNotBlank()) {
                        Text("Источник: ${d.sourceName}", style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (d.catalogVerified) {
                        Text("Данные из каталога производителя",
                            color = MaterialTheme.colorScheme.primary,
                            style = MaterialTheme.typography.labelSmall)
                    }
                    val terminalSummary = terminalLabelsSummary(d)
                    if (terminalSummary.isNotBlank()) {
                        Text(terminalSummary, style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.secondary)
                    }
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
    if (connectionDialogOpen) {
        PanelConnectionDialog(
            devices = devices.toList(),
            busConfiguration = busConfiguration,
            existingConnections = panelConnections,
            initialConnection = connectionBeingEdited,
            nextId = nextPanelConnectionId,
            onDismiss = {
                connectionDialogOpen = false
                connectionBeingEdited = null
            },
            onSave = { connection ->
                val editingId = connectionBeingEdited?.id
                onPanelConnectionsChange(
                    if (editingId == null) panelConnections + connection
                    else panelConnections.map { old ->
                        if (old.id == editingId) connection else old
                    }
                )
                connectionDialogOpen = false
                connectionBeingEdited = null
            }
        )
    }
}


@Composable
private fun ConnectionStringChoice(
    label: String,
    selectedValue: String,
    options: List<String>,
    onSelect: (String) -> Unit,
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
                        text = { Text(option) },
                        onClick = {
                            onSelect(option)
                            expanded = false
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun PanelConnectionDialog(
    devices: List<Device>,
    busConfiguration: BusConfiguration,
    existingConnections: List<PanelConnection>,
    initialConnection: PanelConnection? = null,
    nextId: () -> Long,
    onDismiss: () -> Unit,
    onSave: (PanelConnection) -> Unit
) {
    val orderedDevices = devices.sortedWith(compareBy<Device> { it.row }.thenBy { it.start })
    val defaultFromId = initialConnection?.fromDeviceId ?: orderedDevices.firstOrNull()?.id ?: -1L
    var fromDeviceId by remember(initialConnection?.id) { mutableLongStateOf(defaultFromId) }
    var fromSide by remember(initialConnection?.id) { mutableStateOf(initialConnection?.fromSide ?: "Низ") }
    var fromTerminal by remember(initialConnection?.id) { mutableIntStateOf(initialConnection?.fromTerminal ?: 1) }
    var toKind by remember(initialConnection?.id) { mutableStateOf(initialConnection?.toKind ?: "Шина") }
    var toDeviceId by remember(initialConnection?.id) {
        mutableLongStateOf(initialConnection?.toDeviceId
            ?: orderedDevices.firstOrNull { it.id != defaultFromId }?.id ?: -1L)
    }
    var toSide by remember(initialConnection?.id) { mutableStateOf(initialConnection?.toSide ?: "Верх") }
    var toTerminal by remember(initialConnection?.id) { mutableIntStateOf(initialConnection?.toTerminal ?: 1) }
    val enabledBusbars = buildList {
        if (busConfiguration.showN) add("N")
        if (busConfiguration.showPe) add("PE")
        if (busConfiguration.showPen) add("PEN")
    }
    var busbar by remember(initialConnection?.id) {
        mutableStateOf(initialConnection?.busbar?.takeIf { it in enabledBusbars }
            ?: enabledBusbars.firstOrNull() ?: "")
    }
    var conductor by remember(initialConnection?.id) {
        mutableStateOf(initialConnection?.conductor ?: (enabledBusbars.firstOrNull() ?: "L"))
    }
    var crossSection by remember(initialConnection?.id) {
        mutableStateOf(initialConnection?.crossSection ?: "2.5 мм²")
    }
    var label by remember(initialConnection?.id) { mutableStateOf(initialConnection?.label ?: "") }
    var error by remember { mutableStateOf("") }

    val fromDevice = orderedDevices.firstOrNull { it.id == fromDeviceId }
    val toDevice = orderedDevices.firstOrNull { it.id == toDeviceId }
    val fromTerminals = (1..(fromDevice?.let { terminalCountFor(it) } ?: 1)).map {
        it.toLong() to terminalLabelFor(fromDevice, fromSide, it)
    }
    val toTerminals = (1..(toDevice?.let { terminalCountFor(it) } ?: 1)).map {
        it.toLong() to terminalLabelFor(toDevice, toSide, it)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initialConnection == null) "Новое соединение проводника" else "Изменение соединения") },
        text = {
            Column(
                Modifier.heightIn(max = 570.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("1. Откуда подключаем",
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold)
                CableChoice(
                    label = "Аппарат",
                    selectedValue = fromDevice?.let { "Q${it.id} · ${it.name}" } ?: "Нет аппарата",
                    options = orderedDevices.map { it.id to "Q${it.id} · ${it.name}" },
                    onSelect = {
                        fromDeviceId = it
                        fromTerminal = 1
                    }
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ConnectionStringChoice(
                        label = "Сторона",
                        selectedValue = fromSide,
                        options = listOf("Верх", "Низ"),
                        onSelect = { fromSide = it },
                        modifier = Modifier.weight(1f)
                    )
                    CableChoice(
                        label = "Номер клеммы",
                        selectedValue = terminalLabelFor(fromDevice, fromSide, fromTerminal),
                        options = fromTerminals,
                        onSelect = { fromTerminal = it.toInt() },
                        modifier = Modifier.weight(1f)
                    )
                }

                Divider()
                Text("2. Куда подключаем",
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold)
                ConnectionStringChoice(
                    label = "Тип назначения",
                    selectedValue = toKind,
                    options = listOf("Шина", "Аппарат"),
                    onSelect = {
                        toKind = it
                        if (it == "Шина") {
                            busbar = enabledBusbars.firstOrNull() ?: ""
                            if (busbar.isNotBlank()) conductor = busbar
                        } else {
                            conductor = "L"
                        }
                    }
                )
                if (toKind == "Шина") {
                    ConnectionStringChoice(
                        label = "Шина",
                        selectedValue = busbar,
                        options = enabledBusbars,
                        onSelect = {
                            busbar = it
                            conductor = it
                        }
                    )
                    if (enabledBusbars.isEmpty()) {
                        Text("Сначала включи на 3D-эскизе нужную шину N, PE или PEN.",
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall)
                    }
                } else {
                    CableChoice(
                        label = "Конечный аппарат",
                        selectedValue = toDevice?.let { "Q${it.id} · ${it.name}" } ?: "Выбрать аппарат",
                        options = orderedDevices.map { it.id to "Q${it.id} · ${it.name}" },
                        onSelect = {
                            toDeviceId = it
                            toTerminal = 1
                        }
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ConnectionStringChoice(
                            label = "Сторона",
                            selectedValue = toSide,
                            options = listOf("Верх", "Низ"),
                            onSelect = { toSide = it },
                            modifier = Modifier.weight(1f)
                        )
                        CableChoice(
                            label = "Номер клеммы",
                            selectedValue = terminalLabelFor(toDevice, toSide, toTerminal),
                            options = toTerminals,
                            onSelect = { toTerminal = it.toInt() },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                Divider()
                Text("3. Параметры проводника",
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold)
                ConnectionStringChoice(
                    label = "Проводник",
                    selectedValue = conductor,
                    options = listOf("L", "N", "PE", "PEN"),
                    onSelect = { conductor = it }
                )
                OutlinedTextField(
                    value = crossSection,
                    onValueChange = { crossSection = it.take(24) },
                    label = { Text("Сечение проводника (запись вручную)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it.take(48) },
                    label = { Text("Маркировка / назначение (необязательно)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Text("Для подключения к шине тип проводника должен совпадать с её обозначением. Для фазы L подключай клемму другого аппарата, не к шине N/PE/PEN.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (error.isNotBlank()) {
                    Text(error, color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val validFrom = fromDevice
                val validTo = toDevice
                when {
                    validFrom == null -> error = "Выбери исходный аппарат."
                    fromTerminal !in 1..terminalCountFor(validFrom) -> error = "Номер исходной клеммы не существует."
                    crossSection.isBlank() -> error = "Укажи сечение проводника."
                    toKind == "Шина" && (busbar !in enabledBusbars || conductor != busbar) ->
                        error = "Включи нужную шину и выбери такой же тип проводника."
                    toKind == "Аппарат" && validTo == null -> error = "Выбери конечный аппарат."
                    toKind == "Аппарат" && toTerminal !in 1..terminalCountFor(validTo!!) ->
                        error = "Номер конечной клеммы не существует."
                    toKind == "Аппарат" && validFrom.id == validTo!!.id &&
                        fromSide == toSide && fromTerminal == toTerminal ->
                        error = "Нельзя соединить клемму саму с собой."
                    else -> {
                        val draft = PanelConnection(
                            id = initialConnection?.id ?: nextId(),
                            fromDeviceId = validFrom!!.id,
                            fromSide = fromSide,
                            fromTerminal = fromTerminal,
                            toKind = toKind,
                            toDeviceId = if (toKind == "Аппарат") validTo!!.id else 0L,
                            toSide = toSide,
                            toTerminal = toTerminal,
                            busbar = if (toKind == "Шина") busbar else "",
                            conductor = conductor,
                            crossSection = crossSection.trim(),
                            label = label.trim()
                        )
                        val duplicate = existingConnections.any { old ->
                            if (old.id == initialConnection?.id) return@any false
                            val oldA = endpointKey(old.fromDeviceId, old.fromSide, old.fromTerminal)
                            val oldB = if (old.toKind == "Аппарат")
                                endpointKey(old.toDeviceId, old.toSide, old.toTerminal)
                            else "BUS:${old.busbar}"
                            val newA = endpointKey(draft.fromDeviceId, draft.fromSide, draft.fromTerminal)
                            val newB = if (draft.toKind == "Аппарат")
                                endpointKey(draft.toDeviceId, draft.toSide, draft.toTerminal)
                            else "BUS:${draft.busbar}"
                            listOf(oldA, oldB).sorted() == listOf(newA, newB).sorted() &&
                                old.conductor == draft.conductor
                        }
                        if (duplicate) error = "Такая связь уже существует."
                        else onSave(draft)
                    }
                }
            }) { Text(if (initialConnection == null) "Добавить связь" else "Сохранить изменения") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } }
    )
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
                item.manufacturer.contains(query, true) ||
                item.model.contains(query, true) ||
                item.article.contains(query, true) ||
                item.series.contains(query, true))
    }
    val context = LocalContext.current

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
                    label = { Text("Поиск: название, серия, модель или артикул") },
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
                            Text(item.manufacturer + if (item.series.isNotBlank()) " · " + item.series else "",
                                color = MaterialTheme.colorScheme.primary,
                                style = MaterialTheme.typography.labelMedium)
                            Text(item.model + if (item.article.isNotBlank()) " · арт. " + item.article else "",
                                style = MaterialTheme.typography.bodySmall)
                            Text("${item.current} А · ${item.poles}P · ${item.modules} DIN-мод. · ${item.breaking.ifBlank { "—" }} кА",
                                style = MaterialTheme.typography.bodySmall)
                            if (item.type == "Автомат") {
                                Text("Характеристика ${item.curve} · ${item.ratedVoltage.ifBlank { "напряжение не указано" }}",
                                    style = MaterialTheme.typography.bodySmall)
                            } else {
                                Text("${item.type} · тип ${item.diffType} · IΔn ${item.residual} мА",
                                    style = MaterialTheme.typography.bodySmall)
                            }
                            if (item.widthMm > 0f || item.heightMm > 0f || item.depthMm > 0f) {
                                Text("Габариты: ${item.heightMm} × ${item.depthMm} × ${item.widthMm} мм (В×Г×Ш)",
                                    style = MaterialTheme.typography.bodySmall)
                            }
                            if (item.catalogVerified) {
                                Text("ПАСПОРТНЫЕ ДАННЫЕ ПО КАТАЛОГУ ПРОИЗВОДИТЕЛЯ",
                                    color = MaterialTheme.colorScheme.primary,
                                    style = MaterialTheme.typography.labelSmall)
                                Text(item.sourceName, style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            } else {
                                Text("Типовой шаблон. Артикул и паспортные параметры не подтверждены — сверить с документацией производителя.",
                                    color = MaterialTheme.colorScheme.error,
                                    style = MaterialTheme.typography.labelSmall)
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                if (item.sourceUrl.isNotBlank()) {
                                    TextButton(onClick = {
                                        runCatching {
                                            context.startActivity(Intent(
                                                Intent.ACTION_VIEW,
                                                android.net.Uri.parse(item.sourceUrl)
                                            ))
                                        }
                                    }) { Text("Каталог ABB") }
                                }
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
    var series by remember(device?.id) { mutableStateOf(device?.series ?: "") }
    var article by remember(device?.id) { mutableStateOf(device?.article ?: "") }
    var ratedVoltage by remember(device?.id) { mutableStateOf(device?.ratedVoltage ?: "") }
    var widthMm by remember(device?.id) { mutableStateOf(device?.widthMm?.takeIf { it > 0f }?.toString().orEmpty()) }
    var heightMm by remember(device?.id) { mutableStateOf(device?.heightMm?.takeIf { it > 0f }?.toString().orEmpty()) }
    var depthMm by remember(device?.id) { mutableStateOf(device?.depthMm?.takeIf { it > 0f }?.toString().orEmpty()) }
    var dimensionNote by remember(device?.id) { mutableStateOf(device?.dimensionNote ?: "") }
    var sourceName by remember(device?.id) { mutableStateOf(device?.sourceName ?: "") }
    var sourceUrl by remember(device?.id) { mutableStateOf(device?.sourceUrl ?: "") }
    var current by remember(device?.id) { mutableStateOf(device?.current ?: "16") }
    var width by remember(device?.id) { mutableStateOf((device?.modules ?: 1).toString()) }
    var poles by remember(device?.id) { mutableStateOf(device?.poles ?: "1") }
    var curve by remember(device?.id) { mutableStateOf(device?.curve ?: "C") }
    var breaking by remember(device?.id) { mutableStateOf(device?.breaking ?: "6") }
    var diffType by remember(device?.id) { mutableStateOf(device?.diffType ?: "A") }
    var residual by remember(device?.id) { mutableStateOf(device?.residual ?: "30") }
    var line by remember(device?.id) { mutableStateOf(device?.line ?: "") }
    var topTerminalLabels by remember(device?.id) {
        mutableStateOf(device?.terminalLabelsTop?.joinToString(", ") ?: "")
    }
    var bottomTerminalLabels by remember(device?.id) {
        mutableStateOf(device?.terminalLabelsBottom?.joinToString(", ") ?: "")
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (device == null) "Добавить аппарат" else "Изменить аппарат") },
        text = {
            Column(Modifier.heightIn(max = 620.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(7.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("Название") }, singleLine = true)
                OutlinedTextField(type, { type = it }, label = { Text("Тип аппарата") }, singleLine = true)
                OutlinedTextField(manufacturer, { manufacturer = it }, label = { Text("Производитель") }, singleLine = true)
                OutlinedTextField(model, { model = it }, label = { Text("Модель / типовой код") }, singleLine = true)
                OutlinedTextField(series, { series = it.take(80) }, label = { Text("Серия") }, singleLine = true)
                OutlinedTextField(article, { article = it.take(50) }, label = { Text("Артикул производителя") }, singleLine = true)
                OutlinedTextField(ratedVoltage, { ratedVoltage = it.take(40) }, label = { Text("Номинальное напряжение") }, singleLine = true)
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
                Divider()
                Text("ГАБАРИТЫ И ИСТОЧНИК ДАННЫХ", color = MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(widthMm, { widthMm = it.filter { ch -> ch.isDigit() || ch == '.' || ch == ',' }.take(8) },
                        Modifier.weight(1f), label = { Text("Ширина, мм") }, singleLine = true)
                    OutlinedTextField(heightMm, { heightMm = it.filter { ch -> ch.isDigit() || ch == '.' || ch == ',' }.take(8) },
                        Modifier.weight(1f), label = { Text("Высота, мм") }, singleLine = true)
                    OutlinedTextField(depthMm, { depthMm = it.filter { ch -> ch.isDigit() || ch == '.' || ch == ',' }.take(8) },
                        Modifier.weight(1f), label = { Text("Глубина, мм") }, singleLine = true)
                }
                OutlinedTextField(dimensionNote, { dimensionNote = it.take(180) },
                    label = { Text("Примечание к габаритам") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(sourceName, { sourceName = it.take(180) },
                    label = { Text("Документ / источник") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(sourceUrl, { sourceUrl = it.take(500) },
                    label = { Text("Ссылка на каталог / паспорт") }, modifier = Modifier.fillMaxWidth())
                if (device?.catalogVerified == true) {
                    Text("Карточка была загружена из каталога производителя. Если изменить артикул или технические характеристики, отметка проверки будет снята.",
                        color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall)
                }
                Divider()
                Text("ОБОЗНАЧЕНИЯ КЛЕММ ПО ПАСПОРТУ / КОРПУСУ",
                    color = MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.labelMedium)
                OutlinedTextField(
                    value = topTerminalLabels,
                    onValueChange = { topTerminalLabels = it.take(80) },
                    label = { Text("Сверху · слева направо") },
                    placeholder = { Text("Например: 1, 3, 5, N") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = bottomTerminalLabels,
                    onValueChange = { bottomTerminalLabels = it.take(80) },
                    label = { Text("Снизу · слева направо") },
                    placeholder = { Text("Например: 2, 4, 6, N") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Text("Вводи надписи вручную через запятую в порядке расположения клемм. Пустое поле оставляет обозначения «Клемма 1», «Клемма 2» и т. д. Приложение не определяет клеммы по модели автоматически.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("Параметры вводятся вручную. Проверка правильности выбора аппарата ещё не реализована.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val modules = width.toIntOrNull()?.coerceIn(1, MODULES_PER_ROW) ?: 1
                val parsedWidth = widthMm.replace(',', '.').toFloatOrNull()?.coerceIn(0f, 500f) ?: 0f
                val parsedHeight = heightMm.replace(',', '.').toFloatOrNull()?.coerceIn(0f, 500f) ?: 0f
                val parsedDepth = depthMm.replace(',', '.').toFloatOrNull()?.coerceIn(0f, 500f) ?: 0f
                val catalogueFieldsUnchanged = device != null && device.catalogVerified &&
                    manufacturer == device.manufacturer &&
                    model == device.model &&
                    type == device.type &&
                    series == device.series &&
                    article == device.article &&
                    current == device.current &&
                    modules == device.modules &&
                    poles == device.poles &&
                    curve == device.curve &&
                    breaking == device.breaking &&
                    diffType == device.diffType &&
                    residual == device.residual &&
                    ratedVoltage == device.ratedVoltage &&
                    parsedWidth == device.widthMm &&
                    parsedHeight == device.heightMm &&
                    parsedDepth == device.depthMm &&
                    dimensionNote == device.dimensionNote &&
                    sourceName == device.sourceName &&
                    sourceUrl == device.sourceUrl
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
                    start = device?.start ?: 0,
                    terminalLabelsTop = parseTerminalLabelsInput(topTerminalLabels),
                    terminalLabelsBottom = parseTerminalLabelsInput(bottomTerminalLabels),
                    series = series,
                    article = article,
                    ratedVoltage = ratedVoltage,
                    widthMm = parsedWidth,
                    heightMm = parsedHeight,
                    depthMm = parsedDepth,
                    dimensionNote = dimensionNote,
                    sourceName = sourceName,
                    sourceUrl = sourceUrl,
                    catalogVerified = catalogueFieldsUnchanged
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
                                val baseElement = when (wall) {
                                    "Север" -> PlanElement(nextElementId(), x, 0f, selected, wall)
                                    "Юг" -> PlanElement(nextElementId(), x, 1f, selected, wall)
                                    "Запад" -> PlanElement(nextElementId(), 0f, y, selected, wall)
                                    else -> PlanElement(nextElementId(), 1f, y, selected, wall)
                                }
                                val element = baseElement.copy(
                                    openingWidthM = if (selected == "Дверь") 0.84f else 1.20f,
                                    openingHeightM = if (selected == "Дверь") 2.05f else 1.20f,
                                    sillHeightM = if (selected == "Дверь") 0f else 0.85f
                                )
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
                    val pixelsPerMeter = if (element.wall == "Север" || element.wall == "Юг")
                        rect.width / plan.width else rect.height / plan.height
                    val half = (element.openingWidthM * pixelsPerMeter / 2f)
                        .coerceIn(8f, minOf(rect.width, rect.height) * 0.24f)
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
            if (element.type == "Дверь" || element.type == "Окно") {
                OpeningElementEditor(
                    element = element,
                    onApply = { edited ->
                        updateRoom(plan.copy(elements = plan.elements.map {
                            if (it.id == edited.id) edited else it
                        }))
                    },
                    onDelete = {
                        updateRoom(plan.copy(
                            elements = plan.elements.filterNot { it.id == element.id },
                            cables = plan.cables.filterNot {
                                it.fromElementId == element.id || it.toElementId == element.id
                            }
                        ))
                    }
                )
            } else {
                Card(Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        val location = if (element.wall.isNotBlank()) " · стена " + element.wall
                            else " · " + (element.x * plan.width).formatMeters() + " м, " +
                                (element.y * plan.height).formatMeters() + " м"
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
        }

        Text("Длины рассчитаны по геометрии нарисованной линии на плане. Не учитываются вертикальные подъёмы/спуски, запас кабеля, обход препятствий и фактический способ прокладки. Марка и сечение — введённые пользователем значения; электротехническая допустимость не проверяется. Не используй ведомость как основание для покупки и монтажа без проверки специалистом.",
            color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
    }
}


@Composable
private fun OpeningElementEditor(
    element: PlanElement,
    onApply: (PlanElement) -> Unit,
    onDelete: () -> Unit
) {
    val isDoor = element.type == "Дверь"
    var widthText by remember(element.id, element.openingWidthM) {
        mutableStateOf(element.openingWidthM.toString())
    }
    var heightText by remember(element.id, element.openingHeightM) {
        mutableStateOf(element.openingHeightM.toString())
    }
    var sillText by remember(element.id, element.sillHeightM) {
        mutableStateOf(element.sillHeightM.toString())
    }
    var error by remember(element.id) { mutableStateOf("") }

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(element.type, fontWeight = FontWeight.SemiBold)
                    Text("Стена: " + element.wall,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                TextButton(onClick = onDelete) { Text("Удалить") }
            }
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
                    label = { Text("Высота, м") },
                    singleLine = true
                )
            }
            if (!isDoor) {
                OutlinedTextField(
                    value = sillText,
                    onValueChange = { sillText = it.filter { ch -> ch.isDigit() || ch == '.' || ch == ',' } },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Высота подоконника от пола, м") },
                    singleLine = true
                )
            }
            Button(onClick = {
                val width = widthText.replace(',', '.').toFloatOrNull()
                val height = heightText.replace(',', '.').toFloatOrNull()
                val sill = if (isDoor) 0f else sillText.replace(',', '.').toFloatOrNull()
                if (width == null || height == null || sill == null ||
                    !width.isFinite() || !height.isFinite() || !sill.isFinite() ||
                    width !in 0.35f..3f ||
                    height !in (if (isDoor) 1.4f..3.2f else 0.3f..2.8f) ||
                    sill !in 0f..2.5f || (!isDoor && sill + height > 3.5f)
                ) {
                    error = "Проверь размеры: ширина 0,35–3 м; высота двери 1,4–3,2 м, окна 0,3–2,8 м; верх окна не выше 3,5 м."
                } else {
                    error = ""
                    onApply(element.copy(
                        openingWidthM = width,
                        openingHeightM = height,
                        sillHeightM = sill
                    ))
                }
            }, modifier = Modifier.fillMaxWidth()) {
                Text("Сохранить размеры проёма")
            }
            if (error.isNotBlank()) {
                Text(error, color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.labelSmall)
            }
        }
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



private fun panelConnectionJournalCsv(
    devices: List<Device>,
    busConfiguration: BusConfiguration,
    connections: List<PanelConnection>
): String {
    val rows = mutableListOf(
        listOf("№", "ID связи", "Маркировка / назначение", "Откуда · аппарат", "Сторона", "Клемма откуда",
            "Куда · назначение с клеммой", "Проводник", "Сечение", "Замечания")
    )
    val warnings = panelConnectionWarnings(devices, busConfiguration, connections)
    connections.forEachIndexed { index, connection ->
        val from = devices.firstOrNull { it.id == connection.fromDeviceId }
        val fromName = from?.let { "Q${it.id} · ${it.name}" } ?: "Аппарат не найден"
        val to = devices.firstOrNull { it.id == connection.toDeviceId }
        val destination = if (connection.toKind == "Шина") {
            "Шина ${connection.busbar}"
        } else {
            to?.let { "Q${it.id} · ${it.name}" } ?: "Аппарат не найден"
        }
        val destinationSide = if (connection.toKind == "Аппарат") connection.toSide else ""
        val ownWarnings = warnings.filter { it.startsWith("Соединение #${connection.id}:") }
            .joinToString(" | ")
        rows.add(listOf(
            (index + 1).toString(),
            connection.id.toString(),
            connection.label,
            fromName,
            connection.fromSide,
            terminalLabelFor(from, connection.fromSide, connection.fromTerminal),
            if (connection.toKind == "Аппарат")
                "$destination · ${destinationSide.lowercase()} · ${terminalLabelFor(to, destinationSide, connection.toTerminal)}"
            else destination,
            connection.conductor,
            connection.crossSection,
            ownWarnings
        ))
    }
    val commonWarnings = warnings.filterNot { it.startsWith("Соединение #") }
    if (commonWarnings.isNotEmpty()) {
        rows.add(listOf("ОБЩИЕ ЗАМЕЧАНИЯ", "", "", "", "", "", "", "", "",
            commonWarnings.joinToString(" | ")))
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
    var cameraPitch by remember { mutableFloatStateOf(38f) }
    var wallHeight by remember { mutableFloatStateOf(2.7f) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var showWalls by remember { mutableStateOf(true) }
    var showRoutes by remember { mutableStateOf(true) }
    val rooms = apartment.rooms

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("3D-МОДЕЛЬ ЭЛЕКТРОМОНТАЖА",
                color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.labelLarge)
            Text("Объём квартиры, проёмы, настенные электроустройства и трассы на высоте. Перетаскивай модель пальцем для поворота.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Canvas(
                Modifier.fillMaxWidth().height(370.dp)
                    .background(Color(0xFF111C27), RoundedCornerShape(10.dp))
                    .pointerInput(Unit) {
                        detectDragGestures { change, dragAmount ->
                            change.consume()
                            cameraAngle = (cameraAngle + dragAmount.x * 0.48f + 360f) % 360f
                            cameraPitch = (cameraPitch - dragAmount.y * 0.18f).coerceIn(22f, 62f)
                        }
                    }
            ) {
                if (rooms.isNotEmpty()) {
                    val minWorldX = rooms.minOf { it.positionX }
                    val maxWorldX = rooms.maxOf { it.positionX + it.width }
                    val minWorldY = rooms.minOf { it.positionY }
                    val maxWorldY = rooms.maxOf { it.positionY + it.height }
                    val centerWorldX = (minWorldX + maxWorldX) / 2f
                    val centerWorldY = (minWorldY + maxWorldY) / 2f
                    val worldSpan = maxOf(maxWorldX - minWorldX, maxWorldY - minWorldY, 1f)
                    val cameraDistance = worldSpan * 3.2f + 4f
                    val yaw = cameraAngle * (Math.PI.toFloat() / 180f)
                    val pitch = cameraPitch * (Math.PI.toFloat() / 180f)
                    val cosYaw = kotlin.math.cos(yaw)
                    val sinYaw = kotlin.math.sin(yaw)
                    val cosPitch = kotlin.math.cos(pitch)
                    val sinPitch = kotlin.math.sin(pitch)

                    fun rawPoint(x: Float, y: Float, z: Float): Offset {
                        val dx = x - centerWorldX
                        val dy = y - centerWorldY
                        val horizontal = dx * cosYaw - dy * sinYaw
                        val depth = dx * sinYaw + dy * cosYaw
                        val perspective = cameraDistance /
                            (cameraDistance + depth * 0.18f - z * 0.10f).coerceAtLeast(cameraDistance * 0.55f)
                        val vertical = depth * sinPitch - z * cosPitch
                        return Offset(horizontal * perspective, vertical * perspective)
                    }

                    val bounds = buildList {
                        rooms.forEach { room ->
                            val x0 = room.positionX
                            val y0 = room.positionY
                            val x1 = x0 + room.width
                            val y1 = y0 + room.height
                            listOf(Offset(x0, y0), Offset(x1, y0), Offset(x1, y1), Offset(x0, y1))
                                .forEach { corner ->
                                    add(rawPoint(corner.x, corner.y, 0f))
                                    add(rawPoint(corner.x, corner.y, wallHeight))
                                }
                        }
                    }
                    val minX = bounds.minOf { it.x }
                    val maxX = bounds.maxOf { it.x }
                    val minY = bounds.minOf { it.y }
                    val maxY = bounds.maxOf { it.y }
                    val spanX = (maxX - minX).coerceAtLeast(0.1f)
                    val spanY = (maxY - minY).coerceAtLeast(0.1f)
                    val margin = 28f
                    val scale = minOf(
                        (size.width - margin * 2f).coerceAtLeast(1f) / spanX,
                        (size.height - margin * 2f).coerceAtLeast(1f) / spanY
                    ) * zoom
                    val shiftX = (size.width - spanX * scale) / 2f - minX * scale
                    val shiftY = (size.height - spanY * scale) / 2f - minY * scale

                    fun project(x: Float, y: Float, z: Float = 0f): Offset {
                        val p = rawPoint(x, y, z)
                        return Offset(p.x * scale + shiftX, p.y * scale + shiftY)
                    }

                    fun wallPoint(room: RoomPlan, side: String, t: Float, z: Float): Triple<Float, Float, Float> {
                        val x0 = room.positionX
                        val y0 = room.positionY
                        return when (side) {
                            "Север" -> Triple(x0 + t * room.width, y0, z)
                            "Юг" -> Triple(x0 + t * room.width, y0 + room.height, z)
                            "Запад" -> Triple(x0, y0 + t * room.height, z)
                            else -> Triple(x0 + room.width, y0 + t * room.height, z)
                        }
                    }

                    fun drawWallFace(
                        room: RoomPlan,
                        side: String,
                        t0: Float,
                        t1: Float,
                        z0: Float,
                        z1: Float,
                        fill: Color = Color(0xFF607D91).copy(alpha = 0.83f)
                    ) {
                        if (t1 - t0 < 0.002f || z1 - z0 < 0.005f) return
                        val a = wallPoint(room, side, t0, z0)
                        val b = wallPoint(room, side, t1, z0)
                        val c = wallPoint(room, side, t1, z1)
                        val d = wallPoint(room, side, t0, z1)
                        val p = Path().apply {
                            moveTo(project(a.first, a.second, a.third).x, project(a.first, a.second, a.third).y)
                            lineTo(project(b.first, b.second, b.third).x, project(b.first, b.second, b.third).y)
                            lineTo(project(c.first, c.second, c.third).x, project(c.first, c.second, c.third).y)
                            lineTo(project(d.first, d.second, d.third).x, project(d.first, d.second, d.third).y)
                            close()
                        }
                        drawPath(p, fill)
                        drawPath(p, Color(0xFFB7CFDE).copy(alpha = 0.88f),
                            style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.15f))
                    }

                    fun nearestWall(room: RoomPlan, element: PlanElement): String {
                        if (element.wall in listOf("Север", "Юг", "Запад", "Восток")) return element.wall
                        val distances = listOf(
                            element.y * room.height to "Север",
                            (1f - element.y) * room.height to "Юг",
                            element.x * room.width to "Запад",
                            (1f - element.x) * room.width to "Восток"
                        )
                        return distances.minBy { it.first }.second
                    }

                    fun mountedPoint(room: RoomPlan, element: PlanElement): Triple<Float, Float, Float> {
                        val side = nearestWall(room, element)
                        val t = if (side == "Север" || side == "Юг") element.x else element.y
                        val z = when (element.type) {
                            "Розетка" -> 0.30f
                            "Выключатель" -> 0.98f
                            "Светильник" -> (wallHeight - 0.08f).coerceAtLeast(1.9f)
                            "Коробка" -> (wallHeight - 0.30f).coerceAtLeast(1.8f)
                            else -> 0.1f
                        }
                        return wallPoint(room, side, t.coerceIn(0f, 1f), z)
                    }

                    // Floor plates and a metric grid make room geometry easier to read.
                    rooms.forEach { room ->
                        val floor = Path().apply {
                            val pts = listOf(
                                project(room.positionX, room.positionY),
                                project(room.positionX + room.width, room.positionY),
                                project(room.positionX + room.width, room.positionY + room.height),
                                project(room.positionX, room.positionY + room.height)
                            )
                            moveTo(pts[0].x, pts[0].y)
                            pts.drop(1).forEach { lineTo(it.x, it.y) }
                            close()
                        }
                        drawPath(floor, Color(0xFF263F50))
                        drawPath(floor, Color(0xFF8DAFC3),
                            style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.4f))
                        var gx = 0f
                        while (gx <= room.width + 0.001f) {
                            drawLine(Color(0xFF7893A5).copy(alpha = 0.18f),
                                project(room.positionX + gx, room.positionY),
                                project(room.positionX + gx, room.positionY + room.height), 0.8f)
                            gx += 0.5f
                        }
                        var gy = 0f
                        while (gy <= room.height + 0.001f) {
                            drawLine(Color(0xFF7893A5).copy(alpha = 0.18f),
                                project(room.positionX, room.positionY + gy),
                                project(room.positionX + room.width, room.positionY + gy), 0.8f)
                            gy += 0.5f
                        }
                    }

                    // Wall faces are split around doors and windows; opening dimensions are schematic defaults.
                    if (showWalls) {
                        rooms.forEach { room ->
                            listOf("Север", "Восток", "Юг", "Запад").forEach { side ->
                                val edgeLength = if (side == "Север" || side == "Юг") room.width else room.height
                                val openings = room.elements
                                    .filter { (it.type == "Дверь" || it.type == "Окно") && nearestWall(room, it) == side }
                                    .sortedBy { if (side == "Север" || side == "Юг") it.x else it.y }
                                var cursor = 0f
                                openings.forEach { opening ->
                                    val center = (if (side == "Север" || side == "Юг") opening.x else opening.y)
                                        .coerceIn(0f, 1f)
                                    val half = (opening.openingWidthM / edgeLength.coerceAtLeast(0.1f) / 2f)
                                        .coerceAtMost(0.45f)
                                    val from = (center - half).coerceAtLeast(0f)
                                    val to = (center + half).coerceAtMost(1f)
                                    if (from > cursor) drawWallFace(room, side, cursor, from, 0f, wallHeight)
                                    val openingBottom: Float
                                    val openingTop: Float
                                    if (opening.type == "Дверь") {
                                        openingBottom = 0f
                                        openingTop = opening.openingHeightM.coerceIn(0.5f, wallHeight)
                                        drawWallFace(room, side, from, to, openingTop, wallHeight)
                                    } else {
                                        openingBottom = opening.sillHeightM.coerceIn(0f, wallHeight - 0.1f)
                                        openingTop = (openingBottom + opening.openingHeightM)
                                            .coerceIn(openingBottom + 0.1f, wallHeight)
                                        drawWallFace(room, side, from, to, 0f, openingBottom)
                                        drawWallFace(room, side, from, to, openingTop, wallHeight)
                                        drawWallFace(room, side, from, to, openingBottom, openingTop,
                                            Color(0xFF65B9D8).copy(alpha = 0.22f))
                                    }
                                    val lowerLeft = wallPoint(room, side, from, openingBottom)
                                    val lowerRight = wallPoint(room, side, to, openingBottom)
                                    val upperLeft = wallPoint(room, side, from, openingTop)
                                    val upperRight = wallPoint(room, side, to, openingTop)
                                    drawLine(Color(0xFFE3B878), project(lowerLeft.first, lowerLeft.second, lowerLeft.third),
                                        project(upperLeft.first, upperLeft.second, upperLeft.third), 2f)
                                    drawLine(Color(0xFFE3B878), project(lowerRight.first, lowerRight.second, lowerRight.third),
                                        project(upperRight.first, upperRight.second, upperRight.third), 2f)
                                    cursor = maxOf(cursor, to)
                                }
                                if (cursor < 1f) drawWallFace(room, side, cursor, 1f, 0f, wallHeight)
                            }
                        }
                    }

                    // Cable routes rise from devices to the ceiling zone and follow saved plan waypoints.
                    if (showRoutes) {
                        val cablePalette = listOf(
                            Color(0xFF39C5F0), Color(0xFFFFB74D), Color(0xFFB69CFF),
                            Color(0xFF61D5A5), Color(0xFFFF7F91), Color(0xFFE7D36B)
                        )
                        rooms.forEach { room ->
                            room.cables.forEachIndexed { index, cable ->
                                val from = room.elements.firstOrNull { it.id == cable.fromElementId }
                                val to = room.elements.firstOrNull { it.id == cable.toElementId }
                                if (from != null && to != null) {
                                    val a = mountedPoint(room, from)
                                    val b = mountedPoint(room, to)
                                    val routeZ = (wallHeight - 0.22f).coerceAtLeast(1.85f)
                                    val points = buildList {
                                        add(project(a.first, a.second, a.third))
                                        add(project(a.first, a.second, routeZ))
                                        cable.routePoints.forEach { point ->
                                            add(project(room.positionX + point.x * room.width,
                                                room.positionY + point.y * room.height, routeZ))
                                        }
                                        add(project(b.first, b.second, routeZ))
                                        add(project(b.first, b.second, b.third))
                                    }
                                    val color = cablePalette[index % cablePalette.size]
                                    points.zipWithNext().forEach { (p1, p2) ->
                                        drawLine(Color.Black.copy(alpha = 0.42f), p1, p2, 6f)
                                        drawLine(color, p1, p2, 2.8f)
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
                                val a = mountedPoint(fromRoom, from)
                                val b = mountedPoint(toRoom, to)
                                val routeZ = (wallHeight - 0.20f).coerceAtLeast(1.85f)
                                val points = listOf(
                                    project(a.first, a.second, a.third),
                                    project(a.first, a.second, routeZ),
                                    project(b.first, b.second, routeZ),
                                    project(b.first, b.second, b.third)
                                )
                                val color = if (cable.routeKind.contains("Стояк", ignoreCase = true))
                                    Color(0xFFFFA64F) else Color(0xFF69D8A7)
                                points.zipWithNext().forEach { (p1, p2) ->
                                    drawLine(Color.Black.copy(alpha = 0.42f), p1, p2, 7f)
                                    drawLine(color, p1, p2, 3.2f)
                                }
                            }
                        }
                    }

                    // Wall-mounted symbols are drawn as small 3D device plates.
                    rooms.forEach { room ->
                        room.elements.forEach { element ->
                            if (element.type != "Дверь" && element.type != "Окно") {
                                val p3 = mountedPoint(room, element)
                                val point = project(p3.first, p3.second, p3.third)
                                val color = when (element.type) {
                                    "Розетка" -> Color(0xFF55C8F3)
                                    "Выключатель" -> Color(0xFFFFC45B)
                                    "Светильник" -> Color(0xFFFFE58A)
                                    else -> Color(0xFF70D7AA)
                                }
                                if (element.type == "Светильник") {
                                    drawCircle(color.copy(alpha = 0.18f), 13f, point)
                                    drawCircle(color, 6.5f, point)
                                    drawLine(Color.White, point + Offset(-9f, 0f), point + Offset(9f, 0f), 1.4f)
                                    drawLine(Color.White, point + Offset(0f, -9f), point + Offset(0f, 9f), 1.4f)
                                } else {
                                    drawRoundRect(Color(0xFF10202B), topLeft = point + Offset(-6.5f, -8f),
                                        size = Size(13f, 16f),
                                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(2f))
                                    drawRoundRect(color, topLeft = point + Offset(-5f, -6.5f),
                                        size = Size(10f, 13f),
                                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(2f))
                                    drawCircle(Color.White, 1.6f, point)
                                }
                            }
                        }
                        val label = project(room.positionX + room.width / 2f,
                            room.positionY + room.height / 2f, 0.04f)
                        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                            color = android.graphics.Color.WHITE
                            textSize = 12f
                            textAlign = android.graphics.Paint.Align.CENTER
                            typeface = android.graphics.Typeface.create(
                                android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD)
                        }
                        drawContext.canvas.nativeCanvas.drawText(room.name.take(18), label.x, label.y, paint)
                    }

                    val hintPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                        color = android.graphics.Color.rgb(194, 214, 226)
                        textSize = 10f
                    }
                    drawContext.canvas.nativeCanvas.drawText(
                        "ЭСКИЗ · ГЕОМЕТРИЯ ПО РАЗМЕРАМ ПРОЕКТА",
                        12f, size.height - 12f, hintPaint
                    )
                } else {
                    drawContext.canvas.nativeCanvas.drawText(
                        "Добавь комнаты на вкладке «План»",
                        18f, size.height / 2f,
                        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                            color = android.graphics.Color.WHITE
                            textSize = 14f
                        }
                    )
                }
            }

            Text("Поворот камеры · " + cameraAngle.roundToInt() + "°")
            Slider(value = cameraAngle, onValueChange = { cameraAngle = it }, valueRange = 0f..360f)
            Text("Наклон камеры · " + cameraPitch.roundToInt() + "°")
            Slider(value = cameraPitch, onValueChange = { cameraPitch = it }, valueRange = 22f..62f)
            Text("Высота стен · " + wallHeight + " м")
            Slider(value = wallHeight, onValueChange = { wallHeight = it }, valueRange = 2.2f..3.5f)
            Text("Масштаб")
            Slider(value = zoom, onValueChange = { zoom = it }, valueRange = 0.7f..1.5f)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = showWalls, onCheckedChange = { showWalls = it })
                Text("Стены", style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.width(14.dp))
                Checkbox(checked = showRoutes, onCheckedChange = { showRoutes = it })
                Text("Кабельные трассы", style = MaterialTheme.typography.bodySmall)
            }
            Text("Размеры дверей и окон задаются на вкладке «План» и сохраняются в проекте. Положение трасс и устройств на высоте остаётся визуальной моделью, а не исполнительной схемой или проверкой монтажа.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error)
        }
    }
}

private fun terminalCountFor(device: Device): Int {
    val polesText = device.poles.trim().uppercase()
    val basePoles = Regex("""\d+""").find(polesText)?.value?.toIntOrNull()
    val count = when {
        polesText.contains("+N") -> (basePoles ?: 1) + 1
        basePoles != null -> basePoles
        else -> device.modules
    }
    return count.coerceIn(1, 4)
}

@Composable
private fun Panel3DPreview(
    devices: List<Device>,
    busConfiguration: BusConfiguration,
    onBusConfigurationChange: (BusConfiguration) -> Unit,
    connections: List<PanelConnection>
) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Text("3D-МОДЕЛЬ ЭЛЕКТРОЩИТА",
                color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.labelLarge)
            Text("Аппараты различаются по типу и числу полюсов. Верхние и нижние клеммы показаны для каждого полюса; заданные вручную проводники соединяют выбранные клеммы и шины.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Canvas(Modifier.fillMaxWidth().height(300.dp)
                .background(Color(0xFF111C27), RoundedCornerShape(10.dp))) {
                val unit = (size.height / 300f).coerceIn(1f, 2.4f)
                val panelWidth = minOf(size.width - 30f, 430f * unit)
                val panelHeight = 270f * unit
                val left = (size.width - panelWidth) / 2f
                val top = (size.height - panelHeight) / 2f + 10f * unit
                val right = left + panelWidth
                val bottom = top + panelHeight
                val topFace = Path().apply {
                    moveTo(left, top)
                    lineTo(left + 12f * unit, top - 8f * unit)
                    lineTo(right + 12f * unit, top - 8f * unit)
                    lineTo(right, top)
                    close()
                }
                val sideFace = Path().apply {
                    moveTo(right, top)
                    lineTo(right + 12f * unit, top - 8f * unit)
                    lineTo(right + 12f * unit, bottom - 8f * unit)
                    lineTo(right, bottom)
                    close()
                }
                drawPath(topFace, Color(0xFF536676))
                drawPath(sideFace, Color(0xFF263642))
                drawRoundRect(Color(0xFF0A1118), topLeft = Offset(left, top),
                    size = Size(panelWidth, panelHeight),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(7f * unit))
                drawRoundRect(Color(0xFF344A5A), topLeft = Offset(left + 7f * unit, top + 8f * unit),
                    size = Size(panelWidth - 14f * unit, panelHeight - 16f * unit),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(4f * unit))
                drawRoundRect(Color(0xFF17232D), topLeft = Offset(left + 16f * unit, top + 28f * unit),
                    size = Size(panelWidth - 32f * unit, 232f * unit),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(3f * unit))
                val innerLeft = left + 24f * unit
                val innerWidth = panelWidth - 48f * unit
                val moduleWidth = innerWidth / MODULES_PER_ROW
                val rowYs = listOf(top + 48f * unit, top + 122f * unit)

                fun drawTerminal(x: Float, y: Float) {
                    drawCircle(Color(0xFF101820), 4.2f * unit, Offset(x, y))
                    drawCircle(Color(0xFFD8E1E6), 3.2f * unit, Offset(x, y))
                    drawLine(Color(0xFF596B76),
                        Offset(x - 1.8f * unit, y),
                        Offset(x + 1.8f * unit, y), 0.9f * unit)
                }

                rowYs.forEachIndexed { rowIndex, y ->
                    drawRoundRect(Color(0xFF8999A5), topLeft = Offset(innerLeft - 3f * unit, y + 49f * unit),
                        size = Size(innerWidth + 6f * unit, 5f * unit),
                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(2f * unit))
                    drawRoundRect(Color(0xFF536574), topLeft = Offset(innerLeft - 3f * unit, y + 47f * unit),
                        size = Size(innerWidth + 6f * unit, 2f * unit),
                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(unit))
                    repeat(MODULES_PER_ROW) { slot ->
                        val x = innerLeft + slot * moduleWidth
                        drawRect(Color(0xFF293B48), topLeft = Offset(x, y),
                            size = Size(moduleWidth - unit, 43f * unit))
                        drawRect(Color(0xFF425765), topLeft = Offset(x, y),
                            size = Size(moduleWidth - unit, 43f * unit),
                            style = androidx.compose.ui.graphics.drawscope.Stroke(width = 0.6f * unit))
                    }

                    devices.filter { it.row == rowIndex }.sortedBy { it.start }.forEach { device ->
                        val x = innerLeft + device.start * moduleWidth
                        val width = moduleWidth * device.modules - 1.5f * unit
                        val type = device.type.lowercase()
                        val isRcd = type.contains("узо")
                        val isRcbo = type.contains("диф")
                        val isSurge = type.contains("узип") || type.contains("уздп")
                        val bodyColor = when {
                            isRcd -> Color(0xFF287C70)
                            isRcbo -> Color(0xFF906A36)
                            isSurge -> Color(0xFF765F9A)
                            else -> Color(0xFF3B718F)
                        }
                        val poles = terminalCountFor(device)
                        val blockSide = Path().apply {
                            moveTo(x + 2f * unit, y + 4f * unit)
                            lineTo(x + 7f * unit, y)
                            lineTo(x + width + 5f * unit, y)
                            lineTo(x + width, y + 4f * unit)
                            close()
                        }
                        drawPath(blockSide, Color(0xFF9AAAB5))
                        drawRoundRect(Color(0xFF0B151D), topLeft = Offset(x + unit, y + 4f * unit),
                            size = Size(width, 39f * unit),
                            cornerRadius = androidx.compose.ui.geometry.CornerRadius(2f * unit))
                        drawRoundRect(bodyColor, topLeft = Offset(x + 2.5f * unit, y + 5f * unit),
                            size = Size((width - 3f * unit).coerceAtLeast(4f * unit), 36f * unit),
                            cornerRadius = androidx.compose.ui.geometry.CornerRadius(2f * unit))

                        // Schematic terminal screws: one pair per entered pole.
                        val terminalInset = minOf(6f * unit, width * 0.18f)
                        val terminalSpan = (width - terminalInset * 2f).coerceAtLeast(0f)
                        for (terminal in 0 until poles) {
                            val tx = if (poles == 1) x + width / 2f
                                else x + terminalInset + terminalSpan * terminal / (poles - 1).toFloat()
                            drawTerminal(tx, y + 3.5f * unit)
                            drawTerminal(tx, y + 40.5f * unit)
                        }

                        val toggleWidth = minOf(11f * unit, (width - 8f * unit).coerceAtLeast(4f * unit))
                        drawRoundRect(Color(0xFFE1E7E9),
                            topLeft = Offset(x + width / 2f - toggleWidth / 2f, y + 16f * unit),
                            size = Size(toggleWidth, 14f * unit),
                            cornerRadius = androidx.compose.ui.geometry.CornerRadius(2f * unit))
                        drawCircle(Color(0xFF65D58B), 2f * unit,
                            Offset(x + width - 6f * unit, y + 10f * unit))

                        val textPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                            color = android.graphics.Color.WHITE
                            textSize = 7f * unit
                            textAlign = android.graphics.Paint.Align.CENTER
                            typeface = android.graphics.Typeface.DEFAULT_BOLD
                        }
                        drawContext.canvas.nativeCanvas.drawText("Q" + device.id,
                            x + width / 2f, y + 13f * unit, textPaint)
                        if (isRcd || isRcbo) {
                            drawCircle(Color(0xFFFFE08A), 2.5f * unit,
                                Offset(x + width - 7f * unit, y + 29f * unit))
                            textPaint.textSize = 5.5f * unit
                            drawContext.canvas.nativeCanvas.drawText("T",
                                x + width - 7f * unit, y + 31f * unit, textPaint)
                        } else {
                            textPaint.textSize = 5.5f * unit
                            drawContext.canvas.nativeCanvas.drawText(
                                (device.curve + device.current).take(7),
                                x + width / 2f, y + 35f * unit, textPaint
                            )
                        }
                    }
                }

                val enabledBusbars = buildList {
                    if (busConfiguration.showN) add("N" to Color(0xFF4F9ED8))
                    if (busConfiguration.showPe) add("PE" to Color(0xFFB7C94A))
                    if (busConfiguration.showPen) add("PEN" to Color(0xFFC9A85B))
                }
                val busStartY = top + 195f * unit
                enabledBusbars.forEachIndexed { index, item ->
                    val y = busStartY + index * 17f * unit
                    drawRoundRect(Color(0xFF3B4D59),
                        topLeft = Offset(innerLeft + 5f * unit, y - 4f * unit),
                        size = Size(innerWidth - 10f * unit, 9f * unit),
                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(3f * unit))
                    drawRoundRect(item.second,
                        topLeft = Offset(innerLeft + 42f * unit, y - 1.5f * unit),
                        size = Size(innerWidth - 58f * unit, 3f * unit),
                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(1.5f * unit))
                    val textPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                        color = android.graphics.Color.WHITE
                        textSize = 7f * unit
                        typeface = android.graphics.Typeface.DEFAULT_BOLD
                    }
                    drawContext.canvas.nativeCanvas.drawText(item.first,
                        innerLeft + 9f * unit, y + 2f * unit, textPaint)
                    var screwX = innerLeft + 48f * unit
                    while (screwX < innerLeft + innerWidth - 18f * unit) {
                        drawCircle(Color(0xFFE2E5E7), 1.5f * unit, Offset(screwX, y))
                        screwX += 18f * unit
                    }
                }


                fun terminalPoint(deviceId: Long, side: String, terminal: Int): Offset? {
                    val device = devices.firstOrNull { it.id == deviceId } ?: return null
                    val y = rowYs.getOrNull(device.row) ?: return null
                    val poleCount = terminalCountFor(device)
                    if (terminal !in 1..poleCount) return null
                    val x = innerLeft + device.start * moduleWidth
                    val width = moduleWidth * device.modules - 1.5f * unit
                    val inset = minOf(6f * unit, width * 0.18f)
                    val span = (width - inset * 2f).coerceAtLeast(0f)
                    val terminalX = if (poleCount == 1) x + width / 2f
                        else x + inset + span * (terminal - 1) / (poleCount - 1).toFloat()
                    val terminalY = if (side == "Верх") y + 3.5f * unit else y + 40.5f * unit
                    return Offset(terminalX, terminalY)
                }

                connections.forEach { connection ->
                    val startPoint = terminalPoint(
                        connection.fromDeviceId, connection.fromSide, connection.fromTerminal
                    )
                    val endPoint = if (connection.toKind == "Шина") {
                        val barIndex = enabledBusbars.indexOfFirst { it.first == connection.busbar }
                        if (barIndex < 0) null
                        else Offset(
                            innerLeft + innerWidth * 0.72f,
                            busStartY + barIndex * 17f * unit
                        )
                    } else {
                        terminalPoint(
                            connection.toDeviceId, connection.toSide, connection.toTerminal
                        )
                    }
                    if (startPoint != null && endPoint != null) {
                        val midX = (startPoint.x + endPoint.x) / 2f
                        val points = listOf(
                            startPoint,
                            Offset(midX, startPoint.y),
                            Offset(midX, endPoint.y),
                            endPoint
                        )
                        val wireColor = Color(conductorColorKey(connection.conductor))
                        points.zipWithNext().forEach { (a, b) ->
                            drawLine(Color.Black.copy(alpha = 0.58f), a, b, 5.2f * unit)
                            drawLine(wireColor, a, b, 2.5f * unit)
                        }
                        drawCircle(Color(0xFF0A1118), 4.1f * unit, startPoint)
                        drawCircle(wireColor, 2.6f * unit, startPoint)
                        drawCircle(Color(0xFF0A1118), 4.1f * unit, endPoint)
                        drawCircle(wireColor, 2.6f * unit, endPoint)
                    }
                }

                val headerPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                    color = android.graphics.Color.rgb(215, 229, 237)
                    textSize = 10f * unit
                    typeface = android.graphics.Typeface.DEFAULT_BOLD
                }
                drawContext.canvas.nativeCanvas.drawText("ЩИТ · DIN-МОДУЛИ",
                    left + 18f * unit, top + 22f * unit, headerPaint)
                val footPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                    color = android.graphics.Color.rgb(156, 178, 191)
                    textSize = 7f * unit
                }
                drawContext.canvas.nativeCanvas.drawText("РЯД 1",
                    left + 9f * unit, top + 82f * unit, footPaint)
                drawContext.canvas.nativeCanvas.drawText("РЯД 2",
                    left + 9f * unit, top + 156f * unit, footPaint)
                if (enabledBusbars.isEmpty()) {
                    drawContext.canvas.nativeCanvas.drawText("ШИНЫ НЕ ВЫБРАНЫ",
                        innerLeft + 10f * unit, top + 222f * unit, footPaint)
                }
            }

            Text("Шины, предусмотренные схемой объекта",
                style = MaterialTheme.typography.titleSmall)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(
                    checked = busConfiguration.showN,
                    onCheckedChange = { onBusConfigurationChange(busConfiguration.copy(showN = it)) }
                )
                Text("N", style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.width(10.dp))
                Checkbox(
                    checked = busConfiguration.showPe,
                    onCheckedChange = { onBusConfigurationChange(busConfiguration.copy(showPe = it)) }
                )
                Text("PE", style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.width(10.dp))
                Checkbox(
                    checked = busConfiguration.showPen,
                    onCheckedChange = { onBusConfigurationChange(busConfiguration.copy(showPen = it)) }
                )
                Text("PEN", style = MaterialTheme.typography.bodyMedium)
            }
            Text("Цветные линии — вручную заданные связи между выбранными клеммами аппаратов и шинами. Координаты клемм схематические; модель не учитывает внутреннюю конструкцию конкретного изделия, допустимость нескольких проводников в зажиме, электрические параметры и соответствие ПУЭ/ГОСТ.",
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall)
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
private fun PanelConnectionSchedule(
    devices: List<Device>,
    busConfiguration: BusConfiguration,
    connections: List<PanelConnection>
) {
    val warnings = panelConnectionWarnings(devices, busConfiguration, connections)
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Text("СХЕМА СОЕДИНЕНИЙ ЭЛЕКТРОЩИТА",
                color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.labelLarge)
            Text("Соединений: ${connections.size} · проводники L / N / PE / PEN",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (connections.isEmpty()) {
                Text("Ручные соединения ещё не созданы. Добавь их на вкладке «Щит».",
                    style = MaterialTheme.typography.bodySmall)
            } else {
                connections.forEach { connection ->
                    val from = devices.firstOrNull { it.id == connection.fromDeviceId }
                    val to = devices.firstOrNull { it.id == connection.toDeviceId }
                    val destination = if (connection.toKind == "Шина") {
                        "Шина ${connection.busbar}"
                    } else {
                        "Q${connection.toDeviceId} · ${to?.name ?: "не найден"} · ${connection.toSide.lowercase()} · ${terminalLabelFor(to, connection.toSide, connection.toTerminal)}"
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(12.dp).background(
                            Color(conductorColorKey(connection.conductor)),
                            RoundedCornerShape(3.dp)
                        ))
                        Spacer(Modifier.width(8.dp))
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(connection.label.ifBlank { "Проводник ${connection.conductor}" },
                                fontWeight = FontWeight.SemiBold)
                            Text(
                                "Q${connection.fromDeviceId} · ${from?.name ?: "не найден"} · ${connection.fromSide.lowercase()} · ${terminalLabelFor(from, connection.fromSide, connection.fromTerminal)}",
                                style = MaterialTheme.typography.bodySmall
                            )
                            Text("→ $destination",
                                style = MaterialTheme.typography.bodySmall)
                            Text("${connection.crossSection}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    Divider(color = MaterialTheme.colorScheme.outlineVariant)
                }
            }
            if (warnings.isNotEmpty()) {
                Text("Замечания: ${warnings.size}",
                    color = MaterialTheme.colorScheme.error,
                    fontWeight = FontWeight.SemiBold)
                warnings.forEach { warning ->
                    Text("• $warning", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error)
                }
            } else if (connections.isNotEmpty()) {
                Text("Логическая проверка ссылок завершена без ошибок. Схема не подтверждает электрическую безопасность и допустимость выбранных соединений.",
                    color = MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun SchemePage(
    modifier: Modifier,
    devices: List<Device>,
    apartment: ApartmentPlan,
    busConfiguration: BusConfiguration,
    panelConnections: List<PanelConnection>,
    onChange: (ApartmentPlan) -> Unit,
    onExportCableJournal: () -> Unit,
    onExportReport: () -> Unit,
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
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Документы проекта", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Сформируй единый PDF: сводка, ведомость аппаратов, кабельный журнал и журнал соединений щита.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("${devices.size} аппаратов · ${apartment.rooms.size} комнат")
                        Text("${apartment.rooms.sumOf { it.cables.size } + apartment.interRoomCables.size} кабельных линий · ${panelConnections.size} соединений",
                            style = MaterialTheme.typography.bodySmall)
                    }
                    Button(onClick = onExportReport) { Text("PDF-отчёт") }
                }
            }
        }
        Apartment3DView(apartment)
        ApartmentOverview(apartment)
        OneLineDiagram(devices, apartment)
        PanelConnectionSchedule(devices, busConfiguration, panelConnections)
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

private fun buildChatGptProjectContext(
    devices: List<Device>,
    apartmentPlan: ApartmentPlan,
    busConfiguration: BusConfiguration,
    panelConnections: List<PanelConnection>
): String = buildString {
    appendLine("Ты — технический помощник по проектированию бытовых электроустановок.")
    appendLine("Проанализируй переданные данные проекта. Не придумывай отсутствующие параметры.")
    appendLine("Отделяй подтверждённые данные от предположений. При нехватке данных задай уточняющие вопросы.")
    appendLine("Не считай эту модель проекта подтверждённой монтажной схемой и не утверждай соответствие ПУЭ/ГОСТ без расчётов и исходных данных.")
    appendLine()
    appendLine("# Данные проекта «ЭлектроПроект»")
    appendLine()
    appendLine("## Электрощит")
    if (devices.isEmpty()) {
        appendLine("Аппараты пока не добавлены.")
    } else {
        devices.take(100).forEachIndexed { index, device ->
            appendLine(
                "${index + 1}. ${device.name}; тип=${device.type}; производитель=${device.manufacturer}; " +
                    "модель=${device.model}; ток=${device.current}; ширина=${device.modules} мод.; " +
                    "полюса=${device.poles}; характеристика=${device.curve}; отключающая способность=${device.breaking}; " +
                    "тип дифзащиты=${device.diffType}; уставка=${device.residual}; линия=${device.line}; " +
                    "ряд=${device.row + 1}; позиция=${device.start + 1}; " +
                    "верхние клеммы=${device.terminalLabelsTop.joinToString(", ").ifBlank { "не заданы" }}; " +
                    "нижние клеммы=${device.terminalLabelsBottom.joinToString(", ").ifBlank { "не заданы" }}"
            )
        }
    }
    appendLine("Шины: N=${if (busConfiguration.showN) "включена" else "не показана"}, " +
        "PE=${if (busConfiguration.showPe) "включена" else "не показана"}, " +
        "PEN=${if (busConfiguration.showPen) "включена" else "не показана"}.")
    appendLine()
    appendLine("## Соединения внутри щита")
    if (panelConnections.isEmpty()) {
        appendLine("Ручные соединения пока не заданы.")
    } else {
        val byId = devices.associateBy { it.id }
        panelConnections.take(300).forEachIndexed { index, connection ->
            val from = byId[connection.fromDeviceId]?.name ?: "аппарат ID ${connection.fromDeviceId}"
            val to = if (connection.toKind == "Шина") {
                "шина ${connection.busbar}"
            } else {
                byId[connection.toDeviceId]?.name ?: "аппарат ID ${connection.toDeviceId}"
            }
            appendLine(
                "${index + 1}. ${from}, сторона ${connection.fromSide}, клемма ${connection.fromTerminal} -> " +
                    "${to}${if (connection.toKind == "Шина") "" else ", сторона ${connection.toSide}, клемма ${connection.toTerminal}"}; " +
                    "проводник=${connection.conductor}; сечение=${connection.crossSection}; маркировка=${connection.label}"
            )
        }
    }
    appendLine()
    appendLine("## План квартиры")
    if (apartmentPlan.rooms.isEmpty()) {
        appendLine("Комнаты не заданы.")
    } else {
        apartmentPlan.rooms.take(50).forEach { room ->
            appendLine("### ${room.name}: ${room.width} × ${room.height} м; координаты комнаты X=${room.positionX}, Y=${room.positionY}.")
            if (room.elements.isEmpty()) appendLine("Электроточки и проёмы не заданы.")
            room.elements.take(200).forEach { element ->
                appendLine(
                    "- Элемент ID ${element.id}: тип=${element.type}; x=${element.x}; y=${element.y}; " +
                        "стена=${element.wall.ifBlank { "не указана" }}; " +
                        "размер проёма=${element.openingWidthM} × ${element.openingHeightM} м; " +
                        "высота проёма=${element.openingHeightM} м; подоконник=${element.sillHeightM} м."
                )
            }
            if (room.cables.isEmpty()) appendLine("Кабельные линии в комнате не заданы.")
            room.cables.take(300).forEach { cable ->
                appendLine(
                    "- Линия «${cable.groupName}»: от элемента ${cable.fromElementId} к ${cable.toElementId}; " +
                        "кабель=${cable.cableType}; сечение=${cable.crossSection}; аппарат ID=${cable.deviceId ?: "не назначен"}; " +
                        "промежуточных точек маршрута=${cable.routePoints.size}."
                )
            }
        }
    }
    appendLine()
    appendLine("## Межкомнатные линии")
    if (apartmentPlan.interRoomCables.isEmpty()) {
        appendLine("Межкомнатные соединения не заданы.")
    } else {
        val roomNames = apartmentPlan.rooms.associateBy { it.id }
        apartmentPlan.interRoomCables.take(300).forEach { cable ->
            appendLine(
                "- «${cable.groupName}»: ${roomNames[cable.fromRoomId]?.name ?: cable.fromRoomId} / точка ${cable.fromElementId} -> " +
                    "${roomNames[cable.toRoomId]?.name ?: cable.toRoomId} / точка ${cable.toElementId}; " +
                    "маршрут=${cable.routeKind}; длина=${cable.estimatedLength} м; кабель=${cable.cableType}; " +
                    "сечение=${cable.crossSection}; аппарат ID=${cable.deviceId ?: "не назначен"}."
            )
        }
    }
    appendLine()
    appendLine("Важно: это сохранённые пользователем параметры и логические связи приложения. Они сами по себе не подтверждают правильность выбора аппаратов, сечений, клемм, защит и соответствие нормам.")
}

@Composable
private fun AiPage(
    modifier: Modifier,
    context: Context,
    projectId: String,
    projectName: String,
    devices: List<Device>,
    apartmentPlan: ApartmentPlan,
    busConfiguration: BusConfiguration,
    panelConnections: List<PanelConnection>
) {
    var account by remember { mutableStateOf(ChatGptPlanClient.currentAccount(context)) }
    var models by remember { mutableStateOf(emptyList<ChatGptModel>()) }
    var selectedModel by remember { mutableStateOf("") }
    var modelMenuOpen by remember { mutableStateOf(false) }
    var question by remember { mutableStateOf("") }
    var messages by remember(projectId) {
        mutableStateOf(ChatGptPlanClient.loadHistory(context, projectId))
    }
    var status by remember { mutableStateOf("") }
    var authLoading by remember { mutableStateOf(false) }
    var modelLoading by remember { mutableStateOf(false) }
    var sending by remember { mutableStateOf(false) }

    val projectContext = remember(projectName, devices, apartmentPlan, busConfiguration, panelConnections) {
        "Название проекта: " + projectName + "\n\n" +
            buildChatGptProjectContext(devices, apartmentPlan, busConfiguration, panelConnections)
    }

    LaunchedEffect(account?.clientId, account?.canUsePlan) {
        val active = account
        models = emptyList()
        selectedModel = ""
        if (active != null && active.canUsePlan) {
            modelLoading = true
            ChatGptPlanClient.loadModels(context) { result ->
                modelLoading = false
                result.onSuccess { available ->
                    models = available
                    if (available.isNotEmpty()) selectedModel = available.first().slug
                    status = if (available.isEmpty()) {
                        "OpenAI не вернул модели, доступные этому аккаунту."
                    } else {
                        "Подключение готово. Запросы используют разрешение твоего плана ChatGPT."
                    }
                }.onFailure {
                    status = it.message ?: "Не удалось получить список моделей."
                }
            }
        }
    }

    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("AI-ПОМОЩНИК", color = MaterialTheme.colorScheme.primary,
            style = MaterialTheme.typography.labelLarge)
        Text("ChatGPT прямо в приложении", style = MaterialTheme.typography.headlineSmall)

        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (account == null) {
                    Text("Подключи свой аккаунт ChatGPT. Авторизация откроется в системном браузере, затем вернётся в приложение.")
                    Text(
                        "ЭлектроПроект запросит отдельное разрешение на использование доступного лимита ChatGPT для ответов ИИ. API-ключ вводить не нужно.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Button(
                        onClick = {
                            authLoading = true
                            status = "Открываю страницу авторизации ChatGPT…"
                            ChatGptPlanClient.signIn(context) { result ->
                                authLoading = false
                                result.onSuccess {
                                    account = it
                                    status = if (it.canUsePlan) {
                                        "Аккаунт подключён. Загружаю доступные модели…"
                                    } else {
                                        "Аккаунт распознан, но разрешение на использование плана ChatGPT не выдано. Проверь согласие и доступность функции для своего тарифа."
                                    }
                                }.onFailure {
                                    status = it.message ?: "Не удалось подключить ChatGPT."
                                }
                            }
                        },
                        enabled = !authLoading,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(if (authLoading) "Ожидаю авторизацию…" else "Continue with ChatGPT")
                    }
                } else {
                    Text("Подключённый аккаунт", style = MaterialTheme.typography.titleMedium)
                    Text(account?.email?.ifBlank { "ChatGPT" } ?: "ChatGPT")
                    Text(
                        if (account?.canUsePlan == true) "Использование плана ChatGPT разрешено"
                        else "Вход выполнен, но разрешение на запросы от имени плана не выдано",
                        color = if (account?.canUsePlan == true) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = {
                            runCatching { ChatGptPlanClient.openUsageSettings(context) }
                                .onFailure { status = "Не удалось открыть настройки использования ChatGPT." }
                        }) {
                            Text("Лимиты и разрешения")
                        }
                        TextButton(
                            enabled = !authLoading && account?.canUsePlan != true,
                            onClick = {
                                authLoading = true
                                status = "Повторно запрашиваю разрешение ChatGPT…"
                                ChatGptPlanClient.signIn(context, requestConsentAgain = true) { result ->
                                    authLoading = false
                                    result.onSuccess {
                                        account = it
                                        status = if (it.canUsePlan) "Разрешение получено. Загружаю модели…"
                                        else "Разрешение на использование плана не было выдано."
                                    }.onFailure {
                                        status = it.message ?: "Повторная авторизация не удалась."
                                    }
                                }
                            }
                        ) {
                            Text("Повторить подключение")
                        }
                    }
                    TextButton(
                        enabled = !sending,
                        onClick = {
                            ChatGptPlanClient.disconnect(context) { message ->
                                account = null
                                models = emptyList()
                                selectedModel = ""
                                messages = emptyList()
                                ChatGptPlanClient.clearHistory(context, projectId)
                                status = message
                            }
                            status = "Отключаю аккаунт…"
                        }
                    ) {
                        Text("Отключить ChatGPT")
                    }
                }
            }
        }

        if (status.isNotBlank()) {
            Text(status, style = MaterialTheme.typography.bodySmall,
                color = if (status.contains("ошиб", true) || status.contains("не выдан", true) ||
                    status.contains("не удалось", true) || status.contains("лимит", true))
                    MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
        }

        if (account?.canUsePlan == true) {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Модель ChatGPT", style = MaterialTheme.typography.titleMedium)
                    if (modelLoading) {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                        Text("Получаю список моделей для подключённого аккаунта…",
                            style = MaterialTheme.typography.bodySmall)
                    } else if (models.isEmpty()) {
                        Text("Нет доступных моделей. Проверь соединение и разрешения.",
                            style = MaterialTheme.typography.bodySmall)
                        OutlinedButton(onClick = {
                            modelLoading = true
                            ChatGptPlanClient.loadModels(context) { result ->
                                modelLoading = false
                                result.onSuccess {
                                    models = it
                                    selectedModel = it.firstOrNull()?.slug.orEmpty()
                                }.onFailure { status = it.message ?: "Не удалось загрузить модели." }
                            }
                        }) {
                            Text("Обновить модели")
                        }
                    } else {
                        Box {
                            OutlinedButton(onClick = { modelMenuOpen = true }) {
                                val label = models.firstOrNull { it.slug == selectedModel }?.displayName
                                    ?: "Выбрать модель"
                                Text(label)
                            }
                            DropdownMenu(
                                expanded = modelMenuOpen,
                                onDismissRequest = { modelMenuOpen = false }
                            ) {
                                models.forEach { model ->
                                    DropdownMenuItem(
                                        text = { Text(model.displayName) },
                                        onClick = {
                                            selectedModel = model.slug
                                            modelMenuOpen = false
                                        }
                                    )
                                }
                            }
                        }
                    }
                    Text("Используется разрешение ChatGPT plan. Управлять доступом и лимитами можно в настройках ChatGPT.",
                        style = MaterialTheme.typography.bodySmall)
                }
            }
        }

        if (messages.isNotEmpty()) {
            Text("Диалог", style = MaterialTheme.typography.titleMedium)
            messages.forEach { turn ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            if (turn.role == "user") "Ты" else "ChatGPT",
                            color = MaterialTheme.colorScheme.primary,
                            style = MaterialTheme.typography.labelMedium
                        )
                        Text(turn.text.ifBlank { if (sending && turn.role == "assistant") "ChatGPT отвечает…" else "" })
                    }
                }
            }
            TextButton(
                enabled = !sending,
                onClick = {
                    messages = emptyList()
                    ChatGptPlanClient.clearHistory(context, projectId)
                }
            ) {
                Text("Очистить диалог")
            }
        }

        if (account?.canUsePlan == true) {
            Text("Вопрос по текущему проекту", style = MaterialTheme.typography.titleMedium)
            OutlinedTextField(
                value = question,
                onValueChange = { question = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Напиши сообщение ChatGPT") },
                placeholder = { Text("Например: проверь щит и укажи, какие данные нужно уточнить") },
                minLines = 2,
                maxLines = 5,
                enabled = !sending
            )
            Button(
                onClick = {
                    val prompt = question.trim().ifBlank {
                        "Проведи первичный разбор текущего проекта: перечисли, что задано, найди неполные данные и составь список проверок перед монтажом."
                    }
                    val history = (messages + ChatGptTurn("user", prompt)).takeLast(16)
                    ChatGptPlanClient.saveHistory(context, projectId, history)
                    messages = history + ChatGptTurn("assistant", "")
                    question = ""
                    sending = true
                    status = "Запрос отправлен в ChatGPT…"
                    ChatGptPlanClient.ask(
                        context = context,
                        model = selectedModel,
                        projectContext = projectContext,
                        history = history,
                        onDelta = { delta ->
                            val current = messages.toMutableList()
                            val lastIndex = current.lastIndex
                            if (lastIndex >= 0 && current[lastIndex].role == "assistant") {
                                current[lastIndex] = current[lastIndex].copy(
                                    text = current[lastIndex].text + delta
                                )
                                messages = current
                            }
                        },
                        onFinished = { result ->
                            sending = false
                            result.onSuccess {
                                status = if (ChatGptPlanClient.saveHistory(context, projectId, messages)) {
                                    "Ответ получен. Зашифрованная история сохранена на устройстве."
                                } else {
                                    "Ответ получен, но не удалось сохранить историю на устройстве."
                                }
                            }.onFailure { error ->
                                val message = error.message ?: "Запрос не выполнен."
                                val current = messages.toMutableList()
                                val lastIndex = current.lastIndex
                                if (lastIndex >= 0 && current[lastIndex].role == "assistant") {
                                    current[lastIndex] = current[lastIndex].copy(
                                        text = current[lastIndex].text.ifBlank { message }
                                    )
                                    messages = current
                                }
                                ChatGptPlanClient.saveHistory(context, projectId, messages)
                                status = message
                            }
                        }
                    )
                },
                enabled = !sending && selectedModel.isNotBlank(),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(if (sending) "ChatGPT отвечает…" else "Отправить в ChatGPT")
            }
        }

        Text(
            "Контекст щита, комнат, соединений и кабельных трасс передаётся вместе с вопросом. История диалога сохраняется локально в зашифрованном виде на устройстве; её можно очистить кнопкой выше. Доступность использования плана определяется OpenAI и твоим тарифом.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            "Ответы ИИ — вспомогательная информация. Перед реальным подключением щита и кабелей необходима проверка специалистом по паспортам оборудования и действующим нормам.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error
        )
    }
}
