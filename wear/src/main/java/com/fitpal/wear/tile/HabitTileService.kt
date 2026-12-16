package com.fitpal.wear.tile

import androidx.concurrent.futures.CallbackToFutureAdapter
import androidx.wear.protolayout.ActionBuilders
import androidx.wear.protolayout.ColorBuilders
import androidx.wear.protolayout.DimensionBuilders
import androidx.wear.protolayout.LayoutElementBuilders
import androidx.wear.protolayout.ModifiersBuilders
import androidx.wear.protolayout.ResourceBuilders
import androidx.wear.protolayout.TimelineBuilders
import androidx.wear.protolayout.material.CompactChip
import androidx.wear.protolayout.material.Text
import androidx.wear.protolayout.material.Typography
import androidx.wear.tiles.RequestBuilders
import androidx.wear.tiles.TileBuilders
import androidx.wear.tiles.TileService
import com.fitpal.shared.StatsSnapshot
import com.fitpal.wear.SnackPauseActivity
import com.fitpal.wear.data.WearStats
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * "Your new habit" on the wrist (spec 21, the user kept it): the habit in a few words, and "I want a snack", which opens
 * the snack pause on the watch. Refreshed when the phone pushes a new snapshot.
 */
class HabitTileService : TileService() {
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    override fun onTileRequest(requestParams: RequestBuilders.TileRequest): ListenableFuture<TileBuilders.Tile> =
        CallbackToFutureAdapter.getFuture { completer ->
            val job = scope.launch {
                runCatching {
                    val snapshot = WearStats.latest(this@HabitTileService)
                    completer.set(
                        TileBuilders.Tile.Builder()
                            .setResourcesVersion(RESOURCES_VERSION)
                            .setTileTimeline(TimelineBuilders.Timeline.fromLayoutElement(layout(snapshot, requestParams.deviceConfiguration)))
                            .build()
                    )
                }.onFailure { completer.setException(it) }
            }
            job.invokeOnCompletion { cause -> if (cause != null) completer.setException(cause) }
            "HabitTileRequest"
        }

    override fun onTileResourcesRequest(requestParams: RequestBuilders.ResourcesRequest): ListenableFuture<ResourceBuilders.Resources> =
        CallbackToFutureAdapter.getFuture { completer ->
            completer.set(ResourceBuilders.Resources.Builder().setVersion(RESOURCES_VERSION).build())
            "HabitTileResources"
        }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun layout(snapshot: StatsSnapshot?, device: androidx.wear.protolayout.DeviceParametersBuilders.DeviceParameters): LayoutElementBuilders.LayoutElement {
        val cream = ColorBuilders.argb(0xFFF2E7D5.toInt())
        val gold = ColorBuilders.argb(0xFFF3CE7C.toInt())
        val habit = snapshot?.habitShort.orEmpty()
        val col = LayoutElementBuilders.Column.Builder()
            .setWidth(DimensionBuilders.expand())
            .setHeight(DimensionBuilders.expand())
            .setHorizontalAlignment(LayoutElementBuilders.HORIZONTAL_ALIGN_CENTER)
        col.addContent(Text.Builder(this, "YOUR NEW HABIT").setColor(gold).setTypography(Typography.TYPOGRAPHY_CAPTION2).build())
        col.addContent(spacer(4f))
        col.addContent(
            Text.Builder(this, habit.ifBlank { "None yet. Your coach will suggest one." })
                .setColor(cream).setMaxLines(3)
                .setTypography(if (habit.isBlank()) Typography.TYPOGRAPHY_CAPTION1 else Typography.TYPOGRAPHY_TITLE3)
                .build()
        )
        col.addContent(spacer(8f))
        col.addContent(
            CompactChip.Builder(this, "I want a snack", snackClickable(), device)
                .build()
        )
        return col.build()
    }

    private fun snackClickable(): ModifiersBuilders.Clickable =
        ModifiersBuilders.Clickable.Builder()
            .setId("snack_pause")
            .setOnClick(
                ActionBuilders.LaunchAction.Builder()
                    .setAndroidActivity(
                        ActionBuilders.AndroidActivity.Builder()
                            .setPackageName(packageName)
                            .setClassName(SnackPauseActivity::class.java.name)
                            .build()
                    )
                    .build()
            )
            .build()

    private fun spacer(dp: Float): LayoutElementBuilders.LayoutElement =
        LayoutElementBuilders.Spacer.Builder().setHeight(DimensionBuilders.dp(dp)).build()

    companion object {
        private const val RESOURCES_VERSION = "1"
    }
}
