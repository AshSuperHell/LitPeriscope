package com.openlit.litkoi.core.model

import kotlinx.serialization.Serializable

@Serializable
data class GradeItem(
    val course: String,
    val credit: Double,
    val score: Double? = null,
    val scoreText: String = "",
    val gp: Double? = null,
)

@Serializable
data class GradeStat(
    val courses: Int = 0,
    val credit: Double = 0.0,
    val avg: Double? = null,
    val gpa: Double? = null,
    val excellent: Int = 0,
)

@Serializable
data class GradeTerm(
    val name: String,
    val label: String,
    val items: List<GradeItem>,
    val stat: GradeStat,
)

@Serializable
data class Grades(
    val terms: List<GradeTerm> = emptyList(),
    val stat: GradeStat = GradeStat(),
)
