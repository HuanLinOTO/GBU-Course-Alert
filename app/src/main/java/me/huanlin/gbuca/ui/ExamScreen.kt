package me.huanlin.gbuca.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import me.huanlin.gbuca.R
import me.huanlin.gbuca.domain.model.Exam
import java.time.format.DateTimeFormatter

/** 考试强调色（与周课表考试块一致）。 */
val examAccent = Color(0xFFD32F2F)

/** 考试强调色的当前主题版本：深色下用浅红，黑底才读得清。 */
@Composable
fun examAccentFor(dark: Boolean = isSystemInDarkTheme()): Color =
    if (dark) Color(0xFFFF8A80) else examAccent

private val examTimeFmt = DateTimeFormatter.ofPattern("HH:mm")
private val examDateFmt = DateTimeFormatter.ofPattern("M月d日")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExamScreen(vm: AppViewModel) {
    val termData by vm.termData.collectAsState()
    val ui by vm.ui.collectAsState()
    val exams = termData.exams

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.tab_exam)) },
                actions = {
                    if (ui.syncing) {
                        CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(12.dp))
                    } else {
                        TextButton(onClick = { vm.sync() }) { Text(stringResource(R.string.today_sync)) }
                    }
                },
            )
        },
    ) { padding ->
        if (exams.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                Text(
                    stringResource(R.string.exam_empty),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(exams, key = { it.kshkId }) { ExamCard(it) }
            }
        }
    }
}

@Composable
private fun ExamCard(exam: Exam) {
    val accent = examAccentFor()
    val dateText = exam.date?.format(examDateFmt) ?: stringResource(R.string.exam_date_tbd)
    val weekdayText = exam.weekday?.let { weekdayName(it) }.orEmpty()
    val timeText = if (exam.hasTime) {
        "${exam.startTime!!.format(examTimeFmt)}-${exam.endTime!!.format(examTimeFmt)}"
    } else {
        stringResource(R.string.exam_time_tbd)
    }
    val seatText = exam.seat?.let { stringResource(R.string.exam_seat, it) }
    val placeText = listOfNotNull(exam.room, seatText).joinToString(" · ")

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(12.dp),
    ) {
        Row(
            Modifier.padding(14.dp).height(IntrinsicSize.Min),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // 左侧专属区：日期 / 星期 / 考试时段
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(88.dp)) {
                Text(
                    dateText,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = accent,
                    maxLines = 1,
                )
                Text(weekdayText, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(
                    timeText,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                )
            }
            Spacer(Modifier.width(12.dp))
            Box(Modifier.width(4.dp).fillMaxHeight().background(accent, RoundedCornerShape(2.dp)))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    exam.courseName,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Medium,
                )
                exam.stage?.let {
                    Spacer(Modifier.height(4.dp))
                    StageBadge(it)
                }
                if (placeText.isNotEmpty()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        placeText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                exam.weekNumber?.let {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        stringResource(R.string.week_title, it),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun StageBadge(text: String) {
    val fg = examAccentFor()
    Box(
        Modifier.background(fg.copy(alpha = 0.15f), RoundedCornerShape(4.dp))
            .padding(horizontal = 6.dp, vertical = 1.dp)
    ) {
        Text(text, style = MaterialTheme.typography.labelSmall, color = fg, maxLines = 1)
    }
}
