package com.almuraqib.app.service

import android.accessibilityservice.AccessibilityService
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import com.almuraqib.app.data.AppPreferences
import com.almuraqib.app.data.DebugLogger
import com.almuraqib.app.engine.EscalationController
import com.almuraqib.app.engine.LexiconClassifier

class MuraqibAccessibilityService : AccessibilityService() {

    private lateinit var prefs: AppPreferences
    private lateinit var classifier: LexiconClassifier
    private lateinit var escalation: EscalationController
    private lateinit var overlayController: OverlayInterventionController

    private val mainHandler = Handler(Looper.getMainLooper())
    private var workerThread: HandlerThread? = null
    private var workerHandler: Handler? = null

    @Volatile
    private var isScanScheduled = false

    @Volatile
    private var lastScanCompletedMs = 0L

    @Volatile
    private var lastEventLogMs = 0L

    private val ignoredPackages = setOf(
        "com.almuraqib.app",
        "com.almuraqib.app.debug",
        "com.android.systemui",
        "com.android.settings"
    )

    override fun onServiceConnected() {
        super.onServiceConnected()
        DebugLogger.init(this)
        isRunning = true
        try {
            prefs = AppPreferences(this)
            classifier = LexiconClassifier(this)
            escalation = EscalationController(prefs)
            overlayController = OverlayInterventionController(this, this)
            workerThread = HandlerThread("MuraqibClassifierThread").apply { start() }
            workerHandler = workerThread?.looper?.let { Handler(it) }
            GuardForegroundService.start(this)
            DebugLogger.i(
                "A11yService",
                "CONNECTED! protection=${prefs.isProtectionEnabled}, overlayPerm=${Settings.canDrawOverlays(this)}, cooldown=${prefs.cooldownSeconds}s, sens=${prefs.sensitivity.name}"
            )
        } catch (t: Throwable) {
            DebugLogger.e("A11yService", "CRITICAL error inside onServiceConnected()", t)
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        event ?: return
        if (!::prefs.isInitialized || !::classifier.isInitialized || !::overlayController.isInitialized) {
            DebugLogger.w("A11yService", "Event received before service initialized")
            return
        }
        if (!prefs.isProtectionEnabled) return

        val pkg = event.packageName?.toString() ?: return
        if (ignoredPackages.contains(pkg)) return
        if (overlayController.isShowing()) return

        val snippet = buildString {
            event.text?.forEach { cs ->
                if (!cs.isNullOrBlank()) append(cs).append(' ')
            }
            if (!event.contentDescription.isNullOrBlank()) {
                append(event.contentDescription).append(' ')
            }
        }

        val immediateSourceText = runCatching { extractDirectNodeText(event.source) }.getOrDefault("")
        val eventText = if (immediateSourceText.isNotBlank()) "$snippet $immediateSourceText" else snippet

        val now = System.currentTimeMillis()
        if (now - lastEventLogMs >= EVENT_LOG_THROTTLE_MS) {
            lastEventLogMs = now
            DebugLogger.i(
                "A11yEvent",
                "pkg=$pkg type=${eventTypeName(event.eventType)} directLen=${eventText.length} cooldownReady=${escalation.canTrigger()}"
            )
        }

        val handler = workerHandler ?: return
        val isHighSignal = event.eventType == AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED ||
            event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED

        if (isHighSignal && eventText.isNotBlank()) {
            handler.post { inspectScreenAndText(pkg, eventText, scanFullTree = true) }
            return
        }

        if (isScanScheduled) return
        val elapsed = now - lastScanCompletedMs
        val delay = (MIN_SCAN_INTERVAL_MS - elapsed).coerceAtLeast(0L)
        isScanScheduled = true
        handler.postDelayed({
            isScanScheduled = false
            inspectScreenAndText(pkg, eventText, scanFullTree = true)
        }, delay)
    }

    private fun extractDirectNodeText(node: AccessibilityNodeInfo?): String {
        node ?: return ""
        if (node.isPassword) return ""
        return buildString {
            node.text?.let { if (it.isNotBlank()) append(it).append(' ') }
            node.contentDescription?.let { if (it.isNotBlank()) append(it).append(' ') }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                node.hintText?.let { if (it.isNotBlank()) append(it).append(' ') }
            }
        }
    }

    private fun inspectScreenAndText(pkg: String, eventSnippet: String, scanFullTree: Boolean) {
        lastScanCompletedMs = System.currentTimeMillis()
        if (!escalation.canTrigger()) return
        if (overlayController.isShowing()) return

        val collected = StringBuilder(eventSnippet)
        val visitedCount = IntArray(1)

        if (scanFullTree) {
            runCatching {
                val root = rootInActiveWindow
                if (root != null) {
                    collectVisibleText(root, collected, depth = 0, visited = visitedCount)
                }
            }.onFailure {
                DebugLogger.w("A11yScan", "rootInActiveWindow error on $pkg", it)
            }

            if (collected.length < MAX_SAMPLE_CHARS && visitedCount[0] < MAX_VISITED_NODES) {
                runCatching {
                    windows?.forEach { win ->
                        if (win.type == AccessibilityWindowInfo.TYPE_APPLICATION) {
                            win.root?.let { root ->
                                collectVisibleText(root, collected, depth = 0, visited = visitedCount)
                            }
                        }
                    }
                }.onFailure {
                    DebugLogger.w("A11yScan", "windows scan error on $pkg", it)
                }
            }
        }

        val sample = collected.toString().take(MAX_SAMPLE_CHARS)
        if (sample.isBlank()) return

        val result = classifier.classify(sample, prefs.sensitivity)
        if (result.triggered && result.category != null) {
            val tier = escalation.peekNextTier()
            val category = result.category
            DebugLogger.i(
                "Trigger",
                "MATCH pkg=$pkg cat=${category.name} score=${"%.2f".format(result.score)} tier=${tier.level} overlayPerm=${Settings.canDrawOverlays(this)}"
            )
            mainHandler.post {
                val shown = overlayController.show(category, tier)
                if (shown) {
                    escalation.commitTrigger()
                } else {
                    DebugLogger.e("Trigger", "overlayController.show() returned FALSE for pkg=$pkg")
                }
            }
        }
    }

    private fun collectVisibleText(
        node: AccessibilityNodeInfo?,
        out: StringBuilder,
        depth: Int,
        visited: IntArray
    ) {
        if (node == null || depth > MAX_TREE_DEPTH || visited[0] >= MAX_VISITED_NODES || out.length >= MAX_SAMPLE_CHARS) {
            return
        }
        if (node.isPassword) return
        visited[0]++

        node.text?.let {
            if (it.isNotBlank()) out.append(it).append(' ')
        }
        node.contentDescription?.let {
            if (it.isNotBlank()) out.append(it).append(' ')
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && node.isEditable) {
            node.hintText?.let {
                if (it.isNotBlank()) out.append(it).append(' ')
            }
        }

        val count = node.childCount
        for (i in 0 until count) {
            if (visited[0] >= MAX_VISITED_NODES || out.length >= MAX_SAMPLE_CHARS) break
            val child = node.getChild(i) ?: continue
            collectVisibleText(child, out, depth + 1, visited)
        }
    }

    private fun eventTypeName(type: Int): String = when (type) {
        AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED -> "TEXT_CHANGED"
        AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> "WINDOW_STATE"
        AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED -> "CONTENT_CHANGED"
        AccessibilityEvent.TYPE_VIEW_FOCUSED -> "VIEW_FOCUSED"
        AccessibilityEvent.TYPE_VIEW_CLICKED -> "VIEW_CLICKED"
        else -> "TYPE_$type"
    }

    override fun onInterrupt() {
        DebugLogger.w("A11yService", "onInterrupt() called")
        mainHandler.post {
            if (::overlayController.isInitialized) {
                overlayController.dismiss()
            }
        }
    }

    override fun onDestroy() {
        isRunning = false
        DebugLogger.w("A11yService", "onDestroy() called")
        workerThread?.quitSafely()
        workerThread = null
        workerHandler = null
        mainHandler.post {
            if (::overlayController.isInitialized) {
                overlayController.dismiss()
            }
        }
        super.onDestroy()
    }

    companion object {
        @Volatile
        var isRunning: Boolean = false
        private const val MIN_SCAN_INTERVAL_MS = 250L
        private const val EVENT_LOG_THROTTLE_MS = 1200L
        private const val MAX_TREE_DEPTH = 24
        private const val MAX_VISITED_NODES = 350
        private const val MAX_SAMPLE_CHARS = 4000
    }
}
