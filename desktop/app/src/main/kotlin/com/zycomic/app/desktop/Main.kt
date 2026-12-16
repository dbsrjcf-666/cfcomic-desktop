package com.zycomic.app.desktop

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import com.zycomic.app.desktop.ui.WindowTitleBar
import com.zycomic.app.desktop.ui.AppRoot

/** 构建标记：窗口标题里显示，方便确认跑的是哪一版。 */
private const val BUILD_TAG = "build 1121m"

/**
 * 桌面端入口。
 *
 * 现阶段是"垂直切片"预览版：排行榜/搜索/书架 -> 详情章节 -> Webtoon 阅读器，
 * 目的是尽早验证 Compose Desktop 上的图片解码、长列表滚动、缩放交互与本地进度存储。
 * 下载、设置、DNS 策略等还在后面。
 */
fun main(args: Array<String>) {
    // 国内网络下很多源的 IPv6 是死的（连接直接被 reset），整个 JVM 优先走 IPv4
    runCatching { System.setProperty("java.net.preferIPv4Stack", "true") }
    installCrashLogger()
    // 打包版自检：用它自己的精简运行时验证 SQLite/加密/图片链路，然后退出
    if (args.any { it == "--selftest" }) {
        kotlin.system.exitProcess(runAppSelfTest())
    }
    // 单实例：两个进程同时写 library.db 会互相覆盖，先抢文件锁
    if (!SingleInstance.acquire()) {
        runCatching {
            javax.swing.JOptionPane.showMessageDialog(
                null,
                "CFComic 已经在运行了。\n请从任务栏或托盘切换回已打开的窗口。",
                "CFComic",
                javax.swing.JOptionPane.INFORMATION_MESSAGE,
            )
        }
        return
    }
    startApp()
}

/** 进程级单实例锁（%APPDATA%\ZYComic\instance.lock）。 */
object SingleInstance {
    private var channel: java.nio.channels.FileChannel? = null
    private var lock: java.nio.channels.FileLock? = null

    fun acquire(): Boolean = runCatching {
        val base = System.getenv("APPDATA")?.takeIf { it.isNotBlank() } ?: System.getProperty("user.home")
        val dir = java.nio.file.Path.of(base, "ZYComic")
        java.nio.file.Files.createDirectories(dir)
        val ch = java.nio.channels.FileChannel.open(
            dir.resolve("instance.lock"),
            java.nio.file.StandardOpenOption.CREATE,
            java.nio.file.StandardOpenOption.WRITE,
        )
        val acquired = ch.tryLock()
        if (acquired == null) {
            ch.close()
            false
        } else {
            channel = ch
            lock = acquired
            true
        }
    }.getOrDefault(true)
}


private fun startApp() = application {
    installCrashLogger()
    val state = remember { AppState() }

    // 恢复上次的窗口位置与大小（像素存储 / dp 显示，越界位置丢弃）
    val density = androidx.compose.ui.platform.LocalDensity.current.density
    val savedBounds = remember { state.windowBounds }
    val screenBounds = remember {
        runCatching { java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().maximumWindowBounds }
            .getOrDefault(java.awt.Rectangle(0, 0, 1280, 880))
    }
    // 屏幕像素 → dp，保证 150% 缩放下窗口不会"撑满屏幕"
    // 窗口尺寸统一用 AWT 坐标（windowState.size 与 saved bounds 同单位），不参与 density 换算
    val maxWidthDp = screenBounds.width
    val maxHeightDp = screenBounds.height

    // 手机比例预设（9:19.5）：受屏幕 dp 高度限制，一般只能到 310~700dp 宽。
    // 手机比例预设（9:19.5）：宽度按 1.5 倍放宽（约 465dp），高度仍尽量满屏
    val phoneWidthDp = (((maxHeightDp - 8) * 9f / 19.5f) * 1.5f).toInt().coerceIn(400, maxWidthDp - 40)
    val phoneHeightDp = ((phoneWidthDp * 19.5f / 9f).toInt()).coerceAtMost(maxHeightDp - 8)

    // 默认开一个大窗口：宽度 90%、高度 95%，水平居中、贴顶。
    // （屏幕 150% 缩放时 dp 只有 ~1138x679，手机比例会非常窄，所以默认给大窗口）
    val bigWidthDp = (maxWidthDp * 0.9f).toInt()
    val bigHeightDp = (maxHeightDp * 0.95f).toInt()

    // 每次都按手机比例开窗（用户明确要求）；位置仍恢复上次的
    // 窗口大小记忆：上次的尺寸/位置合理就直接恢复，否则用默认大窗口
    val savedWidthDp = savedBounds.width
    val savedHeightDp = savedBounds.height
    val savedXDp = savedBounds.x
    val savedYDp = savedBounds.y
    // 下限别定太高：手机比例窗口只有 ~465dp 宽，之前 480 的门槛会把手机尺寸判为无效，
    // 下次启动又回退成大窗口。
    val savedSizeValid = savedWidthDp >= 320 && savedHeightDp >= 300 &&
        savedWidthDp <= maxWidthDp && savedHeightDp <= maxHeightDp
    val savedPosValid = savedXDp >= -20 && savedYDp >= -20 &&
        savedXDp < maxWidthDp - 100 && savedYDp < maxHeightDp - 100

    // 预设优先：手机比例 / 大窗口；custom 才用上次拖动的尺寸
    val preset = state.windowPreset
    val initialWidthDp = when (preset) {
        "phone" -> phoneWidthDp
        "big" -> bigWidthDp
        else -> if (savedSizeValid) savedWidthDp else bigWidthDp
    }
    val initialHeightDp = when (preset) {
        "phone" -> phoneHeightDp
        "big" -> bigHeightDp
        else -> if (savedSizeValid) savedHeightDp else bigHeightDp
    }

    // 位置：有有效记录就恢复；否则水平居中、垂直顶到屏幕顶部
    val initialXDp = when {
        preset == "phone" -> 0
        preset == "custom" && savedSizeValid && savedPosValid ->
            savedXDp.coerceIn(0, (maxWidthDp - initialWidthDp).coerceAtLeast(0))
        else -> ((maxWidthDp - initialWidthDp) / 2).coerceAtLeast(0)
    }
    val initialYDp = if (preset == "custom" && savedSizeValid && savedPosValid) {
        savedYDp.coerceIn(0, (maxHeightDp - initialHeightDp).coerceAtLeast(0))
    } else {
        0
    }

    val windowState = rememberWindowState(
        placement = if (savedBounds.maximized) WindowPlacement.Maximized else WindowPlacement.Floating,
        position = WindowPosition.Absolute(initialXDp.dp, initialYDp.dp),
        size = androidx.compose.ui.unit.DpSize(initialWidthDp.dp, initialHeightDp.dp),
    )
    var fullscreen by remember { mutableStateOf(false) }
    // 边缘缩放走的是 AWT，windowState 不一定同步；保存时优先用真实窗口矩形
    var awtBounds by remember { mutableStateOf<java.awt.Rectangle?>(null) }
    // 拖动时"鼠标 - 窗口"的偏移（像素）
    var dragOffset by remember { mutableStateOf<java.awt.Point?>(null) }

    // 关窗 = 保存位置并退出；保存逻辑给托盘菜单的「退出」复用
    val saveBounds = {
        val absolute = windowState.position as? WindowPosition.Absolute
        val rect = awtBounds
        // 统一按像素存，恢复时再除 density
        state.markWindowCustom()
        state.saveWindowBounds(
            x = rect?.x ?: absolute?.let { it.x.value.toInt() } ?: -1,
            y = rect?.y ?: absolute?.let { it.y.value.toInt() } ?: -1,
            width = rect?.width ?: windowState.size.width.value.toInt(),
            height = rect?.height ?: windowState.size.height.value.toInt(),
            maximized = windowState.placement == WindowPlacement.Maximized,
        )
    }

    // 应用图标（打包资源里自带，任务栏与托盘共用）
    val appImage = remember {
        runCatching {
            val stream = object {}.javaClass.getResourceAsStream("/zycomic-icon.png")
            if (stream == null) null else javax.imageio.ImageIO.read(stream)
        }.getOrNull()
    }

    // 托盘：只做「点图标显示窗口 + 下载气泡」，不放 AWT 弹出菜单
    // （精简运行时缺中文字形，AWT PopupMenu 会把中文画成方块；菜单项改到应用内「三菜单」）
    val trayIcon = remember {
        if (!java.awt.SystemTray.isSupported()) {
            null
        } else {
            runCatching {
                val image = appImage ?: java.awt.image.BufferedImage(16, 16, java.awt.image.BufferedImage.TYPE_INT_ARGB).also {
                    val g = it.createGraphics()
                    g.color = java.awt.Color(0xFF, 0x6B, 0x81)
                    g.fillOval(0, 0, 16, 16)
                    g.dispose()
                }
                val icon = java.awt.TrayIcon(image, "CFComic").apply { isImageAutoSize = true }
                icon.addActionListener {
                    windowState.isMinimized = false
                    state.requestFocusWindow()
                }
                icon.addMouseListener(object : java.awt.event.MouseAdapter() {
                    override fun mouseClicked(e: java.awt.event.MouseEvent) {
                        if (e.button == java.awt.event.MouseEvent.BUTTON1 ||
                            e.button == java.awt.event.MouseEvent.BUTTON3
                        ) {
                            windowState.isMinimized = false
                            state.requestFocusWindow()
                        }
                    }
                })
                java.awt.SystemTray.getSystemTray().add(icon)
                icon
            }.getOrNull()
        }
    }
    androidx.compose.runtime.DisposableEffect(trayIcon) {
        onDispose { trayIcon?.let { runCatching { java.awt.SystemTray.getSystemTray().remove(it) } } }
    }

    Window(
        // 无边框 + 透明：亚克力/自定义背景图都要求窗口自身透明，标题栏改为自绘
        undecorated = true,
        transparent = true,
        onCloseRequest = {
            saveBounds()
            exitApplication()
        },
        title = "CFComic（预览版 · $BUILD_TAG）",
        icon = remember(appImage) { appImage?.let { img -> androidx.compose.ui.graphics.painter.BitmapPainter(img.toComposeImageBitmap()) } },
        state = windowState,
        onPreviewKeyEvent = { event ->
            if (event.type != KeyEventType.KeyDown) {
                false
            } else {
                when (event.key) {
                    // Ctrl+1 / Ctrl+2 切漫画/小说模式；Ctrl+R 刷新当前页
                    Key.One -> {
                        if (event.isCtrlPressed) {
                            state.switchAppMode(com.zycomic.app.desktop.AppMode.COMIC)
                            true
                        } else {
                            false
                        }
                    }
                    Key.Two -> {
                        if (event.isCtrlPressed) {
                            state.switchAppMode(com.zycomic.app.desktop.AppMode.NOVEL)
                            true
                        } else {
                            false
                        }
                    }
                    Key.R -> {
                        if (event.isCtrlPressed) {
                            state.requestRefresh()
                            true
                        } else {
                            false
                        }
                    }
                    // Ctrl+K 命令面板（搜书 / 跳页面 / 跑动作）
                    Key.K -> {
                        if (event.isCtrlPressed) {
                            state.toggleCommandPalette()
                            true
                        } else {
                            false
                        }
                    }
                    // 「/」聚焦搜索框（和浏览器/编辑器一致）
                    Key.Slash -> {
                        if (!event.isCtrlPressed) {
                            state.requestSearchFocus()
                            true
                        } else {
                            false
                        }
                    }
                    Key.Escape -> {
                        when {
                            // 沉浸阅读时 Esc 先退出沉浸，不回上一页
                            state.screen is Screen.Reader && state.readerImmersive -> {
                                state.switchReaderImmersive(false)
                                true
                            }
                            state.screen is Screen.Browse -> false
                            else -> {
                                state.back()
                                true
                            }
                        }
                    }
                    // 阅读器里按 F 切全屏（F11 在任何界面都可用）
                    Key.F -> {
                        if (state.screen is Screen.Reader) {
                            fullscreen = !fullscreen
                            windowState.placement = if (fullscreen) {
                                WindowPlacement.Fullscreen
                            } else {
                                WindowPlacement.Floating
                            }
                            true
                        } else {
                            false
                        }
                    }
                    Key.F11 -> {
                        fullscreen = !fullscreen
                        windowState.placement = if (fullscreen) {
                            WindowPlacement.Fullscreen
                        } else {
                            WindowPlacement.Floating
                        }
                        true
                    }
                    else -> false
                }
            }
        },
    ) {
        androidx.compose.runtime.DisposableEffect(Unit) {
            val listener = object : java.awt.event.ComponentAdapter() {
                override fun componentResized(e: java.awt.event.ComponentEvent) {
                    awtBounds = window.bounds
                }

                override fun componentMoved(e: java.awt.event.ComponentEvent) {
                    awtBounds = window.bounds
                }
            }
            window.addComponentListener(listener)
            awtBounds = window.bounds
            onDispose { window.removeComponentListener(listener) }
        }

        // 下载完成等系统通知：弹托盘气泡并清空
        androidx.compose.runtime.LaunchedEffect(state.osNotice) {
            val message = state.osNotice ?: return@LaunchedEffect
            trayIcon?.displayMessage("ZYComic", message, java.awt.TrayIcon.MessageType.INFO)
            state.clearOsNotice()
        }

        // 自定义色优先；格式不对就回退到预设
        val custom = parseAccentHex(state.customAccent)?.let { Color(0xFF000000 or it) }
        val accent = custom ?: when (state.accentTheme) {
            AccentTheme.PINK -> Color(0xFFFF6B81)
            AccentTheme.BLUE -> Color(0xFF5AA9FF)
            AccentTheme.GREEN -> Color(0xFF4ECB8D)
            AccentTheme.PURPLE -> Color(0xFFB07CFF)
            AccentTheme.ORANGE -> Color(0xFFFF9F4A)
            AccentTheme.TEAL -> Color(0xFF3FD0C9)
        }

        // 启动时把窗口拉到前台并聚焦：Windows 会阻止新窗口抢焦点，
        // 不主动 toFront 的话窗口可能停在别的程序后面，点哪儿都点不到。
        // 应用内菜单要求「重置窗口位置」

        androidx.compose.runtime.LaunchedEffect(state.windowResetTick) {
            if (state.windowResetTick > 0) {
                // 延后到事件队列空闲时改 AWT 窗口矩形，避免在 Compose 测量/渲染途中改尺寸
                kotlinx.coroutines.delay(220)
                javax.swing.SwingUtilities.invokeLater {
                    runCatching {
                        window.isMinimized = false
                        // 用启动时记录的屏幕可用区域（与 saved bounds 同一坐标系），
                        // 不能用 graphicsConfiguration.bounds —— 它是物理像素，会导致尺寸翻 1.5 倍
                        val sw = screenBounds.width
                        val sh = screenBounds.height
                        val w = (sw * 0.9f).toInt()
                        val h = (sh * 0.92f).toInt()
                        window.setBounds((sw - w) / 2, 0, w, h)
                        // 立刻记下，避免用户点完就退出/被结束进程时恢复成旧尺寸
                        state.saveWindowBounds(window.bounds.x, window.bounds.y, window.bounds.width, window.bounds.height, false)
                    }
                }
            }
        }

        androidx.compose.runtime.LaunchedEffect(state.windowPhoneTick) {
            if (state.windowPhoneTick > 0) {
                kotlinx.coroutines.delay(220)
                javax.swing.SwingUtilities.invokeLater {
                    runCatching {
                        window.isMinimized = false
                        // 手机比例：宽度按 9:19.5 满高再放宽 1.5 倍，贴屏幕最左侧
                        val h = (screenBounds.height * 0.96f).toInt()
                        val w = ((h * 9.0 / 19.5) * 1.5).toInt()
                        window.setBounds(0, 0, w, h)
                        state.saveWindowBounds(window.bounds.x, window.bounds.y, window.bounds.width, window.bounds.height, false)
                    }
                }
            }
        }

        androidx.compose.runtime.LaunchedEffect(state.windowFocusTick) {
            if (state.windowFocusTick > 0) {
                runCatching {
                    window.isMinimized = false
                    window.toFront()
                    window.requestFocus()
                }
            }
        }

        androidx.compose.runtime.LaunchedEffect(Unit) {
            repeat(3) { attempt ->
                kotlinx.coroutines.delay(if (attempt == 0) 120L else 350L)
                runCatching {
                    window.isMinimized = false
                    window.isVisible = true
                    // 先置顶再取消：Windows 上这是把窗口真正拉到前台的可靠办法
                    window.isAlwaysOnTop = true
                    window.toFront()
                    window.requestFocus()
                    window.isAlwaysOnTop = false
                }
            }
        }

        // 磨砂：直接截取窗口背后那块屏幕并模糊（DWM 材质在透明窗口下经常不生效）
        var frostedShot by remember { mutableStateOf<androidx.compose.ui.graphics.ImageBitmap?>(null) }
        // 只在开关磨砂（或手动刷新）时截屏：跟着窗口移动重拍会卡住拖拽
        androidx.compose.runtime.LaunchedEffect(state.frostedGlass, state.frostedRefreshTick) {
            if (!state.frostedGlass) {
                frostedShot = null
                state.updateOsBlurActive(false)
                return@LaunchedEffect
            }
            // 截屏 + 编码较重，放到 IO 线程，避免阻塞 UI（之前 Thread.sleep 在 UI 线程上导致窗口拖不动）
            frostedShot = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                kotlinx.coroutines.delay(120)
                captureBehindWindow(window)
            }
            state.updateOsBlurActive(frostedShot != null)
        }

        // 界面内「退出」：先存窗口位置再退
        androidx.compose.runtime.LaunchedEffect(state.exitRequested) {
            if (state.exitRequested) {
                saveBounds()
                // 先隐藏再退出：否则 Compose 场景销毁与最后一帧竞争，
                // 会抛 "RootNodeOwner is already disposed"
                runCatching { window.isVisible = false }
                kotlinx.coroutines.delay(120)
                exitApplication()
            }
        }

        MaterialTheme(colorScheme = if (state.themeMode == ThemeMode.LIGHT) zycomicLightColors(accent, state.frostedGlass) else zycomicColors(accent, state.frostedGlass)) {
            Column(Modifier.fillMaxSize()) {
                WindowTitleBar(
                    title = "CFComic",
                    maximized = windowState.placement == WindowPlacement.Maximized,
                    onDragStart = {
                        val mouse = java.awt.MouseInfo.getPointerInfo()?.location
                        if (mouse != null) {
                            dragOffset = java.awt.Point(mouse.x - window.location.x, mouse.y - window.location.y)
                        }
                    },
                    onDrag = {
                        val mouse = java.awt.MouseInfo.getPointerInfo()?.location
                        val offset = dragOffset
                        if (mouse != null && offset != null) {
                            window.location = java.awt.Point(mouse.x - offset.x, mouse.y - offset.y)
                        }
                    },
                    onMinimize = { windowState.isMinimized = true },
                    onMaximize = {
                        windowState.placement = if (windowState.placement == WindowPlacement.Maximized) {
                            WindowPlacement.Floating
                        } else {
                            WindowPlacement.Maximized
                        }
                    },
                    onClose = {
                        saveBounds()
                        exitApplication()
                    },
                    mode = state.appMode,
                    onModeChange = { state.switchAppMode(it) },
                )
                Box(Modifier.weight(1f)) {
                    // 背景画在最外层：主界面和启动测速界面共用同一层背景
                    com.zycomic.app.desktop.ui.AppBackdrop(state, frostedShot)
                    // 启动测速：先把三个源的最佳线路跑出来，完成后再进主界面
                    if (state.link.routesReady) {
                        AppRoot(state)
                    } else {
                        com.zycomic.app.desktop.ui.StartupScreen(state)
                    }
                }
            }
        }
    }
}

/** 深色主题（默认）。 */
private fun zycomicColors(accent: Color, frosted: Boolean = false) = darkColorScheme(
    primary = accent,
    // 磨砂时背景/表面半透明，系统模糊才能透出来
    background = if (frosted) Color(0x14100E12) else Color(0xFF100E12),
    surface = if (frosted) Color(0xE019161C) else Color(0xFF19161C),
    surfaceVariant = if (frosted) Color(0xB3231E27) else Color(0xFF231E27),
    onPrimary = Color(0xFF17090D),
    secondary = Color(0xFF7BD3EA),
    onSurfaceVariant = Color(0xFFB9AFBF),
    errorContainer = Color(0xFF4A2028),
    onErrorContainer = Color(0xFFFFD9DE),
)
/** 浅色主题：同一套强调色，背景/文字反过来。 */
private fun zycomicLightColors(accent: Color, frosted: Boolean = false) = lightColorScheme(
    primary = accent,
    background = if (frosted) Color(0x14FDF8FA) else Color(0xFFFDF8FA),
    surface = if (frosted) Color(0xF0FFFBFE) else Color(0xFFFFFBFE),
    surfaceVariant = if (frosted) Color(0xCCF1E4EA) else Color(0xFFF1E4EA),
    onPrimary = Color.White,
    secondary = Color(0xFF007A8A),
    onSurfaceVariant = Color(0xFF52434A),
    errorContainer = Color(0xFFFFDAD9),
    onErrorContainer = Color(0xFF410004),
)
/**
 * 截取窗口所在屏幕区域（先把窗口隐藏一帧，避免把自己的界面拍进去）。
 *
 * 返回可直接当磨砂背景用的位图；失败返回 null。
 */
private fun captureBehindWindow(window: java.awt.Window): androidx.compose.ui.graphics.ImageBitmap? {
    return runCatching {
        val bounds = window.bounds
        if (bounds.width <= 0 || bounds.height <= 0) return null
        val previousOpacity = window.opacity
        window.opacity = 0.01f
        try {
            Thread.sleep(90)
            val shot = java.awt.Robot().createScreenCapture(bounds)
            shot.toComposeImageBitmap()
        } finally {
            window.opacity = previousOpacity
        }
    }.getOrNull()
}

/**
 * 全局未捕获异常 → 写日志，不弹系统错误框。
 *
 * Compose Desktop 会在 `application {}` 里安装自己的处理器，所以这里装两次
 * （main 里一次、application 里一次），后装的覆盖前装的。
 */
private fun installCrashLogger() {
    val handler = Thread.UncaughtExceptionHandler { thread, error ->
        // Compose 场景销毁竞态（RootNodeOwner is already disposed）不是真错误
        if (!CrashHandler.isComposeShutdownRace(error)) {
            runCatching {
                val base = System.getenv("APPDATA")?.takeIf { it.isNotBlank() } ?: System.getProperty("user.home")
                val dir = java.io.File(base, "ZYComic").apply { mkdirs() }
                java.io.File(dir, "crash.log").appendText(
                    "[${java.time.LocalDateTime.now()}] thread=${thread.name}\n" +
                        error.stackTraceToString() + "\n\n",
                )
            }
            runCatching { System.err.println("CFComic 未捕获异常: ${error.message}") }
        }
    }
    Thread.setDefaultUncaughtExceptionHandler(handler)
    // AWT 事件线程的异常走这个属性
    System.setProperty("sun.awt.exception.handler", "com.zycomic.app.desktop.CrashHandler")
}
