package com.fitpal.app.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * One habit (spec 21). At most one ACTIVE and one PROPOSED at a time ([com.fitpal.app.domain.model.HabitStatus] names
 * in [status]); BUILT ones are "Habits you've built". [measure] is [com.fitpal.app.domain.model.HabitMeasure.encode].
 * Backed up.
 */
@Entity(tableName = "habits")
data class HabitEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val text: String,
    val short: String,
    val reason: String = "",
    /** The other reasons the coach offered (JSON array), for the Edit sheet's chips. */
    val reasonsJson: String = "[]",
    val cue: String = "",
    val cueKind: String = "NONE",
    val cueDone: Boolean = false,
    val why: String = "",
    val tipsJson: String = "[]",
    val meal: String = "any",
    val measure: String = "NONE",
    val status: String,
    val proposedAt: Long = System.currentTimeMillis(),
    val startedAt: Long? = null,
    val endedAt: Long? = null,
    /** The person's own notes ("Your notes"); the coach reads them. */
    val notes: String = "",
    /** The person changed the wording. */
    val mineText: Boolean = false,
    /** The overview period key whose question asked "does it happen on its own now?" — its answer decides. */
    val graduationAskedFor: String? = null,
    val source: String? = null,
    val model: String? = null
)
