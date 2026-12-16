package com.kazuhira.hcsync

import android.Manifest
import android.animation.ValueAnimator
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.util.Size
import android.view.HapticFeedbackConstants
import android.view.LayoutInflater
import android.view.RoundedCorner
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.concurrent.futures.await
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.view.AccessibilityDelegateCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.core.view.updatePadding
import androidx.core.content.res.ResourcesCompat
import androidx.core.widget.TextViewCompat
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.PermissionController
import androidx.health.connect.client.records.MealType
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.io.File
import java.security.MessageDigest
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import kotlin.math.max

/**
 * The iDroid: camera feed behind a hologram, with three tabs (SCAN, LOG, CONFIG), a description
 * line and a prompt bar whose buttons always match what is on screen.
 */
class MainActivity : AppCompatActivity() {

    companion object {
        const val ACTION_QUICK_SCAN = "com.kazuhira.hcsync.action.QUICK_SCAN"
        const val EXTRA_QUICK_SCAN = "EXTRA_QUICK_SCAN"

        // SHA-256 of an API key that shipped as a default in early builds; wiped from prefs on launch
        private const val LEGACY_KEY_SHA256 = "710e5cb7f10d74a9c854b2dd1aae515a0ec3cfd2ffa7b97f9d3da3821cdc63ec"

        private const val TAB_SCAN = 0
        private const val TAB_LOG = 1
        private const val TAB_CONFIG = 2

        private const val CUSTOM_MODEL = "__custom__"
        private const val PREFS = "KazuhiraPrefs"
    }

    private enum class PromptKind { PRIMARY, NORMAL, ALERT }

    private class Prompt(
        val label: String,
        val kind: PromptKind = PromptKind.NORMAL,
        val enabled: Boolean = true,
        val shutterGlyph: Boolean = false,
        val action: () -> Unit
    )

    private class Choice(val id: String, val label: String, val hint: String)

    // ---- Views ----
    private lateinit var cameraPreviewView: PreviewView
    private lateinit var overlayView: IdroidOverlayView
    private lateinit var hud: LinearLayout
    private lateinit var tvOpticalStatus: TextView
    private lateinit var tabBar: IdroidTabBar
    private lateinit var panels: List<View>
    private lateinit var reticle: IdroidReticleView
    private lateinit var hudFrame: IdroidProjectionFrame
    private lateinit var panelHost: IdroidProjectionFrame
    private lateinit var tvTodayCount: TextView
    private lateinit var tvTodayCalories: TextView
    private lateinit var tvTodayMacros: TextView
    private lateinit var listViewHistory: ListView
    private lateinit var tvLogEmpty: TextView
    private lateinit var progressBar: ProgressBar
    private lateinit var statusText: TextView
    private lateinit var promptBar: LinearLayout
    private lateinit var promptButtons: List<TextView>
    /** Bottom outer corner of the prompt bar, matched to the screen's own rounding when Android reports it. */
    private var promptOuterRadius = 0f
    private var shownPrompts: Array<out Prompt> = emptyArray()

    // CONFIG panel
    private lateinit var optProvider: View
    private lateinit var optModel: View
    private lateinit var optApiKey: View
    private lateinit var optHealthConnect: View
    private lateinit var optSamsung: View
    private lateinit var layoutProviderChoices: LinearLayout
    private lateinit var layoutModelChoices: View
    private lateinit var layoutModelList: LinearLayout
    private lateinit var layoutApiKey: View
    private lateinit var layoutSamsungHelp: View
    private lateinit var tvProviderValue: TextView
    private lateinit var tvModelValue: TextView
    private lateinit var tvApiKeyValue: TextView
    private lateinit var tvLastScanValue: TextView
    private lateinit var tvHcValue: TextView
    private lateinit var etCustomModel: EditText
    private lateinit var etApiKey: EditText

    // ---- State ----
    private var currentTab = TAB_SCAN
    private var analysing = false
    private var deleteArmedFor: String? = null
    private var pendingCount = 0
    private var shownTodayKcal = 0.0
    private var kcalAnimator: ValueAnimator? = null
    private var openOption: View? = null
    private var draftProvider = "gemini"
    private var draftModel = GeminiVisionService.DEFAULT_GEMINI_MODEL
    private var draftKey = ""
    private var customModelChosen = false

    private lateinit var parallaxManager: IdroidParallaxManager
    private lateinit var localRepo: LocalMealRepository
    private lateinit var hcSync: HealthConnectSync
    private lateinit var logAdapter: RationLogAdapter
    private var healthPermissionResult: CompletableDeferred<Set<String>>? = null
    private var syncJob: Job? = null
    private var tempPhotoUri: Uri? = null
    private var imageCapture: ImageCapture? = null

    private lateinit var cameraLauncher: ActivityResultLauncher<Uri>
    private lateinit var galleryLauncher: ActivityResultLauncher<String>
    private lateinit var requestPermissionsLauncher: ActivityResultLauncher<Set<String>>
    private lateinit var requestCameraPermissionLauncher: ActivityResultLauncher<String>

    private val prefs by lazy { getSharedPreferences(PREFS, MODE_PRIVATE) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        localRepo = LocalMealRepository(this)
        hcSync = HealthConnectSync(this)
        initDefaultPrefs()
        bindViews()
        enterFullScreen()

        cameraPreviewView.implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        IdroidOverlayView.applyHoloColorGrade(cameraPreviewView)

        parallaxManager = IdroidParallaxManager(this)
        // The whole HUD tilts together over the fixed camera feed and hologram overlay
        parallaxManager.registerView(hud, translationDp = 8f, rotationDeg = 2.5f)

        findViewById<TextView>(R.id.tvAppTitle).text = "Kazuhira Sync ${BuildConfig.VERSION_NAME}"

        registerLaunchers()

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            startCamera()
        } else {
            requestCameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }

        tabBar.onTabClick = { switchTab(it) }

        logAdapter = RationLogAdapter(this)
        listViewHistory.adapter = logAdapter
        listViewHistory.setOnItemClickListener { _, _, position, _ ->
            val record = (logAdapter.getItem(position) as? LogRow.Meal)?.record ?: return@setOnItemClickListener
            toggleSelection(record, position)
        }

        promptButtons.forEach { button ->
            ViewCompat.setAccessibilityDelegate(button, object : AccessibilityDelegateCompat() {
                override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfoCompat) {
                    super.onInitializeAccessibilityNodeInfo(host, info)
                    info.className = android.widget.Button::class.java.name
                }
            })
        }

        setupConfigPanel()
        registerBackHandling()

        refreshHistoryList()
        statusText.text = scanDescription()
        if (savedInstanceState == null) playBootSequence() else reticle.lockIn(delay = 0)

        handleIncomingIntent(intent)
    }

    private fun bindViews() {
        cameraPreviewView = findViewById(R.id.cameraPreviewView)
        overlayView = findViewById(R.id.idroidOverlayView)
        hud = findViewById(R.id.layoutIdroidUi)
        tvOpticalStatus = findViewById(R.id.tvOpticalStatus)
        tabBar = findViewById(R.id.tabBar)
        hudFrame = findViewById(R.id.hudFrame)
        panelHost = findViewById(R.id.panelHost)
        panels = listOf(findViewById(R.id.panelScan), findViewById(R.id.panelLog), findViewById(R.id.panelConfig))
        // Square list rows are clipped to the rounded wells they sit in
        panels.drop(1).forEach { it.clipToOutline = true }
        reticle = findViewById(R.id.reticleView)
        tvTodayCount = findViewById(R.id.tvTodayCount)
        tvTodayCalories = findViewById(R.id.tvTodayCalories)
        tvTodayMacros = findViewById(R.id.tvTodayMacros)
        listViewHistory = findViewById(R.id.listViewHistory)
        tvLogEmpty = findViewById(R.id.tvLogEmpty)
        progressBar = findViewById(R.id.progressBar)
        statusText = findViewById(R.id.statusText)
        promptBar = findViewById(R.id.promptBar)
        promptButtons = listOf(findViewById(R.id.btnPromptA), findViewById(R.id.btnPromptB), findViewById(R.id.btnPromptC))
        promptOuterRadius = resources.getDimension(R.dimen.idroid_radius_control)
        promptBar.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> promptBar.post { matchScreenCorners() } }

        optProvider = findViewById(R.id.optProvider)
        optModel = findViewById(R.id.optModel)
        optApiKey = findViewById(R.id.optApiKey)
        optHealthConnect = findViewById(R.id.optHealthConnect)
        optSamsung = findViewById(R.id.optSamsung)
        layoutProviderChoices = findViewById(R.id.layoutProviderChoices)
        layoutModelChoices = findViewById(R.id.layoutModelChoices)
        layoutModelList = findViewById(R.id.layoutModelList)
        layoutApiKey = findViewById(R.id.layoutApiKey)
        layoutSamsungHelp = findViewById(R.id.layoutSamsungHelp)
        tvProviderValue = findViewById(R.id.tvProviderValue)
        tvModelValue = findViewById(R.id.tvModelValue)
        tvApiKeyValue = findViewById(R.id.tvApiKeyValue)
        tvLastScanValue = findViewById(R.id.tvLastScanValue)
        tvHcValue = findViewById(R.id.tvHcValue)
        etCustomModel = findViewById(R.id.etCustomModel)
        etApiKey = findViewById(R.id.etApiKey)
    }

    private fun registerLaunchers() {
        requestPermissionsLauncher = registerForActivityResult(PermissionController.createRequestPermissionResultContract()) { granted ->
            healthPermissionResult?.complete(granted)
            healthPermissionResult = null
        }

        requestCameraPermissionLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { isGranted ->
            if (isGranted) {
                startCamera()
            } else {
                tvOpticalStatus.text = "Optics standby"
                if (currentTab == TAB_SCAN) statusText.text = "Camera access is off. Capture again to allow it, or import a photo."
            }
        }

        // Fallback when the in-app camera is unavailable: the system camera app
        cameraLauncher = registerForActivityResult(ActivityResultContracts.TakePicture()) { success ->
            val uri = tempPhotoUri
            if (success && uri != null) processFoodImage(uri) else statusText.text = "Photo capture cancelled."
        }

        galleryLauncher = registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
            if (uri != null) processFoodImage(uri)
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        // Returning from the system camera, gallery or a permission screen can restore the bars
        if (hasFocus) window.hideSystemBars()
    }

    /**
     * Camera feed and hologram fill the whole display. Only the HUD is inset: by the camera cutout,
     * and by the keyboard while a CONFIG field is being typed in, so the prompt bar stays reachable.
     */
    private fun enterFullScreen() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.hideSystemBars()
        val baseTop = hud.paddingTop
        val baseBottom = hud.paddingBottom
        val baseLeft = hud.paddingLeft
        val baseRight = hud.paddingRight
        ViewCompat.setOnApplyWindowInsetsListener(hud) { v, insets ->
            val cutout = insets.getInsets(WindowInsetsCompat.Type.displayCutout())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            v.updatePadding(
                left = baseLeft + cutout.left,
                top = baseTop + cutout.top,
                right = baseRight + cutout.right,
                bottom = baseBottom + max(cutout.bottom, ime.bottom)
            )
            insets
        }
    }

    override fun onResume() {
        super.onResume()
        parallaxManager.start()
        // Refresh "today" after midnight and quietly push anything still pending
        refreshHistoryList()
        syncPending(interactive = false)
    }

    override fun onPause() {
        super.onPause()
        parallaxManager.stop()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncomingIntent(intent)
    }

    // ===================== Tabs, prompts and motion =====================

    private fun switchTab(index: Int) {
        if (index == currentTab) return
        val from = panels[currentTab]
        val to = panels[index]
        currentTab = index
        tabBar.activeIndex = index
        deleteArmedFor = null
        hideKeyboard()

        statusText.text = when (index) {
            TAB_SCAN -> scanDescription()
            TAB_LOG -> logDescription()
            else -> {
                if (!configDirty()) loadConfigDraft()
                renderConfig()
                renderHealthConnectStatus()
                "Choose how Kaz reads your meals and where rations are sent."
            }
        }
        refreshPrompts()
        showPanel(from, to)
    }

    /** Panels swap at once and the new one is projected top to bottom, like the iDroid changing pages. */
    private fun showPanel(from: View, to: View) {
        if (from === to) return
        from.visibility = View.GONE
        to.visibility = View.VISIBLE
        panelHost.project(260)
    }

    /** Opening the iDroid: the projection sweeps down the screen once, then the reticle fades onto the plate. */
    private fun playBootSequence() {
        hudFrame.project(420)
        reticle.alpha = 0f
        reticle.lockIn(delay = if (IdroidMotion.enabled) 300L else 0L)
    }

    /**
     * Android 12+ reports the radius of each rounded screen corner. The prompt bar's outer bottom corners
     * use that radius minus the gap to the screen edge, so the buttons run parallel to the bezel on any
     * phone. Older versions keep the regular control radius.
     */
    private fun matchScreenCorners() {
        val base = resources.getDimension(R.dimen.idroid_radius_control)
        var radius = base
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val corner = promptBar.rootWindowInsets?.getRoundedCorner(RoundedCorner.POSITION_BOTTOM_LEFT)
            val root = window.decorView
            if (corner != null && corner.radius > 0 && root.height > 0) {
                val loc = IntArray(2)
                promptBar.getLocationInWindow(loc)
                val gapX = loc[0].toFloat()
                val gapY = (root.height - loc[1] - promptBar.height).toFloat()
                radius = (corner.radius - max(gapX, gapY)).coerceIn(base, 28 * resources.displayMetrics.density)
            }
        }
        if (radius != promptOuterRadius) {
            promptOuterRadius = radius
            if (shownPrompts.isNotEmpty()) setPrompts(*shownPrompts)
        }
    }

    private fun setPrompts(vararg prompts: Prompt) {
        shownPrompts = prompts
        val inner = resources.getDimension(R.dimen.idroid_radius_control)
        val last = minOf(prompts.size, promptButtons.size) - 1
        promptButtons.forEachIndexed { i, button ->
            val prompt = prompts.getOrNull(i)
            if (prompt == null) {
                button.visibility = View.GONE
                button.setOnClickListener(null)
                return@forEachIndexed
            }
            button.visibility = View.VISIBLE
            button.text = prompt.label
            button.isEnabled = prompt.enabled
            // top-left, top-right, bottom-right, bottom-left: only the corners facing the bezel follow it
            val radii = floatArrayOf(
                inner, inner,
                if (i == last) promptOuterRadius else inner,
                if (i == 0) promptOuterRadius else inner
            )
            button.background = IdroidShapes.prompt(
                this,
                when (prompt.kind) {
                    PromptKind.PRIMARY -> IdroidShapes.Kind.PRIMARY
                    PromptKind.ALERT -> IdroidShapes.Kind.ALERT
                    PromptKind.NORMAL -> IdroidShapes.Kind.NORMAL
                },
                radii
            )
            // View.setBackground applies the state before attaching the drawable's callback, so the
            // state fade would never run and the fill would stay transparent. Settle it at once.
            button.jumpDrawablesToCurrentState()
            // Dark text on the white button needs the heavier cut to stay legible on a glossy screen
            button.typeface = ResourcesCompat.getFont(
                this, if (prompt.kind == PromptKind.PRIMARY) R.font.rajdhani_bold else R.font.rajdhani_semibold
            )
            button.setTextColor(
                ContextCompat.getColorStateList(
                    this,
                    when (prompt.kind) {
                        PromptKind.PRIMARY -> R.color.idroid_prompt_primary_text
                        PromptKind.ALERT -> R.color.idroid_warn
                        PromptKind.NORMAL -> R.color.idroid_prompt_text
                    }
                )
            )
            val glyph = if (prompt.shutterGlyph) ContextCompat.getDrawable(this, R.drawable.ic_prompt_capture) else null
            button.setCompoundDrawablesRelativeWithIntrinsicBounds(glyph, null, null, null)
            TextViewCompat.setCompoundDrawableTintList(button, button.textColors)
            (button.layoutParams as LinearLayout.LayoutParams).apply {
                weight = if (prompt.kind == PromptKind.PRIMARY && prompts.size > 1) 1.6f else 1f
                marginStart = if (i == 0) 0 else (6 * resources.displayMetrics.density).toInt()
            }
            button.setOnClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                prompt.action()
            }
        }
        promptBar.requestLayout()
    }

    private fun refreshPrompts() {
        when (currentTab) {
            TAB_SCAN -> setPrompts(
                Prompt(if (analysing) "Analysing" else "Capture", PromptKind.PRIMARY, enabled = !analysing, shutterGlyph = true) { onCapture() },
                Prompt("Import photo", enabled = !analysing) { galleryLauncher.launch("image/*") }
            )
            TAB_LOG -> {
                val selected = logAdapter.selectedRecord()
                if (selected == null) {
                    if (pendingCount > 0) {
                        setPrompts(
                            Prompt("Sync $pendingCount to Health Connect", PromptKind.ALERT) { syncPending(interactive = true) },
                            Prompt("Scan a meal") { switchTab(TAB_SCAN) }
                        )
                    } else {
                        setPrompts(Prompt("Scan a meal", PromptKind.PRIMARY, shutterGlyph = true) { switchTab(TAB_SCAN) })
                    }
                } else {
                    val pending = !selected.syncedToHealthConnect && selected.hcLinked
                    val armed = deleteArmedFor == selected.id
                    setPrompts(
                        Prompt("Edit") { editMeal(selected) },
                        if (pending) Prompt("Sync now", PromptKind.ALERT) { syncPending(interactive = true) }
                        else Prompt("Log again") { relogMeal(selected) },
                        Prompt(if (armed) "Confirm delete" else "Delete", if (armed) PromptKind.ALERT else PromptKind.NORMAL) { onDelete(selected) }
                    )
                }
            }
            TAB_CONFIG -> if (configDirty()) {
                setPrompts(
                    Prompt("Save changes", PromptKind.PRIMARY) { saveConfig() },
                    Prompt("Discard") { discardConfig() }
                )
            } else {
                setPrompts(Prompt("Scan a meal") { switchTab(TAB_SCAN) })
            }
        }
    }

    private fun scanDescription(): String = when {
        analysing -> "Kaz is reading the meal."
        imageCapture != null -> "Optics live. Frame the meal and capture."
        else -> "Capture opens the camera, or import a photo from the gallery."
    }

    private fun logDescription(): String {
        val selected = logAdapter.selectedRecord()
        return when {
            selected != null -> "${selected.mealName}, logged ${RationFormat.loggedPhrase(this, selected.instant.atZone(ZoneId.systemDefault()))}."
            logAdapter.mealCount == 0 -> "Nothing logged yet."
            pendingCount > 0 -> "$pendingCount change${if (pendingCount == 1) " is" else "s are"} not in Health Connect yet."
            else -> "Tap a ration to see its macros and notes."
        }
    }

    private fun registerBackHandling() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when {
                    currentTab == TAB_CONFIG && openOption != null -> collapseOption()
                    currentTab == TAB_LOG && logAdapter.selectedId != null -> {
                        deleteArmedFor = null
                        logAdapter.select(null)
                        statusText.text = logDescription()
                        refreshPrompts()
                    }
                    currentTab != TAB_SCAN -> switchTab(TAB_SCAN)
                    else -> {
                        isEnabled = false
                        onBackPressedDispatcher.onBackPressed()
                        isEnabled = true
                    }
                }
            }
        })
    }

    // ===================== SCAN =====================

    private fun onCapture() {
        when {
            ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED ->
                requestCameraPermissionLauncher.launch(Manifest.permission.CAMERA)
            imageCapture != null -> captureLiveTargetPhoto()
            else -> launchCamera()
        }
    }

    private fun startCamera() {
        lifecycleScope.launch {
            try {
                val cameraProvider = ProcessCameraProvider.getInstance(this@MainActivity).await()
                val preview = Preview.Builder().build().also {
                    it.setSurfaceProvider(cameraPreviewView.surfaceProvider)
                }
                // The scan is uploaded at 768 px anyway; capturing at full sensor resolution
                // (up to 50+ MP) only makes the shot, the file write and the decode slower
                imageCapture = ImageCapture.Builder()
                    .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                    .setResolutionSelector(
                        ResolutionSelector.Builder()
                            .setResolutionStrategy(
                                ResolutionStrategy(Size(1280, 960), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER)
                            )
                            .build()
                    )
                    .build()

                cameraProvider.unbindAll()
                cameraProvider.bindToLifecycle(this@MainActivity, CameraSelector.DEFAULT_BACK_CAMERA, preview, imageCapture)
                tvOpticalStatus.text = "Optics live"
                if (currentTab == TAB_SCAN && !analysing) statusText.text = scanDescription()
            } catch (e: Exception) {
                imageCapture = null
                tvOpticalStatus.text = "Optics offline"
                if (currentTab == TAB_SCAN) statusText.text = "The camera could not start (${e.message}). Capture opens the camera app instead."
            }
        }
    }

    private fun captureLiveTargetPhoto() {
        val capture = imageCapture ?: return launchCamera()
        val photoFile = File(cacheDir, "food_photo_${System.currentTimeMillis()}.jpg")
        val outputOptions = ImageCapture.OutputFileOptions.Builder(photoFile).build()

        statusText.text = "Capturing."
        overlayView.flash()
        setAnalysing(true)

        capture.takePicture(
            outputOptions,
            ContextCompat.getMainExecutor(this),
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                    setAnalysing(false)
                    processFoodImage(Uri.fromFile(photoFile))
                }

                override fun onError(exception: ImageCaptureException) {
                    setAnalysing(false)
                    statusText.text = "Capture failed (${exception.message}). Opening the camera app."
                    launchCamera()
                }
            }
        )
    }

    private fun launchCamera() {
        try {
            val photoFile = File(cacheDir, "food_photo_${System.currentTimeMillis()}.jpg")
            val uri = FileProvider.getUriForFile(this, "com.kazuhira.hcsync.fileprovider", photoFile)
            tempPhotoUri = uri
            cameraLauncher.launch(uri)
        } catch (e: Exception) {
            Toast.makeText(this, "The camera app could not open: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    private fun setAnalysing(value: Boolean) {
        analysing = value
        progressBar.visibility = if (value) View.VISIBLE else View.INVISIBLE
        overlayView.scanning = value
        reticle.caption = if (value) "Hold on, Kaz is reading the meal" else "Fill the frame with the plate"
        refreshPrompts()
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent == null) return
        if (ACTION_QUICK_SCAN == intent.action || intent.getBooleanExtra(EXTRA_QUICK_SCAN, false)) {
            switchTab(TAB_SCAN)
            reticle.lockIn()
            statusText.text = "Quick scan. Aim at the meal and capture."
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
                requestCameraPermissionLauncher.launch(Manifest.permission.CAMERA)
            }
        } else if (Intent.ACTION_SEND == intent.action && intent.type?.startsWith("image/") == true) {
            @Suppress("DEPRECATION")
            val imageUri = intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
            if (imageUri != null) processFoodImage(imageUri)
        }
    }

    private fun processFoodImage(imageUri: Uri) {
        val provider = savedProvider()
        val apiKey = savedKey()
        val modelName = savedModel()

        if (apiKey.isBlank()) {
            switchTab(TAB_CONFIG)
            expandOption(optApiKey, layoutApiKey)
            statusText.text = "Add your ${providerName(provider)} API key, save, then capture again."
            return
        }

        switchTab(TAB_SCAN)
        setAnalysing(true)
        statusText.text = "Kaz is reading the meal with $modelName."

        val visionService = GeminiVisionService(this, apiKey, modelName, provider)
        lifecycleScope.launch {
            val result = visionService.analyzeFoodImage(imageUri)
            setAnalysing(false)

            result.onSuccess { estimation ->
                val answeredBy = estimation.model.ifBlank { modelName }
                prefs.edit()
                    .putLong("LAST_SCAN_MS", estimation.elapsedMs)
                    .putString("LAST_SCAN_MODEL", answeredBy)
                    .apply()
                val seconds = String.format(Locale.US, "%.1f", estimation.elapsedMs / 1000.0)
                val fallback = if (!answeredBy.endsWith(modelName)) " ($modelName did not answer)" else ""
                statusText.text = "Read in $seconds s by $answeredBy$fallback. Check the values and log."
                showNewMealDialog(imageUri, estimation, visionService)
            }.onFailure { exception ->
                val errorMsg = describeAnalysisError(exception)
                statusText.text = errorMsg
                Toast.makeText(this@MainActivity, errorMsg, Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun describeAnalysisError(exception: Throwable): String {
        val message = exception.message.orEmpty()
        return when {
            exception is java.net.UnknownHostException ||
                message.contains("Unable to resolve host", ignoreCase = true) ||
                message.contains("Comms offline", ignoreCase = true) ->
                "No connection. Check Wi-Fi or mobile data and capture again."
            message.contains("API key not valid", ignoreCase = true) || message.contains("403") ->
                "The API key was rejected. Check it on the Config tab."
            message.contains("429") ->
                "The model's free-tier limit is used up for now. Wait a minute or pick another model on the Config tab."
            message.contains("Comms timeout", ignoreCase = true) ->
                "Every model took too long to answer. Try again, or pick gemini-3.5-flash-lite on the Config tab."
            else -> "Analysis failed: ${exception.localizedMessage ?: "unknown error"}"
        }
    }

    // ===================== LOG =====================

    private fun toggleSelection(record: LocalMealRecord, position: Int) {
        deleteArmedFor = null
        if (logAdapter.selectedId == record.id) {
            logAdapter.select(null)
        } else {
            listViewHistory.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            logAdapter.select(record.id)
            // Keep the opened detail on screen
            listViewHistory.post { listViewHistory.smoothScrollToPositionFromTop(position, listViewHistory.height / 5, 220) }
        }
        statusText.text = logDescription()
        refreshPrompts()
    }

    private fun onDelete(meal: LocalMealRecord) {
        if (deleteArmedFor != meal.id) {
            deleteArmedFor = meal.id
            listViewHistory.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            statusText.text = "Tap Confirm delete to remove ${meal.mealName}."
            refreshPrompts()
            return
        }
        deleteArmedFor = null
        deleteMeal(meal)
    }

    private fun showNewMealDialog(imageUri: Uri, estimation: MealEstimation, visionService: GeminiVisionService) {
        MealEditorDialog(
            activity = this,
            title = "CONFIRM RATION INTEL",
            saveLabel = "LOG RATION",
            initial = MealDraft.fromEstimation(estimation),
            imageUri = imageUri,
            onReanalyze = { hint -> visionService.analyzeFoodImage(imageUri, hint) }
        ) { draft ->
            commitMeal(newRecord(draft))
        }.show()
    }

    private fun relogMeal(meal: LocalMealRecord) {
        MealEditorDialog(
            activity = this,
            title = "RESUPPLY RATION",
            saveLabel = "LOG RATION",
            initial = MealDraft.fromRecord(meal).copy(mealTime = Instant.now(), mealType = MealType.MEAL_TYPE_UNKNOWN)
        ) { draft ->
            commitMeal(newRecord(draft))
        }.show()
    }

    private fun editMeal(meal: LocalMealRecord) {
        MealEditorDialog(
            activity = this,
            title = "AMEND RATION INTEL",
            saveLabel = "UPDATE RATION",
            initial = MealDraft.fromRecord(meal)
        ) { draft ->
            commitMeal(
                meal.copy(
                    mealName = draft.mealName,
                    calories = draft.calories,
                    proteinG = draft.proteinG,
                    carbG = draft.carbG,
                    fatG = draft.fatG,
                    timestampIso = draft.mealTime.toString(),
                    mealType = draft.mealType,
                    // Legacy entries cannot be addressed in Health Connect, so they keep their state
                    syncedToHealthConnect = if (meal.hcLinked) false else meal.syncedToHealthConnect
                )
            )
        }.show()
    }

    private fun newRecord(draft: MealDraft) = LocalMealRecord(
        id = System.currentTimeMillis().toString(),
        mealName = draft.mealName,
        calories = draft.calories,
        proteinG = draft.proteinG,
        carbG = draft.carbG,
        fatG = draft.fatG,
        notes = draft.notes,
        timestampIso = draft.mealTime.toString(),
        syncedToHealthConnect = false,
        mealType = draft.mealType,
        hcLinked = true
    )

    private fun deleteMeal(meal: LocalMealRecord) {
        localRepo.deleteMeal(meal.id)
        if (meal.hcLinked) localRepo.addPendingDelete(meal.clientRecordId)
        refreshHistoryList()
        if (!meal.hcLinked) {
            statusText.text = "Removed ${meal.mealName} from the log. It was logged before v2.2, so delete it in Samsung Health or Health Connect too."
            return
        }
        statusText.text = "Removed ${meal.mealName}."
        // Only prompt for access if the record may actually exist in Health Connect
        syncPending(interactive = meal.syncedToHealthConnect)
    }

    // ===================== Health Connect sync =====================

    /** Saves the meal locally, then pushes it to Health Connect (insert or update). */
    private fun commitMeal(meal: LocalMealRecord) {
        localRepo.saveMeal(meal)
        logAdapter.highlightId = meal.id
        refreshHistoryList()
        if (!meal.hcLinked) {
            statusText.text = "Updated in this app. It was logged before v2.2, so its Health Connect entry is unchanged."
            return
        }

        statusText.text = "Sending ${meal.mealName} to Health Connect."
        progressBar.visibility = View.VISIBLE
        lifecycleScope.launch {
            try {
                if (!ensureHealthConnectAccess(interactive = true)) {
                    statusText.text = "Saved in this app only. ${healthConnectProblem()}"
                    return@launch
                }
                hcSync.upsert(meal)
                localRepo.markSynced(meal.id, true)
                statusText.text = "Logged ${meal.mealName}, ${RationFormat.kcal(meal.calories)} kcal, to Health Connect."
            } catch (e: Exception) {
                statusText.text = "Saved in this app only (Health Connect: ${e.message}). Sync it from the Log tab."
            } finally {
                if (!analysing) progressBar.visibility = View.INVISIBLE
                refreshHistoryList()
            }
        }
    }

    /** Pushes unsynced meals and pending deletions to Health Connect. */
    private fun syncPending(interactive: Boolean) {
        if (syncJob?.isActive == true) return
        val pendingMeals = localRepo.getMeals().filter { !it.syncedToHealthConnect && it.hcLinked }
        val pendingDeletes = localRepo.getPendingDeletes()
        if (pendingMeals.isEmpty() && pendingDeletes.isEmpty()) return

        syncJob = lifecycleScope.launch {
            try {
                if (!ensureHealthConnectAccess(interactive)) {
                    if (interactive) statusText.text = healthConnectProblem()
                    return@launch
                }
                var failures = 0
                if (pendingDeletes.isNotEmpty()) {
                    try {
                        hcSync.delete(pendingDeletes)
                        localRepo.removePendingDeletes(pendingDeletes)
                    } catch (e: Exception) {
                        failures += pendingDeletes.size
                    }
                }
                for (meal in pendingMeals) {
                    try {
                        hcSync.upsert(meal)
                        localRepo.markSynced(meal.id, true)
                    } catch (e: Exception) {
                        failures++
                    }
                }
                val total = pendingMeals.size + pendingDeletes.size
                if (interactive || failures > 0) {
                    statusText.text = if (failures == 0) {
                        "Health Connect is up to date ($total change${if (total == 1) "" else "s"} sent)."
                    } else {
                        "$failures change${if (failures == 1) "" else "s"} could not reach Health Connect. Try Sync again later."
                    }
                }
            } catch (e: Exception) {
                if (interactive) statusText.text = "Health Connect sync failed: ${e.message}"
            } finally {
                refreshHistoryList()
            }
        }
    }

    /**
     * Returns true when Health Connect is installed and write access is granted. With [interactive],
     * asks the user for access (or sends them to install / update Health Connect) when needed.
     */
    private suspend fun ensureHealthConnectAccess(interactive: Boolean): Boolean {
        when (hcSync.sdkStatus()) {
            HealthConnectClient.SDK_AVAILABLE -> Unit
            HealthConnectClient.SDK_UNAVAILABLE_PROVIDER_UPDATE_REQUIRED -> {
                if (interactive) openIntentSafely(hcSync.installIntent())
                return false
            }
            else -> return false
        }
        if (hcSync.hasPermissions()) return true
        if (!interactive) return false

        val result = healthPermissionResult ?: CompletableDeferred<Set<String>>().also {
            healthPermissionResult = it
            requestPermissionsLauncher.launch(HealthConnectSync.PERMISSIONS)
        }
        return result.await().containsAll(HealthConnectSync.PERMISSIONS)
    }

    private fun healthConnectProblem(): String = when (hcSync.sdkStatus()) {
        HealthConnectClient.SDK_AVAILABLE -> "Health Connect write access is not granted. Grant it on the Config tab."
        HealthConnectClient.SDK_UNAVAILABLE_PROVIDER_UPDATE_REQUIRED -> "Install or update Health Connect from the Play Store."
        else -> "Health Connect is not available on this device."
    }

    private fun openIntentSafely(intent: Intent): Boolean = try {
        startActivity(intent)
        true
    } catch (e: Exception) {
        false
    }

    // ===================== Log data =====================

    private fun refreshHistoryList() {
        val meals = localRepo.getMeals()
        updateTodaySummary(meals)
        logAdapter.submit(meals)
        tvLogEmpty.visibility = if (meals.isEmpty()) View.VISIBLE else View.GONE
        pendingCount = meals.count { !it.syncedToHealthConnect && it.hcLinked } + localRepo.getPendingDeletes().size
        if (deleteArmedFor != null && meals.none { it.id == deleteArmedFor }) deleteArmedFor = null
        refreshPrompts()
    }

    private fun updateTodaySummary(meals: List<LocalMealRecord>) {
        val today = LocalDate.now()
        val zone = ZoneId.systemDefault()
        val todayMeals = meals.filter { it.instant.atZone(zone).toLocalDate() == today }
        animateTodayKcal(todayMeals.sumOf { it.calories })
        tvTodayCount.text = when (todayMeals.size) {
            0 -> "Today, no rations yet"
            1 -> "Today, 1 ration"
            else -> "Today, ${todayMeals.size} rations"
        }
        tvTodayMacros.text = "P ${RationFormat.grams(todayMeals.sumOf { it.proteinG })}   " +
            "C ${RationFormat.grams(todayMeals.sumOf { it.carbG })}   " +
            "F ${RationFormat.grams(todayMeals.sumOf { it.fatG })}"
    }

    /** Rolls the big calorie readout from its current value to [target], like the iDroid's counters. */
    private fun animateTodayKcal(target: Double) {
        kcalAnimator?.cancel()
        val from = shownTodayKcal
        if (RationFormat.kcal(from) == RationFormat.kcal(target) || !ValueAnimator.areAnimatorsEnabled()) {
            shownTodayKcal = target
            tvTodayCalories.text = RationFormat.kcal(target)
            return
        }
        kcalAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 700
            interpolator = DecelerateInterpolator(1.6f)
            addUpdateListener {
                shownTodayKcal = from + (target - from) * (it.animatedValue as Float)
                tvTodayCalories.text = RationFormat.kcal(shownTodayKcal)
            }
            start()
        }
    }

    // ===================== CONFIG =====================

    private fun initDefaultPrefs() {
        val editor = prefs.edit()

        // Clean up any legacy hardcoded key
        val legacyKey = prefs.getString("GEMINI_API_KEY", null) ?: prefs.getString("API_KEY", null)
        if (legacyKey != null && sha256(legacyKey) == LEGACY_KEY_SHA256) {
            editor.putString("API_KEY", "").putString("GEMINI_API_KEY", "")
        }
        if (!prefs.contains("AI_PROVIDER")) editor.putString("AI_PROVIDER", "gemini")
        if (!prefs.contains("API_KEY") && !prefs.contains("GEMINI_API_KEY")) editor.putString("API_KEY", "")
        if (!prefs.contains("MODEL_NAME")) {
            editor.putString("MODEL_NAME", prefs.getString("GEMINI_MODEL", GeminiVisionService.DEFAULT_GEMINI_MODEL))
        }
        editor.apply()
    }

    private fun sha256(value: String): String =
        MessageDigest.getInstance("SHA-256").digest(value.toByteArray()).joinToString("") { "%02x".format(it) }

    private fun savedProvider(): String = prefs.getString("AI_PROVIDER", "gemini") ?: "gemini"
    private fun savedKey(): String = prefs.getString("API_KEY", prefs.getString("GEMINI_API_KEY", "")) ?: ""
    private fun savedModel(): String =
        prefs.getString("MODEL_NAME", prefs.getString("GEMINI_MODEL", GeminiVisionService.DEFAULT_GEMINI_MODEL))
            ?: GeminiVisionService.DEFAULT_GEMINI_MODEL

    private fun isOpenRouter(provider: String) = provider.equals("openrouter", ignoreCase = true)
    private fun providerName(provider: String) = if (isOpenRouter(provider)) "OpenRouter" else "Google Gemini"

    private fun modelChoices(provider: String): List<Choice> {
        val prefix = if (isOpenRouter(provider)) "google/" else ""
        return listOf(
            Choice("${prefix}gemini-4-hydrogen", "${prefix}gemini-4-hydrogen", "Most accurate"),
            Choice("${prefix}gemini-3.5-flash-lite", "${prefix}gemini-3.5-flash-lite", "Fastest"),
            Choice("${prefix}gemini-3.8-flash", "${prefix}gemini-3.8-flash", "Previous default"),
            Choice(CUSTOM_MODEL, "Custom model ID", "")
        )
    }

    private fun setupConfigPanel() {
        optProvider.setOnClickListener { toggleOption(optProvider, layoutProviderChoices) }
        optModel.setOnClickListener { toggleOption(optModel, layoutModelChoices) }
        optApiKey.setOnClickListener { toggleOption(optApiKey, layoutApiKey) }
        optSamsung.setOnClickListener { toggleOption(optSamsung, layoutSamsungHelp) }
        optHealthConnect.setOnClickListener { onHealthConnectOption() }

        etApiKey.addTextChangedListener(afterChange {
            draftKey = it.trim()
            renderApiKeyValue()
            refreshPrompts()
        })
        etCustomModel.addTextChangedListener(afterChange {
            if (!customModelChosen) return@afterChange
            draftModel = it.trim()
            tvModelValue.text = draftModel.ifBlank { "Type a model ID" }
            refreshPrompts()
        })

        loadConfigDraft()
        renderConfig()
    }

    private fun afterChange(onChange: (String) -> Unit) = object : TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
        override fun afterTextChanged(s: Editable?) = onChange(s?.toString().orEmpty())
    }

    private fun loadConfigDraft() {
        draftProvider = savedProvider()
        draftModel = savedModel()
        draftKey = savedKey()
        customModelChosen = modelChoices(draftProvider).none { it.id == draftModel }
        etApiKey.setText(draftKey)
        etCustomModel.setText(if (customModelChosen) draftModel else "")
    }

    private fun configDirty(): Boolean =
        draftProvider != savedProvider() || draftModel != savedModel() || draftKey != savedKey()

    private fun renderConfig() {
        tvProviderValue.text = providerName(draftProvider)
        buildChoices(
            layoutProviderChoices,
            listOf(Choice("gemini", "Google Gemini", "AI Studio key"), Choice("openrouter", "OpenRouter", "OpenRouter key")),
            if (isOpenRouter(draftProvider)) "openrouter" else "gemini"
        ) { picked ->
            if (picked == draftProvider) return@buildChoices
            draftProvider = picked
            // Model IDs differ per provider ("google/..." on OpenRouter)
            if (draftModel.contains("/") != isOpenRouter(picked)) {
                draftModel = if (isOpenRouter(picked)) GeminiVisionService.DEFAULT_OPENROUTER_MODEL else GeminiVisionService.DEFAULT_GEMINI_MODEL
                customModelChosen = false
                etCustomModel.setText("")
            }
            renderConfig()
            refreshPrompts()
        }

        tvModelValue.text = draftModel.ifBlank { "Type a model ID" }
        buildChoices(layoutModelList, modelChoices(draftProvider), if (customModelChosen) CUSTOM_MODEL else draftModel) { picked ->
            if (picked == CUSTOM_MODEL) {
                customModelChosen = true
                draftModel = etCustomModel.text.toString().trim()
                etCustomModel.visibility = View.VISIBLE
                etCustomModel.requestFocus()
                showKeyboard(etCustomModel)
            } else {
                customModelChosen = false
                draftModel = picked
                hideKeyboard()
            }
            renderConfig()
            refreshPrompts()
        }
        etCustomModel.visibility = if (customModelChosen) View.VISIBLE else View.GONE

        etApiKey.hint = if (isOpenRouter(draftProvider)) "Paste your OpenRouter key (sk-or-...)" else "Paste your Google AI Studio key (AIza...)"
        findViewById<TextView>(R.id.tvApiKeyHelp).text = if (isOpenRouter(draftProvider)) {
            "Create a key at openrouter.ai. It stays on this phone."
        } else {
            "Get a free key at aistudio.google.com. It stays on this phone."
        }
        renderApiKeyValue()

        val lastMs = prefs.getLong("LAST_SCAN_MS", -1)
        val lastModel = prefs.getString("LAST_SCAN_MODEL", null)
        tvLastScanValue.text = if (lastMs < 0 || lastModel == null) "No scans yet"
            else "${String.format(Locale.US, "%.1f", lastMs / 1000.0)} s on $lastModel"
    }

    private fun renderApiKeyValue() {
        tvApiKeyValue.text = when {
            draftKey.isBlank() -> "Not set"
            draftKey.length <= 8 -> "Set"
            else -> "${draftKey.take(4)}…${draftKey.takeLast(3)}"
        }
        if (draftKey.isBlank()) tvApiKeyValue.setTextColor(ContextCompat.getColor(this, R.color.idroid_warn))
        else tvApiKeyValue.setTextColor(ContextCompat.getColorStateList(this, R.color.idroid_option_value))
    }

    private fun buildChoices(container: LinearLayout, choices: List<Choice>, selectedId: String, onPick: (String) -> Unit) {
        container.removeAllViews()
        val inflater = LayoutInflater.from(this)
        choices.forEach { choice ->
            val row = inflater.inflate(R.layout.item_choice, container, false)
            row.findViewById<TextView>(R.id.choiceName).text = choice.label
            row.findViewById<TextView>(R.id.choiceHint).text = choice.hint
            row.isSelected = choice.id == selectedId
            row.contentDescription = buildString {
                append(choice.label)
                if (choice.hint.isNotEmpty()) append(", ${choice.hint}")
                if (row.isSelected) append(", chosen")
            }
            row.setOnClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                onPick(choice.id)
            }
            container.addView(row)
        }
    }

    private fun toggleOption(row: View, detail: View) {
        if (openOption === row) collapseOption() else expandOption(row, detail)
    }

    private fun expandOption(row: View, detail: View) {
        collapseOption()
        openOption = row
        row.isActivated = true
        detail.visibility = View.VISIBLE
        IdroidMotion.fadeIn(detail)
        statusText.text = when (row) {
            optProvider -> "Pick where scans are sent. Both use the same Gemini models."
            optModel -> "Choose the model Kaz uses to read your meals. Flash-Lite answers fastest."
            optApiKey -> "Paste the key for ${providerName(draftProvider)}, then save."
            else -> "Samsung Health reads rations through Health Connect."
        }
        if (row === optApiKey) {
            etApiKey.requestFocus()
            showKeyboard(etApiKey)
        }
    }

    private fun collapseOption() {
        val row = openOption ?: return
        row.isActivated = false
        openOption = null
        listOf(layoutProviderChoices, layoutModelChoices, layoutApiKey, layoutSamsungHelp).forEach {
            it.visibility = View.GONE
        }
        hideKeyboard()
    }

    private fun saveConfig() {
        val model = draftModel.ifBlank {
            if (isOpenRouter(draftProvider)) GeminiVisionService.DEFAULT_OPENROUTER_MODEL else GeminiVisionService.DEFAULT_GEMINI_MODEL
        }
        prefs.edit()
            .putString("AI_PROVIDER", draftProvider)
            .putString("API_KEY", draftKey)
            .putString("MODEL_NAME", model)
            .putString("GEMINI_API_KEY", draftKey)
            .putString("GEMINI_MODEL", model)
            .apply()
        draftModel = model
        collapseOption()
        renderConfig()
        statusText.text = "Saved. Kaz now reads meals with $model."
        refreshPrompts()
    }

    private fun discardConfig() {
        collapseOption()
        loadConfigDraft()
        renderConfig()
        statusText.text = "Changes discarded."
        refreshPrompts()
    }

    private fun renderHealthConnectStatus() {
        lifecycleScope.launch {
            val granted = try { hcSync.hasPermissions() } catch (e: Exception) { false }
            val status = hcSync.sdkStatus()
            tvHcValue.text = when {
                granted -> "Write access granted"
                status == HealthConnectClient.SDK_AVAILABLE -> "Tap to grant access"
                status == HealthConnectClient.SDK_UNAVAILABLE_PROVIDER_UPDATE_REQUIRED -> "Install or update"
                else -> "Not available"
            }
            if (granted) tvHcValue.setTextColor(ContextCompat.getColorStateList(this@MainActivity, R.color.idroid_option_value))
            else tvHcValue.setTextColor(ContextCompat.getColor(this@MainActivity, R.color.idroid_warn))
        }
    }

    private fun onHealthConnectOption() {
        collapseOption()
        lifecycleScope.launch {
            when {
                hcSync.sdkStatus() != HealthConnectClient.SDK_AVAILABLE -> openIntentSafely(hcSync.installIntent())
                !hcSync.hasPermissions() -> {
                    if (ensureHealthConnectAccess(interactive = true)) syncPending(interactive = true)
                }
                !openIntentSafely(hcSync.settingsIntent()) ->
                    statusText.text = "Open Health Connect from the system settings to manage access."
            }
            renderHealthConnectStatus()
        }
    }

    private fun showKeyboard(view: View) {
        view.post {
            (getSystemService(INPUT_METHOD_SERVICE) as? InputMethodManager)?.showSoftInput(view, InputMethodManager.SHOW_IMPLICIT)
        }
    }

    private fun hideKeyboard() {
        val focused = currentFocus ?: return
        (getSystemService(INPUT_METHOD_SERVICE) as? InputMethodManager)?.hideSoftInputFromWindow(focused.windowToken, 0)
        focused.clearFocus()
    }
}
