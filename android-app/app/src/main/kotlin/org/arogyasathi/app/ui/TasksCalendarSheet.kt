package org.arogyasathi.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.arogyasathi.app.R
import org.arogyasathi.app.data.LocalTask
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

enum class PlannerTab { Tasks, Calendar }

private enum class PlannerFilter(val en: String, val te: String) {
    All("All", "అన్నీ"),
    Today("Today", "ఈరోజు"),
    Open("To do", "చేయాల్సినవి"),
    Done("Done", "పూర్తయినవి"),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TasksCalendarScreen(
    tasks: List<LocalTask>,
    initialTab: PlannerTab,
    isTelugu: Boolean,
    onAddTask: (title: String, dueDate: LocalDate) -> Unit,
    onToggleTask: (LocalTask) -> Unit,
    onDeleteTask: (LocalTask) -> Unit,
    onDismiss: () -> Unit,
) {
    var activeTab by remember(initialTab) { mutableStateOf(initialTab) }
    var filter by remember { mutableStateOf(PlannerFilter.All) }
    var newTitle by remember { mutableStateOf("") }
    var selectedDate by remember { mutableStateOf(LocalDate.now()) }
    var visibleMonth by remember { mutableStateOf(YearMonth.now()) }
    val today = LocalDate.now()
    val todayIso = today.toString()

    Scaffold(
        contentWindowInsets = WindowInsets.statusBars,
        containerColor = Ui.Paper,
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onDismiss) {
                        Icon(
                            painter = painterResource(id = R.drawable.ic_arrow_back),
                            contentDescription = "Back",
                            tint = Ui.Ink,
                        )
                    }
                },
                title = {
                    Text(
                        if (isTelugu) "పనులు & క్యాలెండర్" else "To-Do & Calendar",
                        fontWeight = FontWeight.Bold,
                        fontSize = 17.sp,
                        color = Ui.Ink,
                    )
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Ui.Surface),
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .navigationBarsPadding()
                .imePadding(),
        ) {
            TabRow(
                selectedTabIndex = if (activeTab == PlannerTab.Tasks) 0 else 1,
                containerColor = Ui.Surface,
                contentColor = Ui.Teal,
            ) {
                Tab(
                    selected = activeTab == PlannerTab.Tasks,
                    onClick = { activeTab = PlannerTab.Tasks },
                    text = {
                        Text(
                            if (isTelugu) "పనులు (${tasks.count { !it.completed }})"
                            else "To-Do (${tasks.count { !it.completed }})",
                            fontWeight = FontWeight.SemiBold,
                        )
                    },
                )
                Tab(
                    selected = activeTab == PlannerTab.Calendar,
                    onClick = { activeTab = PlannerTab.Calendar },
                    text = {
                        Text(
                            if (isTelugu) "క్యాలెండర్" else "Calendar",
                            fontWeight = FontWeight.SemiBold,
                        )
                    },
                )
            }

            if (activeTab == PlannerTab.Tasks) {
                val filtered = when (filter) {
                    PlannerFilter.All -> tasks
                    PlannerFilter.Today -> tasks.filter { it.dueDate == todayIso }
                    PlannerFilter.Open -> tasks.filterNot { it.completed }
                    PlannerFilter.Done -> tasks.filter { it.completed }
                }
                Column(
                    modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Spacer(Modifier.height(4.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PlannerFilter.entries.forEach { item ->
                            FilterChip(
                                selected = filter == item,
                                onClick = { filter = item },
                                label = { Text(if (isTelugu) item.te else item.en, fontSize = 12.sp) },
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedTextField(
                            value = newTitle,
                            onValueChange = { newTitle = it },
                            placeholder = {
                                Text(
                                    if (isTelugu) "కొత్త పని జోడించండి…" else "Add a task or visit…",
                                    fontSize = 14.sp,
                                )
                            },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.weight(1f),
                        )
                        Button(
                            onClick = {
                                val t = newTitle.trim()
                                if (t.isNotEmpty()) {
                                    onAddTask(t, selectedDate)
                                    newTitle = ""
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = PrimaryTeal),
                            shape = RoundedCornerShape(14.dp),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 14.dp),
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = "Add", tint = Color.White)
                        }
                    }
                    LazyColumn(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(bottom = 24.dp),
                    ) {
                        if (filtered.isEmpty()) {
                            item {
                                Surface(
                                    shape = RoundedCornerShape(16.dp),
                                    color = Ui.Surface,
                                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                                ) {
                                    Text(
                                        if (isTelugu) "పనులు లేవు. పైన జోడించండి లేదా వాయిస్ ద్వారా చెప్పండి."
                                        else "No tasks here. Add one above or ask the voice agent.",
                                        modifier = Modifier.padding(18.dp),
                                        color = Ui.Muted,
                                        fontSize = 13.sp,
                                    )
                                }
                            }
                        } else {
                            items(filtered, key = { it.id }) { task ->
                                PlannerTaskRow(task, isTelugu, onToggleTask, onDeleteTask)
                            }
                        }
                    }
                }
            } else {
                val monthDays = visibleMonth.lengthOfMonth()
                val firstDayOffset = (visibleMonth.atDay(1).dayOfWeek.value % 7) // Sun=0..Sat=6
                val dayTasks = tasks.filter { it.dueDate == selectedDate.toString() }
                val datesWithTasks = tasks.map { it.dueDate }.toSet()
                val monthTitle = visibleMonth.format(DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH))

                LazyColumn(
                    modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(vertical = 12.dp),
                ) {
                    item {
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = Ui.Surface,
                            modifier = Modifier.fillMaxWidth().border(1.dp, Ui.Line, RoundedCornerShape(18.dp)),
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    IconButton(onClick = { visibleMonth = visibleMonth.minusMonths(1) }) {
                                        Icon(Icons.Rounded.ChevronLeft, contentDescription = "Previous month", tint = Ui.Ink)
                                    }
                                    Text(monthTitle, fontWeight = FontWeight.Bold, fontSize = 15.sp, color = Ui.Ink)
                                    IconButton(onClick = { visibleMonth = visibleMonth.plusMonths(1) }) {
                                        Icon(Icons.Rounded.ChevronRight, contentDescription = "Next month", tint = Ui.Ink)
                                    }
                                }
                                Row(modifier = Modifier.fillMaxWidth()) {
                                    listOf("S", "M", "T", "W", "T", "F", "S").forEach { d ->
                                        Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) {
                                            Text(d, fontSize = 11.sp, color = Ui.Muted, fontWeight = FontWeight.SemiBold)
                                        }
                                    }
                                }
                                Spacer(Modifier.height(6.dp))
                                val totalCells = firstDayOffset + monthDays
                                val rows = (totalCells + 6) / 7
                                for (r in 0 until rows) {
                                    Row(modifier = Modifier.fillMaxWidth()) {
                                        for (c in 0 until 7) {
                                            val idx = r * 7 + c - firstDayOffset + 1
                                            if (idx in 1..monthDays) {
                                                val date = visibleMonth.atDay(idx)
                                                val isSel = date == selectedDate
                                                val isToday = date == today
                                                val hasDot = date.toString() in datesWithTasks
                                                Box(
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .height(40.dp)
                                                        .clip(CircleShape)
                                                        .background(
                                                            when {
                                                                isSel -> PrimaryTeal
                                                                isToday -> Ui.PaleTeal
                                                                else -> Color.Transparent
                                                            }
                                                        )
                                                        .clickable { selectedDate = date },
                                                    contentAlignment = Alignment.Center,
                                                ) {
                                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                                        Text(
                                                            idx.toString(),
                                                            fontSize = 13.sp,
                                                            fontWeight = if (isSel || isToday) FontWeight.Bold else FontWeight.Normal,
                                                            color = if (isSel) Color.White else Ui.Ink,
                                                        )
                                                        if (hasDot) {
                                                            Box(
                                                                modifier = Modifier
                                                                    .size(4.dp)
                                                                    .clip(CircleShape)
                                                                    .background(if (isSel) Color.White else PrimaryTeal)
                                                            )
                                                        }
                                                    }
                                                }
                                            } else {
                                                Spacer(modifier = Modifier.weight(1f).height(40.dp))
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(Icons.Rounded.CalendarMonth, contentDescription = null, tint = PrimaryTeal, modifier = Modifier.size(18.dp))
                            Text(
                                selectedDate.format(DateTimeFormatter.ofPattern("EEE, d MMM yyyy", Locale.ENGLISH)),
                                fontWeight = FontWeight.Bold,
                                color = Ui.Ink,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }

                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OutlinedTextField(
                                value = newTitle,
                                onValueChange = { newTitle = it },
                                placeholder = {
                                    Text(if (isTelugu) "ఈ తేదీకి పని జోడించండి…" else "Add task for this day…", fontSize = 14.sp)
                                },
                                singleLine = true,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.weight(1f),
                            )
                            Button(
                                onClick = {
                                    val t = newTitle.trim()
                                    if (t.isNotEmpty()) {
                                        onAddTask(t, selectedDate)
                                        newTitle = ""
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = PrimaryTeal),
                                shape = RoundedCornerShape(14.dp),
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 14.dp),
                            ) {
                                Icon(Icons.Rounded.Add, contentDescription = "Add", tint = Color.White)
                            }
                        }
                    }

                    if (dayTasks.isEmpty()) {
                        item {
                            Text(
                                if (isTelugu) "ఈ తేదీకి పనులు లేవు." else "No tasks scheduled for this date.",
                                color = Ui.Muted,
                                fontSize = 13.sp,
                                modifier = Modifier.padding(vertical = 10.dp),
                            )
                        }
                    } else {
                        items(dayTasks, key = { it.id }) { task ->
                            PlannerTaskRow(task, isTelugu, onToggleTask, onDeleteTask)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PlannerTaskRow(
    task: LocalTask,
    isTelugu: Boolean,
    onToggle: (LocalTask) -> Unit,
    onDelete: (LocalTask) -> Unit,
) {
    val timeFmt = remember { DateTimeFormatter.ofPattern("hh:mm a", Locale.ENGLISH) }
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = Ui.Surface,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, Ui.Line, RoundedCornerShape(16.dp)),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .clip(CircleShape)
                    .background(if (task.completed) PrimaryTeal else Ui.PaleTeal)
                    .clickable { onToggle(task) },
                contentAlignment = Alignment.Center,
            ) {
                if (task.completed) {
                    Icon(Icons.Rounded.Check, contentDescription = "Done", tint = Color.White, modifier = Modifier.size(16.dp))
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    task.title,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 14.sp,
                    color = if (task.completed) Ui.Muted else Ui.Ink,
                    textDecoration = if (task.completed) TextDecoration.LineThrough else TextDecoration.None,
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(task.dueDate, fontSize = 11.sp, color = Ui.Muted)
                    task.reminderEpochMs?.let { epoch ->
                        val label = Instant.ofEpochMilli(epoch)
                            .atZone(ZoneId.systemDefault())
                            .toLocalTime()
                            .format(timeFmt)
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                            Icon(Icons.Rounded.NotificationsActive, contentDescription = null, tint = PrimaryTeal, modifier = Modifier.size(12.dp))
                            Text(label, fontSize = 11.sp, color = PrimaryTeal, fontWeight = FontWeight.Medium)
                        }
                    }
                }
            }
            IconButton(onClick = { onDelete(task) }, modifier = Modifier.size(36.dp)) {
                Icon(
                    Icons.Rounded.DeleteOutline,
                    contentDescription = if (isTelugu) "తొలగించు" else "Delete",
                    tint = Ui.Muted,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}
