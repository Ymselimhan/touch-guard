package com.touchguard.wear

import androidx.wear.protolayout.ActionBuilders
import androidx.wear.protolayout.ColorBuilders.argb
import androidx.wear.protolayout.DimensionBuilders.dp
import androidx.wear.protolayout.DimensionBuilders.expand
import androidx.wear.protolayout.DimensionBuilders.sp
import androidx.wear.protolayout.LayoutElementBuilders
import androidx.wear.protolayout.ModifiersBuilders
import androidx.wear.protolayout.ResourceBuilders
import androidx.wear.protolayout.TimelineBuilders
import androidx.wear.tiles.RequestBuilders
import androidx.wear.tiles.TileBuilders
import androidx.wear.tiles.TileService
import com.google.common.util.concurrent.ListenableFuture
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit

class TouchGuardTileService : TileService() {

    override fun onTileRequest(requestParams: RequestBuilders.TileRequest): ListenableFuture<TileBuilders.Tile> {
        when (requestParams.currentState.lastClickableId) {
            ID_FREEZE -> {
                WatchGuardClient.sendCommand(
                    applicationContext,
                    WatchGuardClient.PATH_CMD_FREEZE,
                    "toggle"
                )
            }
            ID_LOCK -> {
                WatchGuardClient.sendCommand(
                    applicationContext,
                    WatchGuardClient.PATH_CMD_LOCK_SCREEN,
                    "now"
                )
            }
        }

        val state = WatchGuardClient.uiState.value
        val isLocked = state.mode != GuardMode.NONE

        val freezeBg = if (isLocked) 0xFFDC2626.toInt() else 0xFFF59E0B.toInt()
        val freezeFg = if (isLocked) 0xFFFFFFFF.toInt() else 0xFF090D16.toInt()
        val freezeLabel = if (isLocked) "KİLİDİ AÇ" else "DONDUR"

        val root = LayoutElementBuilders.Box.Builder()
            .setWidth(expand())
            .setHeight(expand())
            .setHorizontalAlignment(LayoutElementBuilders.HORIZONTAL_ALIGN_CENTER)
            .setVerticalAlignment(LayoutElementBuilders.VERTICAL_ALIGN_CENTER)
            .addContent(
                LayoutElementBuilders.Column.Builder()
                    .setHorizontalAlignment(LayoutElementBuilders.HORIZONTAL_ALIGN_CENTER)
                    .addContent(
                        LayoutElementBuilders.Text.Builder()
                            .setText("TouchGuard")
                            .setFontStyle(
                                LayoutElementBuilders.FontStyle.Builder()
                                    .setSize(sp(12f))
                                    .setColor(argb(0xFF94A3B8.toInt()))
                                    .build()
                            )
                            .build()
                    )
                    .addContent(spacer(8f))
                    .addContent(tileButton(ID_FREEZE, freezeLabel, freezeBg, freezeFg, 136f, 44f))
                    .addContent(spacer(8f))
                    .addContent(tileButton(ID_LOCK, "EKRANI KİLİTLE", 0xFF1E293B.toInt(), 0xFFFFFFFF.toInt(), 136f, 38f))
                    .build()
            )
            .build()

        val timeline = TimelineBuilders.Timeline.Builder()
            .addTimelineEntry(
                TimelineBuilders.TimelineEntry.Builder()
                    .setLayout(LayoutElementBuilders.Layout.Builder().setRoot(root).build())
                    .build()
            )
            .build()

        return immediateFuture(
            TileBuilders.Tile.Builder()
                .setResourcesVersion(RESOURCES_VERSION)
                .setTileTimeline(timeline)
                .build()
        )
    }

    override fun onTileResourcesRequest(
        requestParams: RequestBuilders.ResourcesRequest
    ): ListenableFuture<ResourceBuilders.Resources> {
        return immediateFuture(
            ResourceBuilders.Resources.Builder()
                .setVersion(RESOURCES_VERSION)
                .build()
        )
    }

    private fun tileButton(
        id: String,
        label: String,
        bgColor: Int,
        textColor: Int,
        widthDp: Float,
        heightDp: Float
    ): LayoutElementBuilders.LayoutElement {
        val clickable = ModifiersBuilders.Clickable.Builder()
            .setId(id)
            .setOnClick(ActionBuilders.LoadAction.Builder().build())
            .build()

        val modifiers = ModifiersBuilders.Modifiers.Builder()
            .setClickable(clickable)
            .setBackground(
                ModifiersBuilders.Background.Builder()
                    .setColor(argb(bgColor))
                    .setCorner(ModifiersBuilders.Corner.Builder().setRadius(dp(22f)).build())
                    .build()
            )
            .build()

        return LayoutElementBuilders.Box.Builder()
            .setWidth(dp(widthDp))
            .setHeight(dp(heightDp))
            .setHorizontalAlignment(LayoutElementBuilders.HORIZONTAL_ALIGN_CENTER)
            .setVerticalAlignment(LayoutElementBuilders.VERTICAL_ALIGN_CENTER)
            .setModifiers(modifiers)
            .addContent(
                LayoutElementBuilders.Text.Builder()
                    .setText(label)
                    .setFontStyle(
                        LayoutElementBuilders.FontStyle.Builder()
                            .setSize(sp(13f))
                            .setWeight(LayoutElementBuilders.FONT_WEIGHT_BOLD)
                            .setColor(argb(textColor))
                            .build()
                    )
                    .build()
            )
            .build()
    }

    private fun spacer(heightDp: Float): LayoutElementBuilders.LayoutElement {
        return LayoutElementBuilders.Spacer.Builder()
            .setWidth(dp(1f))
            .setHeight(dp(heightDp))
            .build()
    }

    private fun <T> immediateFuture(value: T): ListenableFuture<T> = object : ListenableFuture<T> {
        override fun addListener(listener: Runnable, executor: Executor) = executor.execute(listener)
        override fun cancel(mayInterruptIfRunning: Boolean) = false
        override fun isCancelled() = false
        override fun isDone() = true
        override fun get(): T = value
        override fun get(timeout: Long, unit: TimeUnit): T = value
    }

    companion object {
        private const val RESOURCES_VERSION = "1"
        private const val ID_FREEZE = "tg_toggle_freeze"
        private const val ID_LOCK = "tg_lock_screen"
    }
}
