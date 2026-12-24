package com.fitpal.app.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * One FitLand world (docs/redesign/game/spec.md): a land lasts a year. [state] is the game's own JSON, written by the
 * page after every change and read by nobody else in the app but [nextDate] and the few numbers the widget shows. The
 * row with [endedAt] = null is the land being played; finished ones stay for the notebook. Backed up.
 */
@Entity(tableName = "lands")
data class LandEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** The year it ends in: "Your land of 2027". */
    val year: Int,
    val state: String,
    /** The first day whose food hasn't become a tile yet (ISO), so the app knows how far back to look. */
    val nextDate: String,
    /** The last day it was played (ISO): that day's card tasks are judged on the next visit. */
    val playedDate: String,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val endedAt: Long? = null,
    /** A picture of the finished land (a file in the app's storage). */
    val picturePath: String? = null
)
