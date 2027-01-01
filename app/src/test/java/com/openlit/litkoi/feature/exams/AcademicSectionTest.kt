package com.openlit.litkoi.feature.exams

import com.openlit.litkoi.feature.overview.OverviewTarget
import com.openlit.litkoi.model.NavPage
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AcademicSectionTest {

    @Test
    fun `fromRoute maps academic routes case-insensitively and ignores others`() {
        assertEquals(AcademicSection.Exams, AcademicSection.fromRoute("exam"))
        assertEquals(AcademicSection.Exams, AcademicSection.fromRoute("exams"))
        assertEquals(AcademicSection.Exams, AcademicSection.fromRoute(" EXAMS "))
        assertEquals(AcademicSection.Homework, AcademicSection.fromRoute("homework"))
        assertEquals(AcademicSection.Homework, AcademicSection.fromRoute(" Homework "))
        assertNull(AcademicSection.fromRoute("overview"))
        assertNull(AcademicSection.fromRoute("schedule"))
        assertNull(AcademicSection.fromRoute(""))
        assertNull(AcademicSection.fromRoute(null))
    }

    @Test
    fun `fromIndex falls back to Homework for unknown index`() {
        assertEquals(AcademicSection.Homework, AcademicSection.fromIndex(0))
        assertEquals(AcademicSection.Exams, AcademicSection.fromIndex(1))
        assertEquals(AcademicSection.Homework, AcademicSection.fromIndex(-1))
        assertEquals(AcademicSection.Homework, AcademicSection.fromIndex(99))
    }

    @Test
    fun `NavPage fromRoute maps exam exams and homework to Exams page`() {
        assertEquals(NavPage.Exams, NavPage.fromRoute("exam"))
        assertEquals(NavPage.Exams, NavPage.fromRoute("exams"))
        assertEquals(NavPage.Exams, NavPage.fromRoute("homework"))
    }

    @Test
    fun `Overview targets map to matching page and academic section`() {
        assertEquals(NavPage.Exams, NavPage.fromRoute(OverviewTarget.Exams.route))
        assertEquals(AcademicSection.Exams, AcademicSection.fromRoute(OverviewTarget.Exams.route))
        assertEquals(NavPage.Exams, NavPage.fromRoute(OverviewTarget.Homework.route))
        assertEquals(AcademicSection.Homework, AcademicSection.fromRoute(OverviewTarget.Homework.route))
    }

    @Test
    fun `Overview cards and NativeApp wire academic section routing`() {
        val overviewCards = File("src/main/java/com/openlit/litkoi/feature/overview/OverviewCardsSection.kt").readText()
        val examsCardBlock = overviewCards.substringAfter("internal fun ExamsCard(")
            .substringBefore("internal fun HomeworkCard(")
        val homeworkCardBlock = overviewCards.substringAfter("internal fun HomeworkCard(")
        assertTrue(
            "ExamsCard should navigate with OverviewTarget.Exams",
            examsCardBlock.contains("onOpenTarget(OverviewTarget.Exams)"),
        )
        assertTrue(
            "HomeworkCard should navigate with OverviewTarget.Homework",
            homeworkCardBlock.contains("onOpenTarget(OverviewTarget.Homework)"),
        )

        val nativeApp = File("src/main/java/com/openlit/litkoi/ui/native/NativeApp.kt").readText()
        assertTrue(nativeApp.contains("AcademicSection.fromRoute"))
        assertTrue(nativeApp.contains("selectedSection = academicSection"))
        assertTrue(nativeApp.contains("onSelectSection ="))
    }
}
