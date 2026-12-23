package live.tufan.app.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import live.tufan.app.ui.theme.LocalIsTv
import live.tufan.app.ui.FocusMemory
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.node.ModifierNodeElement

/**
 * How lists move on TV.
 *
 * Rows: the selected tile always sits in the same spot at the left, and the row glides under it.
 * Pages: nothing moves while the selected row is comfortably on screen; when it isn't, the page
 * glides so the row sits about a third of the way down (its title stays visible).
 */

@OptIn(ExperimentalFoundationApi::class)
class RowGlide(private val startPx: Float) : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
        if (size >= containerSize - startPx) return offset
        return offset - startPx
    }
}

@OptIn(ExperimentalFoundationApi::class)
object PageGlide : BringIntoViewSpec {
    // A short eased slide between rows (rows themselves keep the quick default motion).
    @Suppress("OVERRIDE_DEPRECATION", "DEPRECATION")
    override val scrollAnimationSpec: AnimationSpec<Float> =
        tween(durationMillis = 220, easing = androidx.compose.animation.core.CubicBezierEasing(0.2f, 0f, 0f, 1f))

    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
        val top = containerSize * 0.10f
        val bottom = containerSize * 0.72f
        // fully inside the comfortable area: don't move at all
        if (offset >= top && offset + size <= bottom) return 0f
        val target = containerSize * 0.30f
        if (size > containerSize - target) {
            // tall item (e.g. the featured banner): just bring it fully on screen
            return if (offset < 0) offset else (offset + size - containerSize).coerceAtLeast(0f)
        }
        return offset - target
    }
}

/** Remembers which tile of a row had focus, so going up/down into the row lands on it again. */
class RowFocus(private val save: (String) -> Unit) {
    val live = HashMap<String, FocusRequester>()
    var last: String? = null
        set(v) { field = v; if (v != null) save(v) }
}

val LocalRowFocus = staticCompositionLocalOf<RowFocus?> { null }

private val rowMemory = HashMap<String, String>()

/**
 * A horizontal row of tiles. On TV it glides with a fixed focus position and remembers its
 * selected tile; on phones it is a plain LazyRow.
 */
@OptIn(ExperimentalFoundationApi::class, ExperimentalComposeUiApi::class)
@Composable
fun TvRow(
    firstKey: String?,
    contentPadding: PaddingValues,
    spacing: Dp,
    modifier: Modifier = Modifier,
    state: LazyListState = rememberLazyListState(),
    /** stable name for the row's focus memory (defaults to its first item, which can change) */
    id: String? = null,
    content: LazyListScope.() -> Unit,
) {
    if (!LocalIsTv.current) {
        LazyRow(modifier, state = state, contentPadding = contentPadding, horizontalArrangement = Arrangement.spacedBy(spacing), content = content)
        return
    }
    // remembered outside Compose state, so moving focus never triggers a recomposition
    val screen = live.tufan.app.ui.LocalScreenKey.current
    val memKey = "$screen|${id ?: firstKey}"
    val row = remember(memKey) { RowFocus { rowMemory[memKey] = it }.also { r -> rowMemory[memKey]?.let { r.last = it } } }
    val startPx = with(LocalDensity.current) { screenPad().toPx() }
    val spec = remember(startPx) { RowGlide(startPx) }
    Box(
        modifier
            .focusProperties {
                enter = {
                    FocusMemory.usable(row.last?.let { row.live[it] })
                        ?: FocusMemory.usable(firstKey?.let { row.live[it] })
                        ?: FocusRequester.Default
                }
            }
            .focusGroup()
    ) {
        CompositionLocalProvider(LocalRowFocus provides row, LocalBringIntoViewSpec provides spec) {
            LazyRow(state = state, contentPadding = contentPadding, horizontalArrangement = Arrangement.spacedBy(spacing), content = content)
        }
    }
}

/** Like Modifier.focusRequester, but records whether the requester is really attached (see FocusMemory.usable). */
fun Modifier.trackedFocus(req: FocusRequester): Modifier = this.focusRequester(req).then(AttachedElement(req))

private class AttachedElement(val req: FocusRequester) : ModifierNodeElement<AttachedNode>() {
    override fun create() = AttachedNode(req)
    override fun update(node: AttachedNode) {
        if (node.req !== req) {
            if (node.isAttached) { FocusMemory.markAttached(node.req, false); FocusMemory.markAttached(req, true) }
            node.req = req
        }
    }
    override fun equals(other: Any?) = other is AttachedElement && other.req === req
    override fun hashCode() = System.identityHashCode(req)
}

private class AttachedNode(var req: FocusRequester) : Modifier.Node() {
    override fun onAttach() = FocusMemory.markAttached(req, true)
    override fun onDetach() = FocusMemory.markAttached(req, false)
}
