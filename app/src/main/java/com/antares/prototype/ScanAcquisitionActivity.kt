package com.antares.prototype

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.net.Uri
import android.os.Bundle
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.view.MotionEvent
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.content.FileProvider
import java.io.File
import java.util.UUID
import java.util.concurrent.Executors
import kotlin.math.cos
import kotlin.math.sin

internal enum class ScanAngle(val label: String) {
    FRONT("Straight ahead"), LEFT("Turn left about 45°"), RIGHT("Turn right about 45°")
}

internal object ScanCaptures {
    fun directory(context: Context, project: Long): File {
        require(project > 0) { "Select a SUBJECT first" }
        return File(File(context.filesDir, "scan-captures"), project.toString())
    }

    fun uri(context: Context, file: File): Uri =
        FileProvider.getUriForFile(context, "${context.packageName}.scan-capture", file)

    fun sourceFile(context: Context, project: Long, uri: Uri): File? {
        if (uri.authority != "${context.packageName}.scan-capture") return null
        val name = uri.lastPathSegment.orEmpty()
        require(ANGLE_FILE.matches(name) || STAGED_FILE.matches(name)) { "Invalid private photograph reference" }
        val file = File(directory(context, project), name)
        require(uri(context, file) == uri) { "Photograph belongs to another SUBJECT" }
        return file
    }

    fun stagePickerPhoto(context: Context, project: Long, original: Uri): File {
        val directory = directory(context, project)
        check(directory.isDirectory || directory.mkdirs()) { "Could not open private photo storage." }
        val target = File(directory, "PICKER-${UUID.randomUUID()}.img")
        context.contentResolver.openInputStream(original)?.use { input ->
            atomic(target) { output ->
                copy(input, output, java.security.MessageDigest.getInstance("SHA-256"), 128L * 1024 * 1024)
            }
        } ?: error("Could not open the selected photo.")
        return target
    }

    private val STAGED_FILE = Regex("PICKER-[0-9a-f-]{36}\\.img")
    val ANGLE_FILE = Regex("(FRONT|LEFT|RIGHT)-[0-9a-f-]{36}\\.jpg")
}

class ScanAcquisitionActivity : Activity() {
    private val reader = Executors.newSingleThreadExecutor()
    private val store by lazy { ProjectStore(applicationContext) }
    private var project = 0L
    private lateinit var content: LinearLayout
    private lateinit var body: LinearLayout
    private var pending: String? = null
    private var pendingExport: Bundle? = null
    private var busy = false

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        project = intent.getLongExtra("project", 0)
        pending = state?.getString("pendingCapture")
        pendingExport = state?.getBundle("meshExport")
        val subject = store.projects().singleOrNull { it.id == project }
        if (subject == null) {
            finish()
            return
        }
        val padding = dp(16)
        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setOnApplyWindowInsetsListener { view, insets ->
                @Suppress("DEPRECATION")
                view.setPadding(padding, padding + insets.systemWindowInsetTop, padding, insets.systemWindowInsetBottom)
                insets
            }
        }
        content.addView(TextView(this).apply { text = "SUBJECT · ${subject.name}"; textSize = 16f })
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(ScrollView(this).apply { addView(body) }, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(content)
        home()
    }

    override fun onResume() {
        super.onResume()
        if (::body.isInitialized && !busy) home()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("pendingCapture", pending)
        outState.putBundle("meshExport", pendingExport)
        super.onSaveInstanceState(outState)
    }

    override fun onDestroy() {
        reader.shutdownNow()
        store.close()
        super.onDestroy()
    }

    private fun home() {
        body.removeAllViews()
        label("Scan photographs and 3D meshes", 24f)
        label("Photographic mapping estimates shape. Use physical calibration and independent measurements to verify dimensions.")
        button("Take scan photographs") { cameraGuide() }
        button("Import 3D mesh (OBJ or PLY)") {
            @Suppress("DEPRECATION")
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("*/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), OPEN_MESH)
        }
        val meshes = store.meshes(project)
        if (meshes.isNotEmpty()) button("Open saved 3D mesh") {
            AlertDialog.Builder(this).setTitle("Open saved 3D mesh")
                .setItems(meshes.map { it.label }.toTypedArray()) { _, index -> openMesh(meshes[index]) }.show()
        }
        button("Back to mapping") { finish() }
    }

    private fun cameraGuide() {
        body.removeAllViews()
        label("Take scan photographs", 24f)
        label("Use even light and the rear camera. Keep a neutral expression. Keep the same person and camera distance for all views. Review each photo before saving.")
        for (angle in ScanAngle.entries) button(angle.label) { beginCapture(angle) }
        val drafts = ScanCaptures.directory(this, project).listFiles().orEmpty().filter { file ->
            ScanCaptures.ANGLE_FILE.matches(file.name) && file.length() > 0 &&
                store.captureTask(project, ScanCaptures.uri(this, file).toString())?.status in setOf(null, "failed")
        }.sortedByDescending { it.lastModified() }
        if (drafts.isNotEmpty()) button("Review unsaved photographs") {
            AlertDialog.Builder(this).setTitle("Unsaved scan photographs")
                .setItems(drafts.map {
                    "${angle(it).label} · ${java.text.DateFormat.getDateTimeInstance().format(java.util.Date(it.lastModified()))}"
                }.toTypedArray()) { _, index -> review(drafts[index]) }.show()
        }
        button("Back to scan options") { home() }
    }

    private fun beginCapture(angle: ScanAngle) {
        val directory = ScanCaptures.directory(this, project)
        val file = File(directory, "${angle.name}-${UUID.randomUUID()}.jpg")
        guarded {
            check(directory.isDirectory || directory.mkdirs()) { "Could not open private camera storage" }
            check(file.createNewFile()) { "Could not prepare a new photograph" }
            val output = ScanCaptures.uri(this, file)
            pending = file.name
            try {
                @Suppress("DEPRECATION")
                val intent = Intent(MediaStore.ACTION_IMAGE_CAPTURE).apply {
                    putExtra(MediaStore.EXTRA_OUTPUT, output)
                    clipData = ClipData.newRawUri("Scan photo", output)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                }
                startActivityForResult(intent, CAPTURE)
            } catch (error: Exception) {
                file.delete()
                pending = null
                throw IllegalStateException("Could not open the Android camera. Check that a camera app is enabled.", error)
            }
        }
    }

    @Deprecated("Platform camera and document picker result")
    override fun onActivityResult(request: Int, result: Int, data: Intent?) {
        super.onActivityResult(request, result, data)
        if (request == CAPTURE) {
            val name = pending?.takeIf(ScanCaptures.ANGLE_FILE::matches)
            pending = null
            val file = name?.let { File(ScanCaptures.directory(this, project), it) }
            if (file == null) return
            revokeUriPermission(ScanCaptures.uri(this, file),
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            if (result == RESULT_OK) review(file)
            else {
                file.delete()
                cameraGuide()
            }
        } else if (request == SAVE_DISTANCE_JSON || request == SAVE_DISTANCE_CSV) {
            val record = pendingExport
            pendingExport = null
            val destination = data?.data
            if (result == RESULT_OK && record != null && destination != null) guarded {
                val mesh = store.meshes(project).singleOrNull {
                    it.sha256 == record.getString("sha256") && it.format.name == record.getString("format")
                } ?: error("Open the saved mesh and choose Save As again")
                val distance = store.meshDistances(project, mesh).singleOrNull {
                    it.firstIndex == record.getInt("first") && it.secondIndex == record.getInt("second")
                } ?: error("Open the saved distance and choose Save As again")
                background("Saving and checking the exported file…", {
                    val bytes = (if (request == SAVE_DISTANCE_JSON) distance.json(mesh).toString(2) + "\n"
                        else distance.csv(mesh)).toByteArray(Charsets.UTF_8)
                    saveMeshDistance(applicationContext, destination, bytes)
                }) { saved ->
                    openMesh(mesh)
                    AlertDialog.Builder(this).setTitle("File saved").setMessage(saved).setPositiveButton("OK", null).show()
                }
            }
        } else if (request == OPEN_MESH && result == RESULT_OK) {
            val uri = data?.data ?: return
            AlertDialog.Builder(this).setTitle("Confirm the mesh belongs to this SUBJECT")
                .setMessage("Choose Import if you have verified the reference association. Imported coordinates remain in their source units.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Import") { _, _ ->
                    background("Checking and saving the mesh…", { MeshFiles(applicationContext).import(project, uri) }, ::openMesh)
                }.show()
        }
    }

    private fun angle(file: File) = ScanAngle.valueOf(file.name.substringBefore('-'))

    private fun review(file: File) {
        background("Opening the camera photograph…", {
            require(file.length() in 1..(128L * 1024 * 1024)) { "The camera did not return a usable photograph" }
            upright(file, 720)
        }) { bitmap ->
            body.removeAllViews()
            label(angle(file).label, 24f)
            label("Check that the intended person is visible and the photo is sharp. You will confirm the subject region before mapping.")
            body.addView(ImageView(this).apply {
                contentDescription = "Photograph captured for the selected SUBJECT"
                setImageBitmap(bitmap)
                adjustViewBounds = true
            }, LinearLayout.LayoutParams(-1, dp(275)))
            button("Keep photograph for this SUBJECT") {
                guarded {
                    val uri = ScanCaptures.uri(this, file).toString()
                    store.keepCapture(project, uri, "Scan photo · ${angle(file).label}")
                    ProcessingService.schedule(this)
                    cameraGuide()
                    AlertDialog.Builder(this).setTitle("Photograph queued")
                        .setMessage("Find it under Choose photograph in Deep Scan/Mapping when it finishes importing.")
                        .setPositiveButton("OK", null).show()
                }
            }
            button("Discard this capture") {
                guarded {
                    check(file.delete()) { "Could not remove this capture" }
                    cameraGuide()
                }
            }
        }
    }

    private fun openMesh(mesh: ProjectStore.Mesh) = background("Opening the saved mesh…", {
        MeshFiles(applicationContext).preview(project, mesh)
    }) { preview ->
        body.removeAllViews()
        label(mesh.label, 24f)
        label("${preview.vertices} vertices · ${preview.faces} faces")
        label("Drag to rotate the wireframe. To measure, tap two visible points. The result uses the mesh's unknown source units. Physical dimensions and uncertainty remain unverified.")
        val points = mutableListOf<Int>()
        val status = TextView(this).apply { text = "Choose the first point."; textSize = 16f }
        val save = Button(this).apply { text = "Keep distance for this SUBJECT"; isAllCaps = false; isEnabled = false }
        lateinit var wireframe: MeshView
        wireframe = MeshView(this, preview) { hit ->
            if (hit == null) {
                status.text = "Rotate or zoom the mesh until you can tap one point clearly."
            } else if (hit in points) {
                status.text = "Choose a different point."
            } else {
                if (points.size == 2) points.clear()
                points.add(hit)
                wireframe.mark(points)
                save.isEnabled = false
                status.text = if (points.size == 1) "Point ${hit + 1} selected. Choose the second point." else {
                    val distance = runCatching { preview.distance(points[0], points[1]) }.getOrNull()
                    save.isEnabled = distance != null
                    distance?.let { "Vertices ${it.firstIndex + 1} and ${it.secondIndex + 1} · ${it.sourceDistance} source units" }
                        ?: "These vertices have the same position. Choose two different points."
                }
            }
        }
        body.addView(wireframe, LinearLayout.LayoutParams(-1, dp(315)))
        val zoom = CheckBox(this).apply {
            text = "Zoom in"
            setOnCheckedChangeListener { _, checked -> wireframe.zoom(checked) }
        }
        body.addView(zoom)
        body.addView(status)
        body.addView(save)
        save.setOnClickListener {
            guarded {
                val distance = preview.distance(points[0], points[1])
                store.addMeshDistance(project, mesh, distance)
                showDistance(mesh, distance)
            }
        }
        button("Open saved distances") {
            val distances = store.meshDistances(project, mesh)
            if (distances.isEmpty()) {
                AlertDialog.Builder(this).setTitle("No saved distances")
                    .setMessage("Tap two points and choose Keep distance for this SUBJECT.")
                    .setPositiveButton("OK", null).show()
            } else AlertDialog.Builder(this).setTitle("Saved mesh distances")
                .setItems(distances.map { "Vertices ${it.firstIndex + 1} and ${it.secondIndex + 1}" }.toTypedArray()) { _, index ->
                    showDistance(mesh, distances[index])
                }.show()
        }
        button("Back to scan options") { home() }
    }

    private fun showDistance(mesh: ProjectStore.Mesh, distance: MeshDistance) {
        AlertDialog.Builder(this).setTitle("Saved mesh distance")
            .setMessage("${distance.sourceDistance} source units. Physical scale and uncertainty are unverified.")
            .setNegativeButton("Close", null)
            .setNeutralButton("Save As CSV") { _, _ -> guarded { chooseDistanceFile(mesh, distance, SAVE_DISTANCE_CSV) } }
            .setPositiveButton("Save As JSON") { _, _ -> guarded { chooseDistanceFile(mesh, distance, SAVE_DISTANCE_JSON) } }
            .show()
    }

    private fun chooseDistanceFile(mesh: ProjectStore.Mesh, distance: MeshDistance, format: Int) {
        val json = format == SAVE_DISTANCE_JSON
        pendingExport = Bundle().apply {
            putString("sha256", mesh.sha256)
            putString("format", mesh.format.name)
            putInt("first", distance.firstIndex)
            putInt("second", distance.secondIndex)
        }
        val preferences = getSharedPreferences("workspace", MODE_PRIVATE)
        @Suppress("DEPRECATION")
        startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
            .setType(if (json) "application/json" else "text/csv")
            .putExtra(Intent.EXTRA_TITLE, "DST${mesh.sha256.take(5)}.${if (json) "json" else "csv"}").apply {
                preferences.getString("exportFolder:$project", null)?.let {
                    putExtra(DocumentsContract.EXTRA_INITIAL_URI, Uri.parse(it))
                }
            }, format)
    }

    private fun <T> background(message: String, work: () -> T, success: (T) -> Unit) {
        busy = true
        body.removeAllViews()
        label(message, 18f)
        reader.execute {
            val result = runCatching(work)
            runOnUiThread {
                if (!isDestroyed && !isFinishing) {
                    busy = false
                    result.onSuccess(success).onFailure { error -> home(); showError(error) }
                } else (result.getOrNull() as? android.graphics.Bitmap)?.recycle()
            }
        }
    }

    private fun guarded(action: () -> Unit) {
        try { action() } catch (error: Exception) { showError(error) }
    }

    private fun showError(error: Throwable) {
        AlertDialog.Builder(this).setTitle("Could not finish")
            .setMessage(error.message?.take(220) ?: "Retry or choose a different file.")
            .setPositiveButton("OK", null).show()
    }

    private fun label(text: String, size: Float = 16f) {
        body.addView(TextView(this).apply { this.text = text; textSize = size; setPadding(0, dp(8), 0, dp(8)) })
    }

    private fun button(title: String, action: () -> Unit) {
        body.addView(Button(this).apply { text = title; isAllCaps = false; setOnClickListener { action() } })
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    private companion object {
        const val CAPTURE = 31
        const val OPEN_MESH = 32
        const val SAVE_DISTANCE_JSON = 33
        const val SAVE_DISTANCE_CSV = 34
    }
}

private class MeshView(context: Context, private val mesh: MeshPreview,
    private val select: (Int?) -> Unit) : View(context) {
    private var azimuth = 0.0
    private var elevation = 0.0
    private var zoom = 1.0
    private var downX = 0f
    private var downY = 0f
    private var dragging = false
    private var marked = emptyList<Int>()
    private val slop = android.view.ViewConfiguration.get(context).scaledTouchSlop
    private var previousX = 0f
    private var previousY = 0f
    private val projected = FloatArray(mesh.lines.size / 3 * 2)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.CYAN }

    init { contentDescription = "Rotatable wireframe preview of the imported geometry" }

    fun mark(points: List<Int>) {
        marked = points.toList()
        invalidate()
    }

    fun zoom(enabled: Boolean) {
        zoom = if (enabled) 2.1 else 1.0
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(Color.rgb(26, 30, 36))
        val scale = minOf(width, height) * 0.56 * zoom
        val cy = cos(azimuth)
        val sy = sin(azimuth)
        val cx = cos(elevation)
        val sx = sin(elevation)
        var out = 0
        for (index in mesh.lines.indices step 3) {
            val x = mesh.lines[index]
            val y = mesh.lines[index + 1]
            val z = mesh.lines[index + 2]
            projected[out++] = (width / 2.0 + (x * cy + z * sy) * scale).toFloat()
            projected[out++] = (height / 2.0 - (y * cx + (z * cy - x * sy) * sx) * scale).toFloat()
        }
        paint.color = Color.CYAN
        canvas.drawLines(projected, paint)
        paint.color = Color.YELLOW
        for (point in marked) {
            val endpoint = mesh.endpoints.indexOf(point)
            if (endpoint >= 0) canvas.drawCircle(projected[endpoint * 2], projected[endpoint * 2 + 1], 7f, paint)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent.requestDisallowInterceptTouchEvent(true)
                downX = event.x
                downY = event.y
                dragging = false
            }
            MotionEvent.ACTION_MOVE -> {
                if (!dragging && kotlin.math.hypot(event.x - downX, event.y - downY) > slop) dragging = true
                if (dragging) {
                    azimuth += (event.x - previousX) / 150.0
                    elevation += (event.y - previousY) / 150.0
                    invalidate()
                }
            }
            MotionEvent.ACTION_UP -> if (!dragging) {
                select(pickPoint(event.x, event.y))
                performClick()
            }
        }
        previousX = event.x
        previousY = event.y
        return true
    }

    private fun pickPoint(x: Float, y: Float): Int? {
        val hits = mutableMapOf<Int, Float>()
        val radius = 17 * resources.displayMetrics.density
        for (index in mesh.endpoints.indices) {
            val distance = kotlin.math.hypot(projected[index * 2] - x, projected[index * 2 + 1] - y)
            if (distance <= radius) hits[mesh.endpoints[index]] = distance
        }
        val ordered = hits.entries.sortedBy { it.value }
        val nearest = ordered.firstOrNull() ?: return null
        val next = ordered.getOrNull(1)
        if (next != null && next.value - nearest.value < 4 * resources.displayMetrics.density) return null
        return nearest.key
    }

    override fun performClick(): Boolean = super.performClick()
}
