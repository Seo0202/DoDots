package com.seoyoungg.dodots

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.text.KeyboardOptions
//import androidx.compose.ui.text.input.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.time.LocalDate
import kotlin.random.Random

/* ------------------------------ 전역 상수/유틸 ------------------------------ */

private val GRID_LINE_WIDTH: Dp = 1.5.dp
private val DOT_SIZE: Dp = 34.dp
private val INDEX_DESC_WIDTH: Dp = 96.dp
private val CAL_BTN_SIZE: Dp = 40.dp
private const val ASPECT_RATIO = 0.36f
private val MINT = Color(0xFF4CAF50)
private val YELLOW = Color(0xFFFFC107)

// 오토핏 계산시 사용할 여백/간격
private val CELL_CONTENT_PADDING: Dp = 8.dp
private val DOT_GAP: Dp = 6.dp

data class SelectedInk(val color: Color, val isPastel: Boolean, val indexId: Int? = null)

private val NotoSans = FontFamily(
    android.graphics.Typeface.create("Noto Sans CJK KR", android.graphics.Typeface.NORMAL)
)

/* ------------------------------ DataStore ------------------------------ */

private val Context.appDataStore by preferencesDataStore(name = "dodots_store")
private val DOTS_KEY = stringPreferencesKey("dots_map")
private val INDEX_DESC_KEY = stringPreferencesKey("index_descs")
private val DOTSRC_KEY = stringPreferencesKey("dots_src")
private val DOTNOTE_KEY = stringPreferencesKey("dots_note")
private val SHOW_DATES_KEY = booleanPreferencesKey("show_dates")
private val SHOW_GRID_KEY = booleanPreferencesKey("show_grid")
private val THEME_VIVID_KEY = booleanPreferencesKey("theme_vivid")
private val INDEX_COLORS_KEY = stringPreferencesKey("index_colors")
private val INDEX_PASTEL_KEY = stringPreferencesKey("index_pastel")

// Map<Long, List<Long?>> 직렬화
private fun encodeDotsMap(map: Map<Long, List<Long?>>): String =
    map.entries.joinToString("|") { (day, list) ->
        val s = list.joinToString(",") { it?.toString() ?: "" }
        "$day:$s"
    }

private fun decodeDotsMap(raw: String): MutableMap<Long, List<Long?>> {
    if (raw.isBlank()) return mutableMapOf()
    val out = mutableMapOf<Long, List<Long?>>()
    raw.split("|").forEach { piece ->
        val parts = piece.split(":")
        if (parts.size != 2) return@forEach
        val day = parts[0].toLongOrNull() ?: return@forEach
        val colors = parts[1].split(",").map { it.ifBlank { null }?.toLongOrNull() }
        val normalized = (0 until 3).map { idx -> colors.getOrNull(idx) }
        out[day] = normalized
    }
    return out
}

// 공통 3슬롯 문자열 직렬화
private fun encodeTripleMap(map: Map<Long, List<String?>>): String =
    map.entries.joinToString("|") { (day, list) ->
        val s = list.joinToString(",") { it ?: "" }
        "$day:$s"
    }

private fun decodeTripleMap(raw: String): MutableMap<Long, List<String?>> {
    if (raw.isBlank()) return mutableMapOf()
    val out = mutableMapOf<Long, List<String?>>()
    raw.split("|").forEach { piece ->
        val parts = piece.split(":")
        if (parts.size != 2) return@forEach
        val day = parts[0].toLongOrNull() ?: return@forEach
        val values = parts[1].split(",").map { it.ifBlank { null } }
        val normalized = (0 until 3).map { idx -> values.getOrNull(idx) }
        out[day] = normalized
    }
    return out
}

// 인덱스 설명 3개 직렬화
private fun encodeIndexDescs(descs: List<String>): String = descs.joinToString("§§")

private fun decodeIndexDescs(raw: String): MutableList<String> {
    if (raw.isBlank()) return mutableListOf("", "", "")
    val parts = raw.split("§§")
    val out = MutableList(3) { "" }
    for (i in 0 until 3) out[i] = parts.getOrNull(i) ?: ""
    return out.toMutableList()
}

// ARGB <-> Color 유틸
private fun Color.toLongArgb(): Long = this.toArgb().toLong()
private fun longToColor(v: Long?): Color? = v?.let { Color(it.toInt()) }

/* --------------------------------- 액티비티 -------------------------------- */

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val notoTypography = Typography(
                displayLarge = TextStyle(fontFamily = NotoSans),
                displayMedium = TextStyle(fontFamily = NotoSans),
                displaySmall = TextStyle(fontFamily = NotoSans),
                headlineLarge = TextStyle(fontFamily = NotoSans),
                headlineMedium = TextStyle(fontFamily = NotoSans),
                headlineSmall = TextStyle(fontFamily = NotoSans),
                titleLarge = TextStyle(fontFamily = NotoSans),
                titleMedium = TextStyle(fontFamily = NotoSans),
                titleSmall = TextStyle(fontFamily = NotoSans),
                bodyLarge = TextStyle(fontFamily = NotoSans),
                bodyMedium = TextStyle(fontFamily = NotoSans),
                bodySmall = TextStyle(fontFamily = NotoSans),
                labelLarge = TextStyle(fontFamily = NotoSans),
                labelMedium = TextStyle(fontFamily = NotoSans),
                labelSmall = TextStyle(fontFamily = NotoSans)
            )

            MaterialTheme(
                colorScheme = lightColorScheme(),
                typography = notoTypography
            ) {
                DodotsApp()
            }
        }
    }
}

/* -------------------------------- 메인 컴포저블 ------------------------------- */
@Composable
fun DodotsApp() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var showDates by remember { mutableStateOf(true) }
    var showGrid by remember { mutableStateOf(true) }
    var themeVivid by remember { mutableStateOf(true) }

    var selectedInk by remember { mutableStateOf<SelectedInk?>(null) }
    var brushOnce by remember { mutableStateOf<SelectedInk?>(null) }

    // 넉넉한 날짜 범위
    val anchor = LocalDate.of(2025, 1, 1)
    val baseMonday = anchor.minusDays(((anchor.dayOfWeek.value + 6) % 7).toLong())
    val startDate = baseMonday.minusDays(1001)
    val totalDays = 4001
    val dates = remember { List(totalDays) { startDate.plusDays(it.toLong()) } }

    // ✅ (1) 오늘 기준으로 초기 위치 잡기
    val today = LocalDate.now()
    val todayIndex = dates.indexOf(today)
    val initialIndex = if (todayIndex >= 0) todayIndex else dates.indexOf(anchor).coerceAtLeast(0)

    val gridState = rememberLazyGridState(
        initialFirstVisibleItemIndex = (initialIndex - 2).coerceAtLeast(0)
    )

    // ✅ (2) “메모 수정해도 갱신 안됨” 해결:
    // mutableStateMapOf 로 만들어서, 값 바뀌면 해당 셀들이 정상적으로 리컴포즈 됨.
    val dotsByDay = remember { mutableStateMapOf<Long, List<Long?>>() }
    val dotSrcByDay = remember { mutableStateMapOf<Long, List<String?>>() }
    val dotNoteByDay = remember { mutableStateMapOf<Long, List<String?>>() }

    var indexDescriptions by remember { mutableStateOf(mutableListOf("", "", "")) }

    // 저장 디바운스용
    var saveCounter by remember { mutableStateOf(0) }

    LaunchedEffect(Unit) {
        val dotsRaw = context.appDataStore.data.map { it[DOTS_KEY] ?: "" }.first()
        dotsByDay.putAll(decodeDotsMap(dotsRaw))

        val srcRaw = context.appDataStore.data.map { it[DOTSRC_KEY] ?: "" }.first()
        dotSrcByDay.putAll(decodeTripleMap(srcRaw))

        val noteRaw = context.appDataStore.data.map { it[DOTNOTE_KEY] ?: "" }.first()
        dotNoteByDay.putAll(decodeTripleMap(noteRaw))

        val descRaw = context.appDataStore.data.map { it[INDEX_DESC_KEY] ?: "" }.first()
        indexDescriptions = decodeIndexDescs(descRaw)

        val showDatesSaved = context.appDataStore.data.map { it[SHOW_DATES_KEY] }.first()
        if (showDatesSaved != null) showDates = showDatesSaved
        val showGridSaved = context.appDataStore.data.map { it[SHOW_GRID_KEY] }.first()
        if (showGridSaved != null) showGrid = showGridSaved
        val themeVividSaved = context.appDataStore.data.map { it[THEME_VIVID_KEY] }.first()
        if (themeVividSaved != null) themeVivid = themeVividSaved
    }

    // 변경사항을 즉시 저장 (debounce)
    LaunchedEffect(saveCounter) {
        if (saveCounter > 0) {
            kotlinx.coroutines.delay(500)
            context.appDataStore.edit { prefs ->
                prefs[DOTS_KEY] = encodeDotsMap(dotsByDay)
                prefs[DOTSRC_KEY] = encodeTripleMap(dotSrcByDay)
                prefs[DOTNOTE_KEY] = encodeTripleMap(dotNoteByDay)
            }
        }
    }

    fun saveDescs() = scope.launch {
        context.appDataStore.edit { prefs ->
            prefs[INDEX_DESC_KEY] = encodeIndexDescs(indexDescriptions)
        }
    }

    Column {
        TopArea(
            showDates = showDates,
            showGrid = showGrid,
            themeVivid = themeVivid,
            onDatesToggle = { value ->
                showDates = value
                scope.launch { context.appDataStore.edit { it[SHOW_DATES_KEY] = value } }
            },
            onGridToggle = { value ->
                showGrid = value
                scope.launch { context.appDataStore.edit { it[SHOW_GRID_KEY] = value } }
            },
            onThemeToggle = { value ->
                themeVivid = value
                scope.launch { context.appDataStore.edit { it[THEME_VIVID_KEY] = value } }
            },
            gridState = gridState,
            dates = dates,
            selectedInk = selectedInk,
            onSelectInk = {
                selectedInk = it
                brushOnce = it
            },
            indexDescriptions = indexDescriptions,
            onIndexDescriptionsChange = {
                indexDescriptions = it
                saveDescs()
            }
        )

        WeekdayHeader()

        InfiniteCalendarGrid(
            dates = dates,
            gridState = gridState,
            showDates = showDates,
            showGrid = showGrid,
            selectedInk = selectedInk,
            themeVivid = themeVivid,
            brushOnce = brushOnce,
            onConsumeBrushOnce = { brushOnce = null },
            dotsByDay = dotsByDay,
            dotSrcByDay = dotSrcByDay,
            dotNoteByDay = dotNoteByDay,
            indexDescriptions = indexDescriptions,
            onDataChanged = { saveCounter++ }
        )
    }
}

/* -------------------------------- 상단 UI 바 -------------------------------- */

@Composable
fun TopArea(
    showDates: Boolean,
    showGrid: Boolean,
    themeVivid: Boolean,
    onDatesToggle: (Boolean) -> Unit,
    onGridToggle: (Boolean) -> Unit,
    onThemeToggle: (Boolean) -> Unit,
    gridState: LazyGridState,
    dates: List<LocalDate>,
    selectedInk: SelectedInk?,
    onSelectInk: (SelectedInk?) -> Unit,
    indexDescriptions: MutableList<String>,
    onIndexDescriptionsChange: (MutableList<String>) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var indexColors by remember {
        mutableStateOf(
            listOf(
                Color(0xFF4CAF50),
                Color(0xFFF44336),
                Color(0xFF2196F3)
            )
        )
    }
    var indexIsPastel by remember { mutableStateOf(mutableListOf(false, false, false)) }

    LaunchedEffect(Unit) {
        val colorsRaw = context.appDataStore.data.map { it[INDEX_COLORS_KEY] ?: "" }.first()
        if (colorsRaw.isNotBlank()) {
            val parts = colorsRaw.split(",")
            if (parts.size >= 3) {
                val defaults = listOf(
                    Color(0xFF4CAF50),
                    Color(0xFFF44336),
                    Color(0xFF2196F3)
                )
                val parsed = (0..2).map { i ->
                    val intVal = parts.getOrNull(i)?.toIntOrNull()
                    intVal?.let { Color(it) } ?: defaults[i]
                }
                indexColors = parsed
            }
        }

        val pastelRaw = context.appDataStore.data.map { it[INDEX_PASTEL_KEY] ?: "" }.first()
        if (pastelRaw.isNotBlank()) {
            val parts = pastelRaw.split(",")
            val parsed = mutableListOf(false, false, false)
            for (i in 0..2) parsed[i] = parts.getOrNull(i) == "1"
            indexIsPastel = parsed
        }
    }

    var showPalette by remember { mutableStateOf(false) }
    var editingIndex by remember { mutableStateOf(-1) }

    var showDescEdit by remember { mutableStateOf(false) }
    var editingDescIndex by remember { mutableStateOf(-1) }
    var tempDesc by remember { mutableStateOf(TextFieldValue("")) }

    var showDateDialog by remember { mutableStateOf(false) }
    var inputYear by remember { mutableStateOf(TextFieldValue("")) }
    var inputMonth by remember { mutableStateOf(TextFieldValue("")) }
    var inputDay by remember { mutableStateOf(TextFieldValue("")) }

    var showHelp by remember { mutableStateOf(false) }

    var pendingScrollIndex by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(pendingScrollIndex) {
        pendingScrollIndex?.let { idx ->
            gridState.animateScrollToItem(idx)
            pendingScrollIndex = null
        }
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color.White)
            .border(1.dp, Color.LightGray)
            .padding(horizontal = 16.dp, vertical = 10.dp)
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            // 로고
            Row(
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("D", fontSize = 30.sp, color = Color.Black)
                Canvas(
                    Modifier
                        .size(22.dp)
                        .padding(horizontal = 2.dp)
                ) { drawCircle(color = MINT) }
                Spacer(Modifier.width(4.dp))
                Text("D", fontSize = 30.sp, color = Color.Black)
                Canvas(
                    Modifier
                        .size(22.dp)
                        .padding(horizontal = 2.dp)
                ) { drawCircle(color = YELLOW) }
                Text("ts", fontSize = 30.sp, color = Color.Black)
            }

            Spacer(Modifier.height(10.dp))

            // 인덱스 3개 + 설명
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(18.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                indexColors.forEachIndexed { idx, color ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(DOT_SIZE)
                                .clip(CircleShape)
                                .border(
                                    1.5.dp,
                                    if (selectedInk?.indexId == idx) Color.Black else Color.Gray,
                                    CircleShape
                                )
                                .background(color)
                                .pointerInput(color) {
                                    detectTapGestures(
                                        onTap = {
                                            onSelectInk(
                                                SelectedInk(
                                                    indexColors[idx],
                                                    indexIsPastel[idx],
                                                    idx
                                                )
                                            )
                                        },
                                        onDoubleTap = {
                                            editingIndex = idx
                                            showPalette = true
                                        },
                                        onLongPress = {
                                            editingDescIndex = idx
                                            tempDesc = TextFieldValue(indexDescriptions[idx])
                                            showDescEdit = true
                                        }
                                    )
                                }
                        )
                        Box(
                            modifier = Modifier
                                .width(INDEX_DESC_WIDTH)
                                .height(24.dp),
                            contentAlignment = Alignment.CenterStart
                        ) {
                            val txt = indexDescriptions[idx]
                            if (txt.isNotEmpty()) {
                                Text(txt, fontSize = 13.sp, color = Color.DarkGray, maxLines = 1)
                            } else {
                                Text("설명", fontSize = 12.sp, color = Color.LightGray)
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            // 토글 + 버튼
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    ToggleItem("격자", showGrid, onGridToggle)
                    ToggleItem("날짜", showDates, onDatesToggle)
                    ToggleItem("테마", themeVivid, onThemeToggle)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .height(CAL_BTN_SIZE)
                            .width(40.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .border(1.5.dp, Color.Gray, RoundedCornerShape(10.dp))
                            .background(Color(0xFFEFEFEF))
                            .pointerInput(Unit) { detectTapGestures(onTap = { showHelp = true }) },
                        contentAlignment = Alignment.Center
                    ) { Text("설명", color = Color.Black, fontSize = 10.sp) }

                    Box(
                        modifier = Modifier
                            .height(CAL_BTN_SIZE)
                            .width(40.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .border(1.5.dp, Color.Gray, RoundedCornerShape(10.dp))
                            .background(Color(0xFFEFEFEF))
                            .pointerInput(Unit) { detectTapGestures(onTap = { showDateDialog = true }) },
                        contentAlignment = Alignment.Center
                    ) { Text("날짜", color = Color.Black, fontSize = 10.sp) }
                }
            }
        }
    }

    // 사용 설명
    if (showHelp) {
        AlertDialog(
            onDismissRequest = { showHelp = false },
            title = { Text("사용 방법") },
            text = {
                Text(
                    "1) 빈 칸을 탭하면 최대 3개까지 점을 찍고, 다시 누르면 삭제됩니다. 꾹 눌러 메모를 관리합니다.\n\n" +
                            "2) 인덱스를 길게 눌러 설명을 쓰고, 인덱스를 더블 탭해 색깔을 지정합니다.\n\n" +
                            "3) 검은 네모를 눌러 관리창을 열고, 색/메모/지우기를 할 수 있습니다.\n\n" +
                            "4) '날짜'와 '격자' 토글을 끌 수 있고, 날짜 이동이 가능합니다."
                )
            },
            confirmButton = { TextButton(onClick = { showHelp = false }) { Text("닫기") } }
        )
    }

    // 팔레트 다이얼로그
    if (showPalette && editingIndex >= 0) {
        val vivid15 = vividPalette15()
        val pastel15 = vivid15.map { it.toPastel() }
        val all = vivid15 + pastel15
        val rows = all.chunked(5)
        val chipSize = 40.dp
        val chipGap = 6.dp

        AlertDialog(
            onDismissRequest = { showPalette = false; editingIndex = -1 },
            title = { Text("색상 선택") },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    rows.forEach { rowColors ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(chipGap),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            rowColors.forEach { c ->
                                Box(
                                    modifier = Modifier
                                        .size(chipSize)
                                        .clip(CircleShape)
                                        .background(c)
                                        .pointerInput(c) {
                                            detectTapGestures(onTap = {
                                                val colors = indexColors.toMutableList()
                                                colors[editingIndex] = c
                                                indexColors = colors

                                                val isPastel = pastel15.contains(c)
                                                val tones = indexIsPastel.toMutableList()
                                                tones[editingIndex] = isPastel
                                                indexIsPastel = tones

                                                if (selectedInk?.indexId == editingIndex) {
                                                    onSelectInk(SelectedInk(c, isPastel, editingIndex))
                                                }

                                                scope.launch {
                                                    context.appDataStore.edit { prefs ->
                                                        prefs[INDEX_COLORS_KEY] =
                                                            colors.joinToString(",") { it.toArgb().toString() }
                                                        prefs[INDEX_PASTEL_KEY] =
                                                            tones.joinToString(",") { if (it) "1" else "0" }
                                                    }
                                                }

                                                showPalette = false
                                                editingIndex = -1
                                            })
                                        }
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {}
        )
    }

    // 인덱스 설명 입력
    if (showDescEdit && editingDescIndex >= 0) {
        AlertDialog(
            onDismissRequest = { showDescEdit = false; editingDescIndex = -1 },
            title = { Text("인덱스 설명") },
            text = {
                OutlinedTextField(
                    value = tempDesc,
                    onValueChange = { tempDesc = it },
                    label = { Text("설명 입력") },
                    singleLine = true
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val newList = indexDescriptions.toMutableList()
                    newList[editingDescIndex] = tempDesc.text
                    onIndexDescriptionsChange(newList)
                    showDescEdit = false
                    editingDescIndex = -1
                }) { Text("저장") }
            }
        )
    }

    // 날짜 이동
    if (showDateDialog) {
        AlertDialog(
            onDismissRequest = { showDateDialog = false },
            title = { Text("이동할 날짜 입력") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(
                        value = inputYear,
                        onValueChange = { inputYear = it },
                        label = { Text("년") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Next)
                    )
                    OutlinedTextField(
                        value = inputMonth,
                        onValueChange = { inputMonth = it },
                        label = { Text("월") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Next)
                    )
                    OutlinedTextField(
                        value = inputDay,
                        onValueChange = { inputDay = it },
                        label = { Text("일") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done)
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    val t = LocalDate.now()
                    inputYear = TextFieldValue(t.year.toString())
                    inputMonth = TextFieldValue(t.monthValue.toString())
                    inputDay = TextFieldValue(t.dayOfMonth.toString())
                }) { Text("오늘") }
            },
            confirmButton = {
                TextButton(onClick = {
                    val y = inputYear.text.toIntOrNull()
                    val m = inputMonth.text.toIntOrNull()
                    val d = inputDay.text.toIntOrNull()
                    val date = if (y != null && m != null && d != null)
                        runCatching { LocalDate.of(y, m, d) }.getOrNull()
                    else null

                    if (date != null) {
                        val datesStart = dates.first().toEpochDay()
                        val idx = (date.toEpochDay() - datesStart).toInt().coerceIn(0, dates.lastIndex)
                        pendingScrollIndex = idx
                    }
                    showDateDialog = false
                }) { Text("이동") }
            }
        )
    }
}

/* ------------------------------- 공용 스위치 UI ------------------------------ */

@Composable
fun ToggleItem(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, fontSize = 13.sp)
        Spacer(Modifier.width(6.dp))
        Switch(checked = checked, onCheckedChange = onChange, modifier = Modifier.scale(0.9f))
    }
}

/* -------------------------------- 요일 헤더 --------------------------------- */

@Composable
fun WeekdayHeader() {
    val days = listOf("월", "화", "수", "목", "금", "토", "일")
    Row(
        Modifier
            .fillMaxWidth()
            .height(40.dp)
    ) {
        days.forEach {
            Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                Text(it, fontSize = 14.sp)
            }
        }
    }
}

/* ------------------------------- 달력 그리드 본문 ------------------------------ */

@Composable
fun InfiniteCalendarGrid(
    dates: List<LocalDate>,
    gridState: LazyGridState,
    showDates: Boolean,
    showGrid: Boolean,
    selectedInk: SelectedInk?,
    themeVivid: Boolean,
    brushOnce: SelectedInk?,
    onConsumeBrushOnce: () -> Unit,
    dotsByDay: MutableMap<Long, List<Long?>>,
    dotSrcByDay: MutableMap<Long, List<String?>>,
    dotNoteByDay: MutableMap<Long, List<String?>>,
    indexDescriptions: List<String>,
    onDataChanged: () -> Unit
) {
    LazyVerticalGrid(
        state = gridState,
        columns = GridCells.Fixed(7),
        modifier = Modifier.fillMaxSize(),
        horizontalArrangement = Arrangement.spacedBy(0.dp),
        verticalArrangement = Arrangement.spacedBy(0.dp)
    ) {
        items(dates, key = { it.toEpochDay() }) { date ->
            CalendarCell(
                date = date,
                showDates = showDates,
                showGrid = showGrid,
                selectedInk = selectedInk,
                themeVivid = themeVivid,
                brushOnce = brushOnce,
                onConsumeBrushOnce = onConsumeBrushOnce,
                dotsByDay = dotsByDay,
                dotSrcByDay = dotSrcByDay,
                dotNoteByDay = dotNoteByDay,
                indexDescriptions = indexDescriptions,
                onDataChanged = onDataChanged
            )
        }
    }
}

/* --------------------------------- 하루(셀) ---------------------------------- */

@Composable
fun CalendarCell(
    date: LocalDate,
    showDates: Boolean,
    showGrid: Boolean,
    selectedInk: SelectedInk?,
    themeVivid: Boolean,
    brushOnce: SelectedInk?,
    onConsumeBrushOnce: () -> Unit,
    dotsByDay: MutableMap<Long, List<Long?>>,
    dotSrcByDay: MutableMap<Long, List<String?>>,
    dotNoteByDay: MutableMap<Long, List<String?>>,
    indexDescriptions: List<String>,
    onDataChanged: () -> Unit
) {
    val epoch = date.toEpochDay()

    // ✅ 맵 값이 바뀌면 remember 키가 바뀌면서 셀 상태가 새로 만들어짐(갱신 문제 해결)
    val dots: SnapshotStateList<Color?> = remember(epoch, dotsByDay[epoch]) {
        val saved = dotsByDay[epoch] ?: listOf(null, null, null)
        mutableStateListOf(
            longToColor(saved.getOrNull(0)),
            longToColor(saved.getOrNull(1)),
            longToColor(saved.getOrNull(2))
        )
    }
    val srcs: SnapshotStateList<String?> = remember(epoch, dotSrcByDay[epoch]) {
        val saved = dotSrcByDay[epoch] ?: listOf(null, null, null)
        mutableStateListOf(saved.getOrNull(0), saved.getOrNull(1), saved.getOrNull(2))
    }
    val notes: SnapshotStateList<String?> = remember(epoch, dotNoteByDay[epoch]) {
        val saved = dotNoteByDay[epoch] ?: listOf(null, null, null)
        mutableStateListOf(saved.getOrNull(0), saved.getOrNull(1), saved.getOrNull(2))
    }

    fun commit() {
        val colorsL = listOf(dots[0]?.toLongArgb(), dots[1]?.toLongArgb(), dots[2]?.toLongArgb())
        val srcL = listOf(srcs[0], srcs[1], srcs[2])
        val noteL = listOf(notes[0], notes[1], notes[2])

        dotsByDay[epoch] = colorsL
        dotSrcByDay[epoch] = srcL
        dotNoteByDay[epoch] = noteL

        onDataChanged()
    }

    val ymd =
        "${date.year}/${date.monthValue.toString().padStart(2, '0')}/${date.dayOfMonth.toString().padStart(2, '0')}"

    var showDotPalette by remember { mutableStateOf(false) }
    var editingSlot by remember { mutableStateOf(-1) }

    var showNoteDialog by remember { mutableStateOf(false) }
    var editingNoteSlot by remember { mutableStateOf(-1) }
    var tempNote by remember { mutableStateOf(TextFieldValue("")) }

    var showAllInOne by remember { mutableStateOf(false) }
    var lastHeightPx by remember { mutableStateOf(0f) }

    Box(
        modifier = Modifier
            .aspectRatio(ASPECT_RATIO)
            .then(if (showGrid) Modifier.border(GRID_LINE_WIDTH, Color.LightGray) else Modifier)
            .background(Color.White)
            .pointerInput(epoch, themeVivid, brushOnce) {
                detectTapGestures(
                    onTap = { pos ->
                        val h = lastHeightPx.coerceAtLeast(1f)
                        val slotHeight = h / 3f
                        val slot = when {
                            pos.y < slotHeight -> 0
                            pos.y < slotHeight * 2f -> 1
                            else -> 2
                        }

                        // 이미 점이 있으면 삭제
                        if (dots[slot] != null) {
                            dots[slot] = null
                            srcs[slot] = null
                            notes[slot] = null
                            commit()
                            return@detectTapGestures
                        }

                        // 새로운 점 찍기
                        val color = when {
                            // ✅ (3) 인덱스 점: “그 순간의 인덱스 설명”을 notes에 스냅샷 저장
                            brushOnce != null -> {
                                val idx = brushOnce.indexId
                                srcs[slot] = idx?.toString()

                                if (idx != null && notes[slot].isNullOrBlank()) {
                                    val snap = indexDescriptions.getOrNull(idx).orEmpty()
                                    if (snap.isNotBlank()) notes[slot] = snap
                                }

                                onConsumeBrushOnce()
                                brushOnce.color
                            }

                            // 랜덤 점: 테마에 따라 vivid / pastel
                            else -> {
                                srcs[slot] = null
                                val vivid = randomVividColor()
                                if (themeVivid) vivid else vivid.toPastel()
                            }
                        }
                        dots[slot] = color
                        commit()
                    },
                    onDoubleTap = { pos ->
                        val h = lastHeightPx.coerceAtLeast(1f)
                        val slotHeight = h / 3f
                        val slot = when {
                            pos.y < slotHeight -> 0
                            pos.y < slotHeight * 2f -> 1
                            else -> 2
                        }
                        if (dots[slot] != null) {
                            editingSlot = slot
                            showDotPalette = true
                        }
                    },
                    onLongPress = { pos ->
                        val h = lastHeightPx.coerceAtLeast(1f)
                        val slotHeight = h / 3f
                        val slot = when {
                            pos.y < slotHeight -> 0
                            pos.y < slotHeight * 2f -> 1
                            else -> 2
                        }
                        if (dots[slot] != null) {
                            editingNoteSlot = slot
                            tempNote = TextFieldValue(notes[slot] ?: "")
                            showNoteDialog = true
                        }
                    }
                )
            }
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .onGloballyPositioned { coords: LayoutCoordinates ->
                    val size: IntSize = coords.size
                    lastHeightPx = size.height.toFloat()
                }
        ) {
            val cellW = maxWidth
            val cellH = maxHeight
            val widthAvailable = cellW - CELL_CONTENT_PADDING * 2
            val heightAvailable = cellH - CELL_CONTENT_PADDING * 2 - DOT_GAP * 2

            val dotSize = minOf(widthAvailable, heightAvailable / 3).coerceAtLeast(8.dp)
            val handleSize = (dotSize * 0.38f).coerceAtLeast(10.dp)

            if (showDates) {
                Text(
                    ymd,
                    fontSize = 18.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(bottom = 2.dp)
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = CELL_CONTENT_PADDING, vertical = CELL_CONTENT_PADDING),
                verticalArrangement = Arrangement.spacedBy(DOT_GAP, Alignment.Top),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                dots.forEach { color ->
                    Box(
                        modifier = Modifier
                            .size(dotSize)
                            .clip(CircleShape)
                            .background(color ?: Color.Transparent)
                    )
                }
            }

            val hasAnyDot = dots.any { it != null }
            if (hasAnyDot && showDates) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 2.dp)
                        .size(handleSize)
                        .clip(RoundedCornerShape(2.dp))
                        .background(Color(0xFF8E9775))
                        .pointerInput(Unit) { detectTapGestures(onTap = { showAllInOne = true }) }
                )
            }
        }
    }

    // 점 색상 변경 팔레트
    if (showDotPalette && editingSlot >= 0) {
        val vivid15 = vividPalette15()
        val pastel15 = vivid15.map { it.toPastel() }
        val all = vivid15 + pastel15
        val rows = all.chunked(5)
        val chipSize = 40.dp
        val chipGap = 6.dp

        AlertDialog(
            onDismissRequest = { showDotPalette = false; editingSlot = -1 },
            title = { Text("점 색상 바꾸기") },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    rows.forEach { rowColors ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(chipGap),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            rowColors.forEach { c ->
                                Box(
                                    modifier = Modifier
                                        .size(chipSize)
                                        .clip(CircleShape)
                                        .background(c)
                                        .pointerInput(c) {
                                            detectTapGestures(onTap = {
                                                // ✅ 인덱스 점을 “랜덤 점”으로 바꿀 때:
                                                // srcIdx 기반 표시가 꼬이지 않게 src 해제 + (필요하면) 기존 인덱스 설명을 메모로 남김
                                                val srcIdx = srcs[editingSlot]?.toIntOrNull()
                                                if (srcIdx != null && notes[editingSlot].isNullOrBlank()) {
                                                    val indexDesc = indexDescriptions.getOrNull(srcIdx).orEmpty()
                                                    if (indexDesc.isNotBlank()) notes[editingSlot] = indexDesc
                                                }

                                                dots[editingSlot] = c
                                                srcs[editingSlot] = null
                                                commit()

                                                showDotPalette = false
                                                editingSlot = -1
                                            })
                                        }
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {}
        )
    }

    // 메모 입력
    if (showNoteDialog && editingNoteSlot >= 0) {
        // hint는 “현재 인덱스 설명”을 보여주되, 실제 표시는 notes(스냅샷)가 우선이 되도록 아래 All-in-one에서 처리함
        val srcIdx = srcs[editingNoteSlot]?.toIntOrNull()
        val hint = srcIdx?.let { indexDescriptions.getOrNull(it).orEmpty() }.orEmpty()

        AlertDialog(
            onDismissRequest = { showNoteDialog = false; editingNoteSlot = -1 },
            title = {
                val idxStr = srcIdx?.let { " (인덱스 ${it + 1})" } ?: ""
                Text("메모$idxStr")
            },
            text = {
                Column {
                    if (hint.isNotBlank()) {
                        Text("인덱스 설명(현재): $hint", fontSize = 12.sp, color = Color.Gray)
                        Spacer(Modifier.height(8.dp))
                    }
                    OutlinedTextField(
                        value = tempNote,
                        onValueChange = { tempNote = it },
                        label = { Text("메모") },
                        singleLine = false,
                        minLines = 2
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    notes[editingNoteSlot] = tempNote.text.ifBlank { null }
                    commit()
                    showNoteDialog = false
                    editingNoteSlot = -1
                }) { Text("저장") }
            },
            dismissButton = {
                TextButton(onClick = {
                    notes[editingNoteSlot] = null
                    commit()
                    showNoteDialog = false
                    editingNoteSlot = -1
                }) { Text("삭제") }
            }
        )
    }

    // All-in-one 모달 (UI 통합 버전)
    if (showAllInOne) {
        AlertDialog(
            onDismissRequest = { showAllInOne = false },
            title = { Text("${ymd} 관리", style = TextStyle(fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    (0..2).forEach { i ->
                        val color = dots[i]
                        val srcIdx = srcs[i]?.toIntOrNull()

                        val label = notes[i].orEmpty().ifBlank {
                            srcIdx?.let { indexDescriptions.getOrNull(it).orEmpty() }.orEmpty()
                        }
                        val srcType = srcIdx?.let { "인덱스 ${it + 1}" } ?: "랜덤"

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            // 1. 색상 동그라미 (클릭 시 색상 변경)
                            Box(
                                modifier = Modifier
                                    .size(32.dp)
                                    .clip(CircleShape)
                                    .background(color ?: Color.Transparent)
                                    .border(1.dp, Color.LightGray, CircleShape)
                                    .then(
                                        if (color != null) {
                                            Modifier.pointerInput(Unit) {
                                                detectTapGestures(onTap = {
                                                    editingSlot = i
                                                    showDotPalette = true
                                                })
                                            }
                                        } else Modifier
                                    )
                            )

                            // 2. 통합된 정보 영역 (클릭 시 메모 입력)
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .then(
                                        if (color != null) {
                                            Modifier.pointerInput(Unit) {
                                                detectTapGestures(onTap = {
                                                    editingNoteSlot = i
                                                    tempNote = TextFieldValue(notes[i] ?: "")
                                                    showNoteDialog = true
                                                })
                                            }
                                        } else Modifier
                                    )
                            ) {
                                Text("($srcType)", fontSize = 11.sp, color = Color.Gray)
                                Text(
                                    text = if (notes[i].isNullOrBlank()) "메모를 입력하려면 탭하세요" else notes[i]!!,
                                    fontSize = 14.sp,
                                    color = if (notes[i].isNullOrBlank()) Color.LightGray else Color.Black,
                                    maxLines = 2
                                )
                            }

                            // 3. 삭제 버튼 (X 표시)
                            IconButton(
                                onClick = {
                                    if (dots[i] != null) {
                                        dots[i] = null
                                        srcs[i] = null
                                        notes[i] = null
                                        commit()
                                    }
                                },
                                enabled = dots[i] != null,
                                modifier = Modifier.size(32.dp)
                            ) {
                                Text(
                                    "✕",
                                    fontSize = 20.sp,
                                    color = if (dots[i] != null) Color(0xFFE57373) else Color.Transparent
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showAllInOne = false }) { Text("닫기") }
            }
        )
    }
}

/* ------------------------------- 팔레트(15색) -------------------------------- */

fun vividPalette15() = listOf(
    Color(0xFFEF5350), // Red
    Color(0xFFEC407A), // Pink
    Color(0xFFAB47BC), // Purple
    Color(0xFF7E57C2), // Deep Purple
    Color(0xFF5C6BC0), // Indigo
    Color(0xFF42A5F5), // Blue
    Color(0xFF26C6DA), // Cyan
    Color(0xFF26A69A), // Teal
    Color(0xFF66BB6A), // Green
    Color(0xFF9CCC65), // Light Green
    Color(0xFFFFEE58), // Yellow
    Color(0xFFFFCA28), // Amber
    Color(0xFFFFA726), // Orange
    Color(0xFFFF7043), // Deep Orange
    Color(0xFF8D6E63)  // Brown
)

/* ------------------------------ 색 관련 유틸 ------------------------------ */

// 쨍한 랜덤 색 (HSV 기반)
private fun randomVividColor(): Color {
    val hue = Random.nextFloat() * 360f
    val saturation = 0.75f + Random.nextFloat() * 0.25f
    val value = 0.85f + Random.nextFloat() * 0.15f
    val hsv = floatArrayOf(hue, saturation, value)
    return Color(android.graphics.Color.HSVToColor(hsv))
}

// 파스텔
private fun Color.toPastel(): Color {
    val mixFactor = 0.7f
    val white = 1f
    return Color(
        red = this.red * (1 - mixFactor) + white * mixFactor,
        green = this.green * (1 - mixFactor) + white * mixFactor,
        blue = this.blue * (1 - mixFactor) + white * mixFactor,
        alpha = this.alpha
    )
}
