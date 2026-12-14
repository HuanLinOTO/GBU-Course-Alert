package me.huanlin.gbuca.domain.model

import java.time.LocalDate
import java.time.LocalTime
import java.time.temporal.ChronoUnit

data class Course(
    val rwh: String,
    val xnxq: String,
    val name: String,
    val nameEn: String?,
    val code: String?,
    val seq: String?,
    val className: String?,
    val credits: Double,
    val hours: Double,
    val nature: String?,
    val category: String?,
    val college: String?,
    val enrollTime: String?,
    val capacity: Int?,
    val enrolled: Int?,
    val rawKcxx: String,
    val unparsed: List<String>,
)

data class Meeting(
    val rwh: String,
    val role: String,
    val teachers: List<String>,
    val weeks: Set<Int>,
    val weekday: Int,
    val startPeriod: Int,
    val endPeriod: Int,
    val startTime: LocalTime,
    val endTime: LocalTime,
    val room: String?,
    val rawText: String,
) {
    val durationMinutes: Long get() = ChronoUnit.MINUTES.between(startTime, endTime)

    /** 课次时段标识（星期-开始-角色）：课表页点击跳详情时定位并高亮对应课次。 */
    val slotKey: String get() = "$weekday-$startTime-$role"
}

data class TermData(
    val courses: List<Course>,
    val meetings: List<Meeting>,
    val exams: List<Exam> = emptyList(),
) {
    val courseByRwh: Map<String, Course> by lazy { courses.associateBy { it.rwh } }
}

/**
 * 一场考试（教务「个人考试查询」）。
 * 时间为空表示教务未给出具体时段（如「见备注」），此时只做列表展示、不进周课表时间轴。
 */
data class Exam(
    /** 考试安排唯一键（含学期/课程/批次），如 2026-2027-1-MATH103-04-JZ-1-1-001-0。 */
    val kshkId: String,
    val xnxq: String,
    val courseCode: String?,
    val courseName: String,
    val courseNameEn: String?,
    /** 考试阶段：期末考试 / 期中考试 … */
    val stage: String?,
    val date: LocalDate?,
    /** 1=周一 … 7=周日；日期缺失时取教务给出的星期，两者皆无则 null。 */
    val weekday: Int?,
    val startTime: LocalTime?,
    val endTime: LocalTime?,
    /** 教务口径的周次（与教务页「17周」一致）。 */
    val weekNumber: Int?,
    /** 地点：教学楼 + 教室，如「教学楼 B304」。 */
    val room: String?,
    /** 座位号，如「21号」。 */
    val seat: String?,
    val campus: String?,
) {
    val hasTime: Boolean get() = startTime != null && endTime != null
}
