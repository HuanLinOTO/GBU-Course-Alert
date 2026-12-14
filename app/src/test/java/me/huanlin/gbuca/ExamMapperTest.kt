package me.huanlin.gbuca

import kotlinx.serialization.json.Json
import me.huanlin.gbuca.data.remote.KsxxItem
import me.huanlin.gbuca.data.repo.ExamMapper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

class ExamMapperTest {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    /** component/queryKsxxByXs 真实响应样本（2026-2027-1，测试账号 26100070，2026-09 抓取）。 */
    private val sample = """
        [{"KCDM":"MATH103","KSJC":2,"XQJMC_EN":"星期二","YHID":"57A384A0930323A5E0630100007FF2AEVH0WZWITYY","KSRQ":"2026-12-29","KSSJDMC_EN":"Final exam","XIAOQUBMC_EN":null,"KCMC":"线性代数","DJZ":17,"XNXQMC":"2026秋季","JSJC":5,"KSJTSJ":"09:00-11:00","KSHKID":"2026-2027-1-MATH103-04-JZ-1-1-001-0","XIAOQUBMC":"松山湖校区","KSRQ2":"12月29日","JXLMC":"教学楼","KSSJDMC":"期末考试","JXCDMC":"B304 座位号：21号","CDDM":"B304","XQJMC":"星期二","KCMC_EN":"Linear Algebra"},
        {"KCDM":"MATH101","KSRQ":"2026-12-31","KCMC":"高等数学1","DJZ":17,"KSJTSJ":"14:30-16:30","KSHKID":"2026-2027-1-MATH101-04-JZ-1-1-001-0","XIAOQUBMC":"松山湖校区","JXLMC":"教学楼","KSSJDMC":"期末考试","JXCDMC":"B304 座位号：16号","CDDM":"B304","XQJMC":"星期四","KCMC_EN":"Advanced Mathematics I"},
        {"KCDM":"CS101","KSRQ":"2027-01-06","KCMC":"计算机科学导论（上）","DJZ":18,"KSJTSJ":"09:30-12:00","KSHKID":"2026-2027-1-CS101-04-JZ-1-1-001-0","XIAOQUBMC":"松山湖校区","JXLMC":"教学楼","KSSJDMC":"期末考试","JXCDMC":"B305 座位号：34号","CDDM":"B305","XQJMC":"星期三"},
        {"KCDM":"PHY101","KSRQ":"2027-01-08","KCMC":"物理原理1","DJZ":18,"KSJTSJ":"09:00-11:00","KSHKID":"2026-2027-1-PHY101-04-JZ-1-1-002-0","XIAOQUBMC":"松山湖校区","JXLMC":"教学楼","KSSJDMC":"期末考试","JXCDMC":"B304 座位号：39号","CDDM":"B304","XQJMC":"星期五"}]
    """.trimIndent()

    @Test
    fun `解析真实响应为四场考试`() {
        val items = json.decodeFromString<List<KsxxItem>>(sample)
        val exams = ExamMapper.parse(items, "2026-20271")

        assertEquals(4, exams.size)
        val first = exams.first()
        assertEquals("线性代数", first.courseName)
        assertEquals("MATH103", first.courseCode)
        assertEquals(LocalDate.of(2026, 12, 29), first.date)
        assertEquals(2, first.weekday)          // 2026-12-29 是星期二
        assertEquals(LocalTime.of(9, 0), first.startTime)
        assertEquals(LocalTime.of(11, 0), first.endTime)
        assertEquals(17, first.weekNumber)
        assertEquals("教学楼 B304", first.room)
        assertEquals("21号", first.seat)
        assertEquals("期末考试", first.stage)
        assertEquals("松山湖校区", first.campus)
        assertEquals("2026-20271", first.xnxq)
    }

    @Test
    fun `按学期过滤并保持日期时间顺序`() {
        val items = json.decodeFromString<List<KsxxItem>>(sample)
        val exams = ExamMapper.parse(items, "2026-20272")
        assertTrue(exams.isEmpty())

        val ordered = ExamMapper.parse(items, "2026-20271")
        assertEquals(listOf("MATH103", "MATH101", "CS101", "PHY101"), ordered.map { it.courseCode })
    }

    @Test
    fun `时间与日期解析容错`() {
        assertEquals(LocalTime.of(9, 0) to LocalTime.of(11, 30), ExamMapper.parseTimeRange("09:00-11:30"))
        assertEquals(LocalTime.of(14, 30) to LocalTime.of(16, 30), ExamMapper.parseTimeRange("14:30~16:30"))
        assertNull(ExamMapper.parseTimeRange("见备注"))
        assertNull(ExamMapper.parseTimeRange(null))

        assertEquals(LocalDate.of(2026, 12, 29), ExamMapper.parseDate("2026-12-29"))
        assertEquals(LocalDate.of(2026, 12, 29), ExamMapper.parseDate("2026/12/29 00:00:00"))
        assertNull(ExamMapper.parseDate("待定"))

        assertEquals(3, ExamMapper.parseWeekday("星期三"))
        assertEquals(7, ExamMapper.parseWeekday("周日"))
        assertNull(ExamMapper.parseWeekday(""))

        assertEquals("21号", ExamMapper.parseSeat("B304 座位号：21号"))
        assertEquals("A-12号", ExamMapper.parseSeat("座位号 A-12"))
        assertNull(ExamMapper.parseSeat("B304"))
    }

    @Test
    fun `学期前缀与缺失字段兜底`() {
        assertEquals("2026-20271", ExamMapper.termOfKshkId("2026-2027-1-MATH103-04-JZ-1-1-001-0"))
        assertEquals("2025-20262", ExamMapper.termOfKshkId("2025-2026-2-X-1"))
        assertNull(ExamMapper.termOfKshkId("MATH103"))

        // 时间缺失、无座位号：仍应生成记录（列表可见，但不进时间轴）
        val raw = json.decodeFromString<List<KsxxItem>>(
            """[{"KCDM":"GEC06A","KCMC":"人工智能研讨课1","KSRQ":"2027-01-12","KSHKID":"2026-2027-1-GEC06A-01-JZ-1-1-001-0","JXLMC":null,"JXCDMC":"待定","CDDM":null}]""",
        )
        val exam = ExamMapper.parse(raw, "2026-20271").single()
        assertEquals(false, exam.hasTime)
        assertNull(exam.startTime)
        assertEquals("待定", exam.room)
        assertNull(exam.seat)
        assertEquals(2, exam.weekday)           // 2027-01-12 是星期二
    }
}
