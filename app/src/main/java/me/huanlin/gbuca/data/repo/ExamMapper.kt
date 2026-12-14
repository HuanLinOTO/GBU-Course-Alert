package me.huanlin.gbuca.data.repo

import me.huanlin.gbuca.data.remote.KsxxItem
import me.huanlin.gbuca.domain.model.Exam
import java.time.LocalDate
import java.time.LocalTime

/**
 * 教务考试信息 → [Exam] 的纯映射（不依赖 Android，便于单测）。
 * 服务端字段为扁平中文键（KSRQ/KSJTSJ/JXCDMC…），日期与时间以字符串给出。
 */
object ExamMapper {

    /** KSHKID 前缀 `2026-2027-1-…` → 学期代码 `2026-20271`；无法识别返回 null。 */
    fun termOfKshkId(kshkId: String): String? {
        val m = Regex("""^(\d{4}-\d{4})-([12])-""").find(kshkId.trim()) ?: return null
        return m.groupValues[1] + m.groupValues[2]
    }

    /** `09:00-11:00` → (09:00, 11:00)；缺失或格式不符返回 null。 */
    fun parseTimeRange(raw: String?): Pair<LocalTime, LocalTime>? {
        if (raw.isNullOrBlank()) return null
        val m = Regex("""(\d{1,2}):(\d{2})\s*[-~～－—至]+\s*(\d{1,2}):(\d{2})""").find(raw) ?: return null
        val (h1, m1, h2, m2) = m.destructured
        val start = runCatching { LocalTime.of(h1.toInt(), m1.toInt()) }.getOrNull() ?: return null
        val end = runCatching { LocalTime.of(h2.toInt(), m2.toInt()) }.getOrNull() ?: return null
        return start to end
    }

    /** `2026-12-29`（容忍 `2026/12/29`、`2026-12-29 00:00:00`）→ LocalDate；无法解析返回 null。 */
    fun parseDate(raw: String?): LocalDate? {
        if (raw.isNullOrBlank()) return null
        val m = Regex("""(\d{4})[-/](\d{1,2})[-/](\d{1,2})""").find(raw) ?: return null
        val (y, mo, d) = m.destructured
        return runCatching { LocalDate.of(y.toInt(), mo.toInt(), d.toInt()) }.getOrNull()
    }

    /** `星期二` / `周二` → 2；无法识别返回 null。 */
    fun parseWeekday(raw: String?): Int? {
        val s = raw?.trim().orEmpty()
        if (s.isEmpty()) return null
        // 注意别用 '一'..'日' 之类的字符区间：'周'/'星' 也落在区间内，会先命中它们
        return when {
            s.contains('一') -> 1
            s.contains('二') -> 2
            s.contains('三') -> 3
            s.contains('四') -> 4
            s.contains('五') -> 5
            s.contains('六') -> 6
            s.contains('日') || s.contains('天') -> 7
            else -> null
        }
    }

    /** `B304 座位号：21号` → `21号`。 */
    fun parseSeat(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val m = Regex("""座位号\s*[:：]?\s*([0-9A-Za-z\-]+)""").find(raw) ?: return null
        return m.groupValues[1].takeIf { it.isNotBlank() }?.let { if (it.endsWith("号")) it else "${it}号" }
    }

    /** 地点：`教学楼` + `B304` → `教学楼 B304`；无教室号时取场地全称去掉座位号部分。 */
    fun parseRoom(item: KsxxItem): String? {
        val jxl = item.jxlmc?.trim().orEmpty()
        val cddm = item.cddm?.trim().orEmpty()
        if (cddm.isNotEmpty()) return listOf(jxl, cddm).filter { it.isNotEmpty() }.joinToString(" ")
        val full = item.jxcdmc?.trim().orEmpty()
        if (full.isEmpty()) return null
        return full.replace(Regex("""\s*座位号.*$"""), "").trim().takeIf { it.isNotEmpty() }
    }

    /**
     * 单条映射。学期不明的记录回退到 [fallbackXnxq]（接口不分学期）；
     * 课程名与考试日期都拿不到时返回 null（无法展示也无从定位）。
     */
    fun toExam(item: KsxxItem, fallbackXnxq: String): Exam? {
        val date = parseDate(item.ksrq)
        val name = item.kcmc.trim()
        if (name.isEmpty() && date == null) return null
        val range = parseTimeRange(item.ksjtsj)
        return Exam(
            kshkId = item.kshkid.ifBlank { "${item.kcdm ?: name}-${item.ksrq ?: ""}" },
            xnxq = termOfKshkId(item.kshkid) ?: fallbackXnxq,
            courseCode = item.kcdm?.trim()?.takeIf { it.isNotEmpty() },
            courseName = name,
            courseNameEn = item.kcmcEn?.trim()?.takeIf { it.isNotEmpty() },
            stage = item.kssjdmc?.trim()?.takeIf { it.isNotEmpty() },
            date = date,
            weekday = date?.dayOfWeek?.value ?: parseWeekday(item.xqjmc),
            startTime = range?.first,
            endTime = range?.second,
            weekNumber = item.djz,
            room = parseRoom(item),
            seat = parseSeat(item.jxcdmc),
            campus = item.xiaoqubmc?.trim()?.takeIf { it.isNotEmpty() },
        )
    }

    /** 批量映射并只保留属于 [xnxq] 学期的考试，按日期+时间排序。 */
    fun parse(items: List<KsxxItem>, xnxq: String): List<Exam> =
        items.mapNotNull { toExam(it, xnxq) }
            .filter { it.xnxq == xnxq }
            .distinctBy { it.kshkId }
            .sortedWith(compareBy({ it.date ?: LocalDate.MAX }, { it.startTime ?: LocalTime.MAX }))
}
