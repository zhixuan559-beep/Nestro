package app.nestro.ui

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos

/**
 * Pure scroll position snapshot for preserving list/settings scroll state
 * across forward/back single-activity page transitions.
 */
internal data class ScrollPosition(
    val value: Int = 0,
    val index: Int = 0,
    val offset: Int = 0
)

/**
 * Pure state registry mapping a route/layer key to its last scroll position.
 * Forward navigation clears the destination's stale scroll (except root chat),
 * while back navigation preserves the destination's saved scroll position.
 */
internal class PageScrollPositionRegistry {
    private val positions = mutableMapOf<String, ScrollPosition>()

    fun saveScrollOffset(key: String, value: Int) {
        if (key.isBlank()) return
        val clamped = value.coerceAtLeast(0)
        val existing = positions[key]
        positions[key] = existing?.copy(value = clamped) ?: ScrollPosition(value = clamped)
    }

    fun saveLazyPosition(key: String, firstVisibleItemIndex: Int, firstVisibleItemScrollOffset: Int) {
        if (key.isBlank()) return
        val clampedIndex = firstVisibleItemIndex.coerceAtLeast(0)
        val clampedOffset = firstVisibleItemScrollOffset.coerceAtLeast(0)
        val existing = positions[key]
        positions[key] = existing?.copy(index = clampedIndex, offset = clampedOffset)
            ?: ScrollPosition(index = clampedIndex, offset = clampedOffset)
    }

    fun get(key: String): ScrollPosition = positions[key] ?: ScrollPosition()

    fun clear(key: String) {
        positions.remove(key)
    }

    fun clearPrefix(prefix: String) {
        if (prefix.isBlank()) return
        val keys = positions.keys.filter { it.startsWith(prefix) }
        keys.forEach(positions::remove)
    }

    fun onNavigate(fromKey: String, toKey: String, isBack: Boolean) {
        if (fromKey == toKey) return
        if (!isBack && !NavigationBackStack.isRoot(toKey)) {
            clear(toKey)
        }
    }

    fun exportSnapshot(): List<Any> {
        val snapshot = ArrayList<Any>(positions.size * 4)
        positions.forEach { (key, pos) ->
            snapshot.add(key)
            snapshot.add(pos.value)
            snapshot.add(pos.index)
            snapshot.add(pos.offset)
        }
        return snapshot
    }

    fun restoreSnapshot(raw: List<Any>) {
        positions.clear()
        var i = 0
        while (i + 3 < raw.size) {
            val key = raw[i] as? String
            val value = (raw[i + 1] as? Number)?.toInt()
            val index = (raw[i + 2] as? Number)?.toInt()
            val offset = (raw[i + 3] as? Number)?.toInt()
            if (!key.isNullOrBlank() && value != null && index != null && offset != null) {
                positions[key] = ScrollPosition(
                    value = value.coerceAtLeast(0),
                    index = index.coerceAtLeast(0),
                    offset = offset.coerceAtLeast(0)
                )
            }
            i += 4
        }
    }

    companion object {
        val Saver: Saver<PageScrollPositionRegistry, Any> = listSaver(
            save = { it.exportSnapshot() },
            restore = { raw -> PageScrollPositionRegistry().apply { restoreSnapshot(raw) } }
        )
    }
}

internal val LocalPageScrollPositionRegistry = staticCompositionLocalOf<PageScrollPositionRegistry?> { null }

/**
 * Creates a [ScrollState] that saves its offset continuously into [LocalPageScrollPositionRegistry]
 * and restores the saved offset once [contentReady] is true and layout has measured.
 */
@Composable
internal fun rememberPreservedScrollState(
    key: String,
    contentReady: Boolean = true
): ScrollState {
    val registry = LocalPageScrollPositionRegistry.current
    val initial = registry?.get(key)?.value ?: 0
    val scrollState = if (registry == null) {
        rememberSaveable(key, saver = ScrollState.Saver) { ScrollState(initial = 0) }
    } else {
        remember(key) { ScrollState(initial = initial) }
    }
    val latestContentReady by rememberUpdatedState(contentReady)
    var pendingRestore by remember(key) { mutableStateOf(initial > 0) }
    LaunchedEffect(key, scrollState, registry) {
        if (registry != null) {
            snapshotFlow { scrollState.value }.collect { value ->
                if (value > 0 || (latestContentReady && !pendingRestore)) {
                    registry.saveScrollOffset(key, value)
                }
            }
        }
    }
    LaunchedEffect(key, contentReady, registry) {
        if (registry != null && contentReady) {
            val target = registry.get(key).value
            if (target > 0 && scrollState.value == 0) {
                withFrameNanos { }
                scrollState.scrollTo(target)
            }
            pendingRestore = false
        }
    }
    DisposableEffect(key, scrollState, registry) {
        onDispose {
            if (registry != null && (scrollState.value > 0 || (latestContentReady && !pendingRestore))) {
                registry.saveScrollOffset(key, scrollState.value)
            }
        }
    }
    return scrollState
}

/**
 * Creates a [LazyListState] that saves its first visible item/offset into [LocalPageScrollPositionRegistry]
 * and restores it once [contentReady] is true and items are laid out.
 */
@Composable
internal fun rememberPreservedLazyListState(
    key: String,
    contentReady: Boolean = true
): LazyListState {
    val registry = LocalPageScrollPositionRegistry.current
    val saved = registry?.get(key) ?: ScrollPosition()
    val listState = if (registry == null) {
        rememberSaveable(key, saver = LazyListState.Saver) { LazyListState() }
    } else {
        remember(key) {
            LazyListState(
                firstVisibleItemIndex = saved.index,
                firstVisibleItemScrollOffset = saved.offset
            )
        }
    }
    val latestContentReady by rememberUpdatedState(contentReady)
    var pendingRestore by remember(key) { mutableStateOf(saved.index > 0 || saved.offset > 0) }
    LaunchedEffect(key, listState, registry) {
        if (registry != null) {
            snapshotFlow { listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset }
                .collect { (index, offset) ->
                    if (index > 0 || offset > 0 || (latestContentReady && !pendingRestore)) {
                        registry.saveLazyPosition(key, index, offset)
                    }
                }
        }
    }
    LaunchedEffect(key, contentReady, registry) {
        if (registry != null && contentReady) {
            val target = registry.get(key)
            if ((target.index > 0 || target.offset > 0) &&
                listState.firstVisibleItemIndex == 0 &&
                listState.firstVisibleItemScrollOffset == 0
            ) {
                withFrameNanos { }
                listState.scrollToItem(target.index, target.offset)
            }
            pendingRestore = false
        }
    }
    DisposableEffect(key, listState, registry) {
        onDispose {
            if (registry != null) {
                val index = listState.firstVisibleItemIndex
                val offset = listState.firstVisibleItemScrollOffset
                if (index > 0 || offset > 0 || (latestContentReady && !pendingRestore)) {
                    registry.saveLazyPosition(key, index, offset)
                }
            }
        }
    }
    return listState
}
