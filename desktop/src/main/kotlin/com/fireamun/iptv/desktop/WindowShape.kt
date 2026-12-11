package com.fireamun.iptv.desktop

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.awt.ComposeWindow
import androidx.compose.ui.window.WindowPlacement
import java.awt.Component
import java.awt.Cursor
import java.awt.Dimension
import java.awt.Point
import java.awt.Rectangle
import java.awt.Toolkit
import java.awt.event.ComponentAdapter
import java.awt.event.ComponentEvent
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import kotlin.math.roundToInt

/** The smallest the app's window gets, outside the small player. */
internal val SMALLEST_WINDOW = Dimension(860, 600)

/** The small player's shape is a widescreen picture's; it opens at [SMALL_WIDTH]. */
internal const val SMALL_WIDTH = 480
internal const val SMALLEST_WIDTH = 320
private const val MARGIN = 24
/** How near an edge of the small player a press changes its size instead of moving it. */
private const val EDGE = 8

private fun heightFor(width: Int) = (width * 9 / 16.0).roundToInt()

/**
 * The app's window as the player wants it: usual, over the whole screen, or as the small player, the Android app's
 * picture-in-picture: without a frame and in front of every other window. It is always the same window, so the video
 * carries on without starting again. Dragging the small player's video moves it and dragging an edge changes its size; it
 * opens where it was last, in the bottom corner the first time. Full screen is a window without a frame too: Java's own
 * gives up the screen as soon as another window opens, as the floating controls do. Without a window (in a test) it only
 * remembers what it is.
 */
@Stable
class WindowShape {
    var small by mutableStateOf(false)
        private set
    var fullScreen by mutableStateOf(false)
        private set
    private var window: ComposeWindow? = null
    /** The window's place when it is neither small, maximised nor full screen, and the small player's. */
    private var usual: Rectangle? = null
    private var lastSmall: Rectangle? = null
    private var back = WindowPlacement.Floating

    private val follow = object : ComponentAdapter() {
        override fun componentMoved(event: ComponentEvent) = keep()
        override fun componentResized(event: ComponentEvent) = keep()
        private fun keep() {
            val shown = window?.takeIf { !it.isMinimized && it.placement == WindowPlacement.Floating } ?: return
            if (small) lastSmall = shown.bounds else if (!fullScreen) usual = shown.bounds
        }
    }

    /** The app's window, once it opens; the returned function lets it go. */
    fun attach(to: ComposeWindow): () -> Unit {
        window = to
        if (to.placement == WindowPlacement.Floating) usual = to.bounds
        to.addComponentListener(follow)
        return { to.removeComponentListener(follow); if (window === to) window = null }
    }

    fun toggle() { if (small) leave() else enter() }

    /** Makes it the small player. */
    fun enter() {
        if (small) return
        val it = bare()
        small = true
        fullScreen = false
        if (it == null) return
        val screens = it.graphicsConfiguration.device.let { own -> listOf(own) + java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().screenDevices.filter { other -> other != own } }
            .map { screen -> usable(screen.defaultConfiguration) }
        it.minimumSize = Dimension(SMALLEST_WIDTH, heightFor(SMALLEST_WIDTH))
        setFrame(it, shown = false, rounded = true)
        it.bounds = smallPlace(lastSmall, screens)
        it.validate()
        it.isAlwaysOnTop = true
    }

    /** Fills the screen that the window is on. */
    fun enterFullScreen() {
        if (fullScreen) return
        val it = bare()
        small = false
        fullScreen = true
        if (it == null) return
        it.isAlwaysOnTop = false
        setFrame(it, shown = false, rounded = false)
        it.bounds = it.graphicsConfiguration.bounds
        it.validate()
    }

    /** Back to the window as it was; with [minimise] it waits in the taskbar, so that it does not cover other work. */
    fun leave(minimise: Boolean = false) {
        if (!small && !fullScreen) return
        small = false
        fullScreen = false
        val it = window ?: return
        it.isAlwaysOnTop = false
        // Windows' own keys can have maximised it.
        if (it.placement != WindowPlacement.Floating) it.placement = WindowPlacement.Floating
        setFrame(it, shown = true)
        it.minimumSize = SMALLEST_WINDOW
        usual?.let { place -> it.bounds = place }
        it.validate()
        if (back == WindowPlacement.Maximized) it.placement = WindowPlacement.Maximized
        if (minimise) it.isMinimized = true
    }

    /** The window, ready to lose its frame; the first time it remembers whether to come back maximised. */
    private fun bare(): ComposeWindow? = window?.also {
        if (!small && !fullScreen) back = it.placement
        if (it.placement != WindowPlacement.Floating) it.placement = WindowPlacement.Floating
    }

    /** The edge under the pointer, for its shape. */
    internal var edge by mutableStateOf(Edge.NONE)
        private set
    /** True while the mouse moves or resizes it. */
    val held get() = grabbed != null
    /** True while it changes size: the window of its bars does not follow that, so they wait until it is done. */
    val resizing get() = grabbed?.third.let { it != null && it != Edge.NONE }
    private var grabbed by mutableStateOf<Triple<Point, Rectangle, Edge>?>(null)
    private fun grab(at: Point, edge: Edge) { window?.let { grabbed = Triple(at, it.bounds, edge) } }
    private fun drag(to: Point) {
        val (from, start, edge) = grabbed ?: return
        val it = window?.takeIf { small } ?: return
        val dx = to.x - from.x; val dy = to.y - from.y
        it.bounds = if (edge == Edge.NONE) Rectangle(start.x + dx, start.y + dy, start.width, start.height)
            else resized(start, edge, dx, dy, usable(it.graphicsConfiguration).width)
    }

    /** Lets the mouse move and resize the small player by [video], which fills it. Call the returned function to stop. */
    internal fun movedBy(video: Component): () -> Unit {
        val mouse = object : MouseAdapter() {
            override fun mousePressed(event: MouseEvent) {
                if (event.button != MouseEvent.BUTTON1) return
                grab(event.locationOnScreen, Edge.at(event.point, video.size))
                // The window of the bars takes no keys, so a click on the video gives them to the app's.
                window?.run { toFront(); takeKeys() }
            }
            override fun mouseDragged(event: MouseEvent) = drag(event.locationOnScreen)
            override fun mouseReleased(event: MouseEvent) { grabbed = null }
            override fun mouseMoved(event: MouseEvent) { edge = Edge.at(event.point, video.size); video.cursor = edge.cursor }
        }
        video.addMouseListener(mouse); video.addMouseMotionListener(mouse)
        return { video.removeMouseListener(mouse); video.removeMouseMotionListener(mouse); grabbed = null; edge = Edge.NONE; video.cursor = Cursor.getDefaultCursor() }
    }
}

/** The part of a screen that the taskbar leaves free. */
private fun usable(screen: java.awt.GraphicsConfiguration): Rectangle {
    val edges = Toolkit.getDefaultToolkit().getScreenInsets(screen)
    return screen.bounds.run { Rectangle(x + edges.left, y + edges.top, width - edges.left - edges.right, height - edges.top - edges.bottom) }
}

/** Where the small player was [last], if that is still on one of the [screens]; otherwise the bottom right corner of the first. */
internal fun smallPlace(last: Rectangle?, screens: List<Rectangle>): Rectangle {
    if (last != null && screens.any { it.contains(last.centerX, last.centerY) }) return last
    val screen = screens.first()
    val height = heightFor(SMALL_WIDTH)
    return Rectangle(screen.x + screen.width - SMALL_WIDTH - MARGIN, screen.y + screen.height - height - MARGIN, SMALL_WIDTH, height)
}

/** An edge or corner: [x] is -1 on the left and 1 on the right, [y] is -1 at the top and 1 at the bottom. */
internal data class Edge(val x: Int, val y: Int) {
    val cursor: Cursor get() = Cursor.getPredefinedCursor(when (this) {
        Edge(-1, -1) -> Cursor.NW_RESIZE_CURSOR
        Edge(1, 1) -> Cursor.SE_RESIZE_CURSOR
        Edge(1, -1) -> Cursor.NE_RESIZE_CURSOR
        Edge(-1, 1) -> Cursor.SW_RESIZE_CURSOR
        Edge(-1, 0) -> Cursor.W_RESIZE_CURSOR
        Edge(1, 0) -> Cursor.E_RESIZE_CURSOR
        Edge(0, -1) -> Cursor.N_RESIZE_CURSOR
        Edge(0, 1) -> Cursor.S_RESIZE_CURSOR
        else -> Cursor.DEFAULT_CURSOR
    })

    companion object {
        val NONE = Edge(0, 0)

        /** The edge at [point] of an area of [size]; corners reach further along the edges, so they are easier to catch. */
        fun at(point: Point, size: Dimension): Edge {
            val nearX = minOf(point.x, size.width - 1 - point.x); val nearY = minOf(point.y, size.height - 1 - point.y)
            if (nearX >= EDGE && nearY >= EDGE) return NONE
            val left = if (point.x < size.width / 2) -1 else 1; val top = if (point.y < size.height / 2) -1 else 1
            return Edge(if (nearX < EDGE * 2) left else 0, if (nearY < EDGE * 2) top else 0)
        }
    }
}

/** [start] with [edge] moved by [dx] and [dy]: it keeps its shape, and the opposite side stays where it is. */
internal fun resized(start: Rectangle, edge: Edge, dx: Int, dy: Int, widest: Int): Rectangle {
    val across = if (edge.x == 0) null else start.width + dx * edge.x
    val down = if (edge.y == 0) null else ((start.height + dy * edge.y) * 16 / 9.0).roundToInt()
    val width = maxOf(across ?: 0, down ?: 0).coerceIn(SMALLEST_WIDTH, widest.coerceAtLeast(SMALLEST_WIDTH))
    val height = heightFor(width)
    return Rectangle(if (edge.x < 0) start.x + start.width - width else start.x, if (edge.y < 0) start.y + start.height - height else start.y, width, height)
}
