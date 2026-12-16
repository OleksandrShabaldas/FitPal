package com.fitpal.app.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * A menu the coach read (spec 20 §4, K1 "keep as text"): the whole menu and the picks as JSON
 * ([com.fitpal.app.domain.model.MenuAnswer]), never the photos or the PDF. "Recent menus" on the Coach tab.
 */
@Entity(tableName = "menu_scans")
data class MenuScanEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val createdAt: Long = System.currentTimeMillis(),
    val restaurant: String,
    val answerJson: String,
    /** ONLINE / OFFLINE, for the model badge. */
    val source: String? = null,
    val model: String? = null,
    val fancy: String = ""
)
