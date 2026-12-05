package com.mystyle.purelive

import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Insets
import android.hardware.display.DisplayManager
import android.media.AudioManager
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.view.Display
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.window.BackEvent
import android.window.OnBackAnimationCallback
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import androidx.annotation.RequiresApi
import com.ryanheise.audioservice.AudioServiceActivity
import io.flutter.embedding.android.FlutterActivity
import io.flutter.embedding.android.FlutterView
import io.flutter.embedding.engine.FlutterEngine
import io.flutter.plugin.common.MethodChannel
import java.lang.ref.WeakReference
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

class MainActivity : AudioServiceActivity() {
    companion object {
        private const val DISPLAY_MODE_CHANNEL = "pure_live/display_mode"
        private const val BACKGROUND_PLAYBACK_CHANNEL = "pure_live/background_playback"
        private const val PREDICTIVE_BACK_CHANNEL = "pure_live/predictive_back"
        private const val CAR_WINDOW_CHANNEL = "com.mystyle.purelive/car_window"
        private const val FULL_SIZE_THRESHOLD = 0.90
        private const val SPLIT_SIZE_THRESHOLD = 0.86
        private const val MAX_FULL_SIZE_RATIO = 1.10
        private var carViewportEnabled = false
        private var playbackWakeLock: PowerManager.WakeLock? = null
        private var playbackWifiLock: WifiManager.WifiLock? = null
        private var activeActivity: WeakReference<MainActivity>? = null

        internal fun debugFinishActiveActivity(): Boolean {
            check(Looper.myLooper() == Looper.getMainLooper())
            if (!BuildConfig.DEBUG) return false
            val activity = activeActivity?.get()
            if (activity == null || activity.isFinishing || activity.isDestroyed) {
                activeActivity = null
                return false
            }
            activity.finish()
            return true
        }
    }

    // Start in Android's dynamic policy. Dart raises the request only around
    // active touch/scroll/transition bursts when the user setting is enabled.
    private var highRefreshRateEnabled = false
    private var displayModeChannel: MethodChannel? = null
    private var predictiveBackChannel: MethodChannel? = null
    private var carWindowChannel: MethodChannel? = null
    private var carViewportView: FlutterView? = null
    private var lastPushedWindowSignature: String? = null
    private var pushPending = false
    private var predictiveBackEnabled = false
    private var predictiveBackRegistered = false
    private var displayListenerRegistered = false
    private var lastPublishedDisplayModeInfo: Map<String, Any>? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private val pushWindowStateRunnable = Runnable {
        pushPending = false
        val channel = carWindowChannel ?: return@Runnable
        val state = readWindowState()
        val signature = listOf(
            state["hostWindowState"],
            state["isInMultiWindowMode"],
            state["currentWidthPx"],
            state["currentHeightPx"],
            state["currentBoundsLeftPx"],
            state["currentBoundsTopPx"],
            state["insetTop"],
            state["insetBottom"],
        ).joinToString("|")
        if (signature == lastPushedWindowSignature) return@Runnable
        lastPushedWindowSignature = signature
        channel.invokeMethod("onWindowStateChanged", state)
    }

    private val refreshInsetsOnLayout = View.OnLayoutChangeListener {
        view, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom ->
        if (left != oldLeft || top != oldTop || right != oldRight || bottom != oldBottom) {
            view.requestApplyInsets()
            scheduleWindowStatePush()
        }
    }

    private data class PhysicalDisplay(
        val displayId: Int,
        val width: Int,
        val height: Int,
    )

    private data class DisplayCandidate(
        val physical: PhysicalDisplay,
        val width: Int,
        val height: Int,
        val areaGap: Long,
        val dimensionGap: Int,
        val aspectGap: Double,
    )
    private val displayModeRefresh = Runnable {
        val info = applyPreferredDisplayMode(highRefreshRateEnabled)
        if (info != lastPublishedDisplayModeInfo) {
            lastPublishedDisplayModeInfo = info
            displayModeChannel?.invokeMethod("displayModeChanged", info)
        }
    }

    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) = scheduleDisplayModeRefresh()

        override fun onDisplayRemoved(displayId: Int) = scheduleDisplayModeRefresh()

        override fun onDisplayChanged(displayId: Int) {
            val currentDisplayId = activeDisplay()?.displayId
            if (currentDisplayId == null || currentDisplayId == displayId) {
                scheduleDisplayModeRefresh()
            }
        }
    }

    private val predictiveBackCallback =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            @Suppress("NewApi")
            OnBackInvokedCallback { dispatchPresentationBack() }
        } else {
            null
        }

    @Suppress("NewApi")
    private val predictiveBackAnimationCallback =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            object : OnBackAnimationCallback {
                override fun onBackStarted(backEvent: BackEvent) {
                    predictiveBackChannel?.invokeMethod("backStarted", null)
                }

                override fun onBackProgressed(backEvent: BackEvent) {
                    predictiveBackChannel?.invokeMethod(
                        "backProgress",
                        mapOf("progress" to backEvent.progress.toDouble()),
                    )
                }

                override fun onBackCancelled() {
                    predictiveBackChannel?.invokeMethod("backCancelled", null)
                }

                override fun onBackInvoked() {
                    dispatchPresentationBack()
                }
            }
        } else {
            null
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        activeActivity = WeakReference(this)

        // Enable edge-to-edge so the Flutter surface can extend into the
        // display cutout area. Flutter's MediaQuery/SafeArea will still
        // expose the physical safe insets to the Dart side.
        setupEdgeToEdge()
        if (carViewportEnabled) configureCarViewport()
    }

    /**
     * Configures Android edge-to-edge and display-cutout behavior.
     *
     * This allows the Flutter surface to occupy the full physical display,
     * including the area around notches / punch-hole / "cat-ear" displays.
     *
     * The actual UI content should use MediaQuery.viewPaddingOf(context)
     * or SafeArea when it must avoid the cutout and system gesture areas.
     */
    private fun setupEdgeToEdge() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            // Android 11+
            window.setDecorFitsSystemWindows(false)

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                @Suppress("NewApi")
                window.attributes.layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }

            window.statusBarColor = Color.TRANSPARENT
            window.navigationBarColor = Color.TRANSPARENT

            window.insetsController?.let { controller ->
                controller.systemBarsBehavior =
                    WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        } else {
            // Android 9/10
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility =
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                    View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                    View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                @Suppress("DEPRECATION")
                window.attributes = window.attributes.apply {
                    layoutInDisplayCutoutMode =
                        WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                }
            }

            @Suppress("DEPRECATION")
            window.statusBarColor = Color.TRANSPARENT

            @Suppress("DEPRECATION")
            window.navigationBarColor = Color.TRANSPARENT
        }
    }

    override fun configureFlutterEngine(flutterEngine: FlutterEngine) {
        super.configureFlutterEngine(flutterEngine)

        if (!flutterEngine.plugins.has(RecorderBackgroundPlugin::class.java)) {
            flutterEngine.plugins.add(RecorderBackgroundPlugin())
        }

        if (!flutterEngine.plugins.has(NativeHttpPlugin::class.java)) {
            flutterEngine.plugins.add(NativeHttpPlugin())
        }

        displayModeChannel = MethodChannel(
            flutterEngine.dartExecutor.binaryMessenger,
            DISPLAY_MODE_CHANNEL,
        ).also { channel ->
            channel.setMethodCallHandler { call, result ->
                when (call.method) {
                    "setHighRefreshRate" -> {
                        highRefreshRateEnabled =
                            call.argument<Boolean>("enabled") ?: true

                        val info = applyPreferredDisplayMode(highRefreshRateEnabled)
                        lastPublishedDisplayModeInfo = info
                        result.success(info)
                    }

                    "getDisplayModeInfo" -> result.success(displayModeInfo())

                    else -> result.notImplemented()
                }
            }
        }

        MethodChannel(
            flutterEngine.dartExecutor.binaryMessenger,
            BACKGROUND_PLAYBACK_CHANNEL,
        ).setMethodCallHandler { call, result ->
            when (call.method) {
                "setKeepAlive" -> {
                    setPlaybackKeepAlive(
                        call.argument<Boolean>("enabled") ?: false,
                    )
                    result.success(null)
                }

                else -> result.notImplemented()
            }
        }

        predictiveBackChannel = MethodChannel(
            flutterEngine.dartExecutor.binaryMessenger,
            PREDICTIVE_BACK_CHANNEL,
        ).also { channel ->
            channel.setMethodCallHandler { call, result ->
                when (call.method) {
                    "setEnabled" -> {
                        setPredictiveBackEnabled(
                            call.argument<Boolean>("enabled") ?: false,
                        )
                        result.success(null)
                    }

                    else -> result.notImplemented()
                }
            }
        }

        carWindowChannel = MethodChannel(
            flutterEngine.dartExecutor.binaryMessenger,
            CAR_WINDOW_CHANNEL,
        ).also { channel ->
            channel.setMethodCallHandler { call, result ->
                when (call.method) {
                    "getWindowState" -> result.success(readWindowState())
                    "configureViewport" -> {
                        carViewportEnabled = true
                        configureCarViewport()
                        result.success(null)
                    }

                    else -> result.notImplemented()
                }
            }
        }

        applyPreferredDisplayMode(highRefreshRateEnabled)
    }

    override fun cleanUpFlutterEngine(flutterEngine: FlutterEngine) {
        mainHandler.removeCallbacks(pushWindowStateRunnable)
        carWindowChannel?.setMethodCallHandler(null)
        carWindowChannel = null
        super.cleanUpFlutterEngine(flutterEngine)
    }

    private fun dispatchPresentationBack() {
        if (predictiveBackEnabled) {
            predictiveBackChannel?.invokeMethod("backInvoked", null)
        }
    }

    private fun setPredictiveBackEnabled(enabled: Boolean) {
        if (predictiveBackEnabled == enabled) return

        predictiveBackEnabled = enabled

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (enabled) {
                registerPredictiveBack()
            } else {
                unregisterPredictiveBack()
            }
        }
    }

    @Suppress("NewApi")
    private fun registerPredictiveBack() {
        if (
            Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            predictiveBackRegistered
        ) {
            return
        }

        val callback =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                predictiveBackAnimationCallback
            } else {
                predictiveBackCallback
            } ?: return

        onBackInvokedDispatcher.registerOnBackInvokedCallback(
            // Flutter registers its Activity callback at DEFAULT. The live
            // route must run first so fullscreen Back restores the normal
            // room instead of popping the route and starting the app float.
            OnBackInvokedDispatcher.PRIORITY_OVERLAY,
            callback,
        )

        predictiveBackRegistered = true
    }

    @Suppress("NewApi")
    private fun unregisterPredictiveBack() {
        if (
            Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            !predictiveBackRegistered
        ) {
            return
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            predictiveBackAnimationCallback?.let(
                onBackInvokedDispatcher::unregisterOnBackInvokedCallback,
            )
        } else {
            predictiveBackCallback?.let(
                onBackInvokedDispatcher::unregisterOnBackInvokedCallback,
            )
        }

        predictiveBackRegistered = false
    }

    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        // Hardware Back and `adb input keyevent BACK` may still arrive through
        // this legacy entry point on Android 13+ vendor builds. Keep the same
        // live-route arbitration as the predictive gesture callback.
        if (predictiveBackEnabled) {
            dispatchPresentationBack()
            return
        }

        super.onBackPressed()
    }

    override fun onStart() {
        super.onStart()
        registerDisplayListener()
        scheduleDisplayModeRefresh(delayMillis = 0)
    }

    @Suppress("DEPRECATION")
    private fun setPlaybackKeepAlive(enabled: Boolean) {
        if (enabled) {
            if (playbackWakeLock == null) {
                val powerManager =
                    getSystemService(Context.POWER_SERVICE) as PowerManager

                playbackWakeLock = powerManager.newWakeLock(
                    PowerManager.PARTIAL_WAKE_LOCK,
                    "$packageName:backgroundPlayback",
                ).apply {
                    setReferenceCounted(false)
                }
            }

            if (playbackWakeLock?.isHeld != true) {
                playbackWakeLock?.acquire()
            }

            if (playbackWifiLock == null) {
                val wifiManager =
                    applicationContext.getSystemService(
                        Context.WIFI_SERVICE,
                    ) as WifiManager

                val mode =
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        WifiManager.WIFI_MODE_FULL_LOW_LATENCY
                    } else {
                        WifiManager.WIFI_MODE_FULL_HIGH_PERF
                    }

                playbackWifiLock = wifiManager.createWifiLock(
                    mode,
                    "$packageName:backgroundPlayback",
                ).apply {
                    setReferenceCounted(false)
                }
            }

            if (playbackWifiLock?.isHeld != true) {
                playbackWifiLock?.acquire()
            }
        } else {
            if (playbackWifiLock?.isHeld == true) {
                playbackWifiLock?.release()
            }

            if (playbackWakeLock?.isHeld == true) {
                playbackWakeLock?.release()
            }
        }
    }

    override fun onResume() {
        super.onResume()

        // Keep physical volume controls attached to media whenever this
        // window is foreground, including before a player acquires focus and
        // after returning from a dialog, browser, PiP, or another activity.
        setVolumeControlStream(AudioManager.STREAM_MUSIC)

        scheduleDisplayModeRefresh(delayMillis = 0)

        if (
            predictiveBackEnabled &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
        ) {
            registerPredictiveBack()
        }
    }

    override fun onStop() {
        unregisterDisplayListener()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            unregisterPredictiveBack()
        }

        super.onStop()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        scheduleWindowStatePush()
    }

    @Suppress("DEPRECATION")
    override fun onMultiWindowModeChanged(
        isInMultiWindowMode: Boolean,
        newConfig: Configuration,
    ) {
        super.onMultiWindowModeChanged(isInMultiWindowMode, newConfig)
        scheduleWindowStatePush()
    }

    override fun onDestroy() {
        if (activeActivity?.get() === this) {
            activeActivity = null
        }

        mainHandler.removeCallbacks(displayModeRefresh)
        mainHandler.removeCallbacks(pushWindowStateRunnable)
        displayModeChannel = null
        carWindowChannel?.setMethodCallHandler(null)
        carWindowChannel = null
        carViewportView?.removeOnLayoutChangeListener(refreshInsetsOnLayout)
        carViewportView?.setOnApplyWindowInsetsListener(null)
        carViewportView = null

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            unregisterPredictiveBack()
        }

        predictiveBackChannel = null

        super.onDestroy()
    }

    private fun scheduleWindowStatePush() {
        if (!carViewportEnabled || carWindowChannel == null) return
        if (pushPending) return
        pushPending = true
        mainHandler.post(pushWindowStateRunnable)
    }

    private fun findFlutterView(root: View?): FlutterView? {
        if (root == null) return null
        if (root is FlutterView) return root
        if (root is ViewGroup) {
            for (index in 0 until root.childCount) {
                findFlutterView(root.getChildAt(index))?.let { return it }
            }
        }
        return null
    }

    private fun configureCarViewport() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        val flutterView =
            findViewById<FlutterView>(FlutterActivity.FLUTTER_VIEW_ID)
                ?: findFlutterView(window.decorView)
                ?: return
        if (carViewportView === flutterView) return
        carViewportView = flutterView

        // Let Flutter handle IME insets above the dock without panning or resizing
        // the native host surface during vehicle split-screen transitions.
        val softInputState = window.attributes.softInputMode and
            WindowManager.LayoutParams.SOFT_INPUT_MASK_ADJUST.inv()
        window.setSoftInputMode(
            softInputState or WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING,
        )
        flutterView.setOnApplyWindowInsetsListener { view, insets ->
            val normalized = runCatching { fitBottomBarInsetsToView(view, insets) }
                .getOrDefault(insets)
            scheduleWindowStatePush()
            view.onApplyWindowInsets(normalized)
        }
        flutterView.addOnLayoutChangeListener(refreshInsetsOnLayout)
        flutterView.requestApplyInsets()
        scheduleWindowStatePush()
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private fun fitBottomBarInsetsToView(view: View, insets: WindowInsets): WindowInsets {
        val navigation = WindowInsets.Type.navigationBars()
        val barTypes = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            intArrayOf(navigation, WindowInsets.Type.systemOverlays())
        } else {
            intArrayOf(navigation)
        }
        if (view.width == 0 || view.height == 0 ||
            barTypes.none { insets.getInsets(it).bottom > 0 }
        ) return insets

        val current = windowManager.currentWindowMetrics.bounds
        val maximum = windowManager.maximumWindowMetrics
        val bounds = maximum.bounds
        if (!bounds.contains(current)) return insets
        val origin = IntArray(2).also(view::getLocationOnScreen)
        val viewBottom = origin[1] + view.height
        if (!current.contains(origin[0], origin[1], origin[0] + view.width, viewBottom)) {
            return insets
        }
        var adjusted: WindowInsets.Builder? = null
        for (type in barTypes) {
            val reported = insets.getInsets(type)
            val barHeight = maximum.windowInsets.getInsetsIgnoringVisibility(type).bottom
            if (reported.bottom == 0 || barHeight <= 0 || barHeight >= bounds.height()) continue
            val overlap = (viewBottom - (bounds.bottom - barHeight)).coerceAtLeast(0)
            if (overlap >= reported.bottom) continue
            val builder = adjusted ?: WindowInsets.Builder(insets).also { adjusted = it }
            builder.setInsets(type, Insets.of(reported.left, reported.top, reported.right, overlap))
        }
        return adjusted?.build() ?: insets
    }

    private fun isBuiltInDisplay(display: Display): Boolean {
        val builtInType = runCatching {
            Display::class.java.getField("TYPE_BUILT_IN").getInt(null)
        }.getOrNull()
        val displayType = runCatching {
            Display::class.java.getMethod("getType").invoke(display) as? Int
        }.getOrNull()
        return if (builtInType != null && displayType != null) {
            displayType == builtInType
        } else {
            display.displayId == Display.DEFAULT_DISPLAY
        }
    }

    @Suppress("DEPRECATION")
    private fun physicalDisplay(display: Display): PhysicalDisplay? {
        if (!isBuiltInDisplay(display) || !display.isValid) {
            return null
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return null
        val mode = runCatching { display.mode }.getOrNull() ?: return null
        if (mode.physicalWidth <= 0 || mode.physicalHeight <= 0) return null
        return PhysicalDisplay(
            displayId = display.displayId,
            width = mode.physicalWidth,
            height = mode.physicalHeight,
        )
    }

    private fun orientedCandidates(
        physical: PhysicalDisplay,
        currentWidth: Int,
        currentHeight: Int,
    ): List<DisplayCandidate> {
        if (currentWidth <= 0 || currentHeight <= 0) return emptyList()
        val edgeTolerance = max(12, max(physical.width, physical.height) / 100)
        val currentArea = currentWidth.toLong() * currentHeight.toLong()
        val orientations = if (physical.width != physical.height) {
            listOf(
                physical.width to physical.height,
                physical.height to physical.width,
            )
        } else {
            listOf(physical.width to physical.height)
        }
        return orientations.mapNotNull { (panelWidth, panelHeight) ->
            val widthRatio = currentWidth.toDouble() / panelWidth
            val heightRatio = currentHeight.toDouble() / panelHeight
            if (currentWidth > panelWidth + edgeTolerance ||
                currentHeight > panelHeight + edgeTolerance ||
                widthRatio < 0.40 ||
                heightRatio < 0.40
            ) {
                return@mapNotNull null
            }
            val panelArea = panelWidth.toLong() * panelHeight.toLong()
            val areaGap = (panelArea - currentArea).coerceAtLeast(0)
            val dimensionGap =
                (panelWidth - currentWidth).coerceAtLeast(0) +
                    (panelHeight - currentHeight).coerceAtLeast(0)
            val currentAspect = currentWidth.toDouble() / currentHeight
            val panelAspect = panelWidth.toDouble() / panelHeight
            DisplayCandidate(
                physical = physical,
                width = panelWidth,
                height = panelHeight,
                areaGap = areaGap,
                dimensionGap = dimensionGap,
                aspectGap = abs(currentAspect - panelAspect),
            )
        }
    }

    @Suppress("DEPRECATION")
    private fun readPhysicalDisplay(
        targetDisplay: Display?,
        currentWidth: Int,
        currentHeight: Int,
    ): PhysicalDisplay? {
        val displayManager = getSystemService(Context.DISPLAY_SERVICE)
            as? DisplayManager ?: return null
        val visibleDisplays = try {
            displayManager.getDisplays().toList()
        } catch (_: RuntimeException) {
            return null
        }
        val trustedDisplays = visibleDisplays.mapNotNull(::physicalDisplay)

        val targetPhysical = targetDisplay?.let(::physicalDisplay)
        if (targetPhysical != null) {
            return trustedDisplays.firstOrNull {
                it.displayId == targetPhysical.displayId
            } ?: targetPhysical
        }

        if (trustedDisplays.isEmpty()) return null
        val candidates = trustedDisplays.flatMap {
            orientedCandidates(it, currentWidth, currentHeight)
        }
        val best = candidates.minWithOrNull(
            compareBy<DisplayCandidate>(
                { it.areaGap },
                { it.dimensionGap },
                { it.aspectGap },
            ),
        ) ?: return null
        val tiedDisplayIds = candidates.filter {
            it.areaGap == best.areaGap &&
                it.dimensionGap == best.dimensionGap &&
                abs(it.aspectGap - best.aspectGap) <= 0.01
        }.map { it.physical.displayId }.toSet()
        if (tiedDisplayIds.size > 1) return null
        return best.physical.copy(width = best.width, height = best.height)
    }

    @Suppress("DEPRECATION")
    private fun readWindowState(): Map<String, Any> {
        val density = resources.displayMetrics.density.toDouble().coerceAtLeast(1.0)
        val targetDisplay = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            display
        } else {
            windowManager.defaultDisplay
        }
        val isMultiWindow = Build.VERSION.SDK_INT >= Build.VERSION_CODES.N &&
            isInMultiWindowMode
        val isAutomotive = packageManager.hasSystemFeature(
            PackageManager.FEATURE_AUTOMOTIVE,
        )

        val currentWidth: Int
        val currentHeight: Int
        var currentBoundsLeft = 0
        var currentBoundsTop = 0
        var currentBoundsRight = 0
        var currentBoundsBottom = 0
        var insetLeft = 0
        var insetTop = 0
        var insetRight = 0
        var insetBottom = 0
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val currentMetrics = windowManager.currentWindowMetrics
            val bounds = currentMetrics.bounds
            currentWidth = bounds.width()
            currentHeight = bounds.height()
            currentBoundsLeft = bounds.left
            currentBoundsTop = bounds.top
            currentBoundsRight = bounds.right
            currentBoundsBottom = bounds.bottom
            val insetTypes = WindowInsets.Type.statusBars() or
                WindowInsets.Type.navigationBars() or
                WindowInsets.Type.displayCutout() or
                WindowInsets.Type.tappableElement() or
                WindowInsets.Type.mandatorySystemGestures()
            val insets = currentMetrics.windowInsets.getInsetsIgnoringVisibility(insetTypes)
            insetLeft = insets.left
            insetTop = insets.top
            insetRight = insets.right
            insetBottom = insets.bottom
        } else {
            currentWidth = window.decorView.width.takeIf { it > 0 }
                ?: resources.displayMetrics.widthPixels
            currentHeight = window.decorView.height.takeIf { it > 0 }
                ?: resources.displayMetrics.heightPixels
            currentBoundsRight = currentWidth
            currentBoundsBottom = currentHeight
        }
        val physical = readPhysicalDisplay(targetDisplay, currentWidth, currentHeight)
        val physicalWidth = physical?.width ?: 0
        val physicalHeight = physical?.height ?: 0

        val directWidthRatio = if (physicalWidth > 0) {
            currentWidth.toDouble() / physicalWidth
        } else {
            0.0
        }
        val directHeightRatio = if (physicalHeight > 0) {
            currentHeight.toDouble() / physicalHeight
        } else {
            0.0
        }
        val swappedWidthRatio = if (physicalHeight > 0) {
            currentWidth.toDouble() / physicalHeight
        } else {
            0.0
        }
        val swappedHeightRatio = if (physicalWidth > 0) {
            currentHeight.toDouble() / physicalWidth
        } else {
            0.0
        }
        val useSwappedPanel = min(swappedWidthRatio, swappedHeightRatio) >
            min(directWidthRatio, directHeightRatio)
        val panelWidth = if (useSwappedPanel) physicalHeight else physicalWidth
        val panelHeight = if (useSwappedPanel) physicalWidth else physicalHeight
        val widthRatio = if (panelWidth > 0) {
            currentWidth.toDouble() / panelWidth
        } else {
            0.0
        }
        val heightRatio = if (panelHeight > 0) {
            currentHeight.toDouble() / panelHeight
        } else {
            0.0
        }
        val edgeTolerance = max(12, max(panelWidth, panelHeight) / 100)
        val startsAtDisplayOrigin =
            abs(currentBoundsLeft) <= edgeTolerance &&
                abs(currentBoundsTop) <= edgeTolerance
        val fillsReliablePanel = physical != null &&
            widthRatio >= FULL_SIZE_THRESHOLD &&
            heightRatio >= FULL_SIZE_THRESHOLD &&
            widthRatio <= MAX_FULL_SIZE_RATIO &&
            heightRatio <= MAX_FULL_SIZE_RATIO &&
            startsAtDisplayOrigin
        val hasReliableConstrainedBounds = physical != null &&
            (widthRatio < SPLIT_SIZE_THRESHOLD ||
                heightRatio < SPLIT_SIZE_THRESHOLD ||
                !startsAtDisplayOrigin)
        val hostWindowState = when {
            isMultiWindow -> "split"
            fillsReliablePanel -> "full"
            hasReliableConstrainedBounds -> "split"
            else -> "unknown"
        }

        return mapOf(
            "schemaVersion" to 1,
            "isAutomotive" to isAutomotive,
            "isInMultiWindowMode" to isMultiWindow,
            "hostWindowState" to hostWindowState,
            "width" to currentWidth / density,
            "height" to currentHeight / density,
            "maximumWidth" to if (panelWidth > 0) panelWidth / density else 0,
            "maximumHeight" to if (panelHeight > 0) panelHeight / density else 0,
            "widthRatio" to widthRatio,
            "heightRatio" to heightRatio,
            "currentWidthPx" to currentWidth,
            "currentHeightPx" to currentHeight,
            "currentBoundsLeftPx" to currentBoundsLeft,
            "currentBoundsTopPx" to currentBoundsTop,
            "currentBoundsRightPx" to currentBoundsRight,
            "currentBoundsBottomPx" to currentBoundsBottom,
            "physicalWidthPx" to physicalWidth,
            "physicalHeightPx" to physicalHeight,
            "physicalDisplayReliable" to (physical != null),
            "insetLeft" to insetLeft / density,
            "insetTop" to insetTop / density,
            "insetRight" to insetRight / density,
            "insetBottom" to insetBottom / density,
        )
    }

    private fun registerDisplayListener() {
        if (displayListenerRegistered) return

        val displayManager =
            getSystemService(Context.DISPLAY_SERVICE) as DisplayManager

        displayManager.registerDisplayListener(
            displayListener,
            mainHandler,
        )

        displayListenerRegistered = true
    }

    private fun unregisterDisplayListener() {
        if (!displayListenerRegistered) return

        val displayManager =
            getSystemService(Context.DISPLAY_SERVICE) as DisplayManager

        displayManager.unregisterDisplayListener(displayListener)

        displayListenerRegistered = false
        mainHandler.removeCallbacks(displayModeRefresh)
    }

    private fun scheduleDisplayModeRefresh(delayMillis: Long = 160) {
        mainHandler.removeCallbacks(displayModeRefresh)
        mainHandler.postDelayed(displayModeRefresh, delayMillis)
    }

    @Suppress("DEPRECATION")
    private fun activeDisplay(): Display? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            display
        } else {
            windowManager.defaultDisplay
        }

    private fun applyPreferredDisplayMode(enabled: Boolean): Map<String, Any> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) {
            return displayModeInfo()
        }

        val activeDisplay = activeDisplay() ?: return displayModeInfo()
        val currentMode = activeDisplay.mode

        val compatibleModes = activeDisplay.supportedModes.filter {
            it.physicalWidth == currentMode.physicalWidth &&
                it.physicalHeight == currentMode.physicalHeight
        }

        val preferredMode = compatibleModes.maxWithOrNull(
            compareBy<Display.Mode> { it.refreshRate }
                .thenBy { it.modeId },
        ) ?: currentMode

        val attributes = window.attributes

        // Android recommends preferredRefreshRate when only the refresh rate
        // should change. Pinning preferredDisplayModeId as well can force a
        // heavy vendor mode transition and leaves less room for the scheduler
        // to reconcile Flutter, video and PiP surfaces.
        val targetModeId = 0
        val targetRefreshRate =
            if (enabled) preferredMode.refreshRate else 0f

        if (
            attributes.preferredDisplayModeId != targetModeId ||
            kotlin.math.abs(
                attributes.preferredRefreshRate - targetRefreshRate,
            ) > 0.01f
        ) {
            attributes.preferredDisplayModeId = targetModeId
            attributes.preferredRefreshRate = targetRefreshRate
            window.attributes = attributes
        }

        return displayModeInfo(
            if (enabled) preferredMode else currentMode,
        )
    }

    private fun displayModeInfo(
        preferredMode: Display.Mode? = null,
    ): Map<String, Any> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) {
            return mapOf(
                "enabled" to highRefreshRateEnabled,
                "currentRefreshRate" to 60.0,
                "maxRefreshRate" to 60.0,
                "preferredRefreshRate" to 60.0,
                "supportedRefreshRates" to listOf(60.0),
            )
        }

        val activeDisplay = activeDisplay()
            ?: return mapOf("enabled" to highRefreshRateEnabled)

        val currentMode = activeDisplay.mode

        val compatibleModes = activeDisplay.supportedModes.filter {
            it.physicalWidth == currentMode.physicalWidth &&
                it.physicalHeight == currentMode.physicalHeight
        }

        val rates = compatibleModes
            .map { it.refreshRate.toDouble() }
            .distinctBy {
                kotlin.math.round(it * 100).toInt()
            }
            .sorted()

        val bestMode =
            preferredMode ?: compatibleModes.maxByOrNull {
                it.refreshRate
            } ?: currentMode

        return mapOf(
            "enabled" to highRefreshRateEnabled,
            "currentRefreshRate" to currentMode.refreshRate.toDouble(),
            "maxRefreshRate" to (
                rates.maxOrNull()
                    ?: currentMode.refreshRate.toDouble()
                ),
            "preferredRefreshRate" to bestMode.refreshRate.toDouble(),
            "supportedRefreshRates" to rates,
            "width" to currentMode.physicalWidth,
            "height" to currentMode.physicalHeight,
            "displayId" to activeDisplay.displayId,
            "preferredDisplayModeId" to window.attributes.preferredDisplayModeId,
            "requestedRefreshRate" to window.attributes.preferredRefreshRate.toDouble(),
        )
    }
}