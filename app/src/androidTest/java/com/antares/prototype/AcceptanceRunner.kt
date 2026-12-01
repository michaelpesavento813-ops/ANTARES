package com.antares.prototype

import android.app.Activity
import android.app.Instrumentation
import android.content.ContentValues
import android.content.Intent
import android.content.SharedPreferences
import android.database.sqlite.SQLiteDatabase
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.TextView
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.provider.MediaStore
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs
import java.io.ByteArrayOutputStream
import java.security.MessageDigest

class AcceptanceRunner : Instrumentation() {
    override fun onCreate(arguments: Bundle) {
        super.onCreate(arguments)
        start()
    }

    override fun onStart() {
        val report = Bundle()
        val owned = mutableListOf<Uri>()
        try {
            val checkStarted = SystemClock.elapsedRealtime()
            val resolver = targetContext.contentResolver
            val subjectName = "Acceptance subject ${System.nanoTime()}"
            val active = ProjectStore(targetContext).use { it.addProject(subjectName) }
            val prefs = targetContext.getSharedPreferences("workspace", android.content.Context.MODE_PRIVATE)
            check(android.os.Build.VERSION.SDK_INT == 35) { "Acceptance requires API 35" }
            val fixture = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888)
            fixture.eraseColor(Color.rgb(30, 75, 105))
            val bytes = ByteArrayOutputStream().apply {
                check(fixture.compress(Bitmap.CompressFormat.PNG, 100, this))
                fixture.recycle()
            }.toByteArray()

            fun doc(name: String, mime: String, content: ByteArray? = null): Uri {
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                    put(MediaStore.MediaColumns.MIME_TYPE, mime)
                    put(MediaStore.MediaColumns.RELATIVE_PATH, "Download/ANTARES acceptance")
                }
                return requireNotNull(resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)).also {
                    owned.add(it)
                    resolver.openOutputStream(it, "wt")!!.use { stream ->
                        if (content != null) stream.write(content)
                    }
                }
            }

            fun read(uri: Uri) = resolver.openInputStream(uri)!!.use { it.readBytes() }
            fun sha(value: ByteArray) = MessageDigest.getInstance("SHA-256").digest(value)
                .joinToString("") { "%02x".format(it) }

            check(prefs.edit().putLong("project", active).remove("photo").commit())
            val mainActivity = startActivitySync(Intent(targetContext, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
            verifyWorkflowRoutes(mainActivity, subjectName)
            verifyScanIntakeRoute(mainActivity, subjectName)
            val source = doc("acceptance.png", "image/png", bytes)
            val portraitBytes = context.assets.open("astronaut.png").use { it.readBytes() }
            val portrait = doc("portrait.png", "image/png", portraitBytes)
            val malformed = doc("malformed.png", "image/png", "damaged input".toByteArray())
            val jsonTarget = doc("ant_acceptance.json", "application/json")
            val csvTarget = doc("ant_acceptance.csv", "text/csv")
            val occupied = doc("ant_existing.csv", "text/csv", "existing bytes".toByteArray())
            val batchJsonTarget = doc("project_output.json", "application/json")
            val batchCsvTarget = doc("project_output.csv", "text/csv")
            val recoveryTarget = doc("interrupted_output.json", "application/json")
            val pngTarget = doc("ant_grayscale.png", "image/png")
            val project = active

            fun submit(kind: String, uri: Uri? = null, parent: Long? = null): Long =
                ProjectStore(targetContext).use { it.queue(project, kind, uri?.toString().orEmpty(), "Test $kind", parent) }

            fun await(id: Long, status: String = "done"): ProjectStore.Task {
                ProcessingService.schedule(targetContext)
                val end = SystemClock.elapsedRealtime() + 150_000
                ProjectStore(targetContext).use { db ->
                    while (SystemClock.elapsedRealtime() < end) {
                        val job = requireNotNull(db.task(id))
                        if (job.status != "queued") {
                            check(job.status == status) { "Job ${job.kind}: ${job.status}, ${job.detail}" }
                            return job
                        }
                        SystemClock.sleep(250)
                    }
                }
                error("Timed out waiting for job $id")
            }

            val badImport = submit("import", malformed)
            val imported = submit("import", source)
            val photo = await(imported)
            await(badImport, "failed")
            check(photo.hash == sha(bytes) && photo.bytes == bytes.size.toLong() && photo.width == 256)
            check(originalFile(targetContext, photo.hash!!).readBytes().contentEquals(bytes))
            val exact = await(submit("import", source))
            check(exact.detail.contains("Exact SHA-256 match") && exact.imageAlias != photo.imageAlias)

            val portraitImport = submit("import", portrait)
            await(portraitImport)
            verifyImportedScanPreview(project, portraitImport)
            val scan = submit("scan", parent = imported)
            val preview = submit("png", parent = imported)
            await(scan)
            await(preview)
            await(submit("json", jsonTarget, scan))
            await(submit("csv", csvTarget, scan))
            await(submit("csv", occupied, scan), "failed")
            await(submit("save_png", pngTarget, preview))
            val json = JSONObject(read(jsonTarget).decodeToString())
            val record = json.getJSONArray("results").getJSONObject(0)
            val csv = read(csvTarget).decodeToString()
            check(json.getLong("batchId") == scan)
            verifyPhotographicEstimate(json)
            verifyPhotographicEstimate(record)
            check(csv.lineSequence().first().endsWith("mapping_mode,measurement,calibration_status,physical_validation,coordinate_system"))
            check(csv.contains("\"photographic_reconstruction\",\"estimated\",\"uncalibrated\",\"unverified\""))
            check(record.getString("status") == "no_face" && record.getInt("landmarkCount") == 0)
            check(record.getString("sha256") == sha(bytes) && csv.contains("\"no_face\""))
            check(read(occupied).decodeToString() == "existing bytes")
            val png = read(pngTarget)
            check(png.size > 8 && png.copyOfRange(1, 4).decodeToString() == "PNG")
            check(read(source).contentEquals(bytes))
            val batch = ProjectStore(targetContext).use { it.queueBatch(project) }
            await(batch)
            await(submit("json", batchJsonTarget, batch))
            await(submit("csv", batchCsvTarget, batch))
            val projectJson = JSONObject(read(batchJsonTarget).decodeToString())
            val rows = projectJson.getJSONArray("results")
            check(projectJson.getLong("batchId") == batch && rows.length() == 3)
            verifyPhotographicEstimate(projectJson)
            val face = rows.getJSONObject(2)
            verifyPhotographicEstimate(face)
            check(face.getString("status") == "detected" && face.getInt("landmarkCount") == 478)
            val measured = face.getJSONArray("landmarks")
            val expected = context.assets.open("astronaut-cpu-reference.json").use {
                JSONArray(it.bufferedReader().readText())
            }
            check(expected.length() == measured.length())
            var maxDelta = 0.0
            for (index in 0 until expected.length()) {
                for (axis in listOf("x", "y", "z")) {
                    maxDelta = maxOf(maxDelta, abs(
                        measured.getJSONObject(index).getDouble(axis) - expected.getJSONObject(index).getDouble(axis)
                    ))
                }
            }
            check(maxDelta <= 0.005) { "Reference landmark drift $maxDelta exceeds 0.005" }
            val csvRows = read(batchCsvTarget).decodeToString().lineSequence().filter { it.isNotBlank() }.toList()
            check(csvRows.size == 481 && csvRows.drop(1).all { it.startsWith("\"$batch\",") })
            check(read(portrait).contentEquals(portraitBytes))
            val completeJson = read(jsonTarget)
            val pendingExport = submit("json", recoveryTarget, scan)
            resolver.openOutputStream(recoveryTarget, "wt")!!.use { it.write(completeJson, 0, 30) }
            outputFile(targetContext, pendingExport, "export").writeText(sha(completeJson))
            await(pendingExport)
            check(read(recoveryTarget).contentEquals(completeJson))
            verifyCrowd(portraitBytes)
            val selectedPhoto = SubjectReference(imported, Region(0.2f, 0.2f, 0.75f, 0.75f))
            val selectedPortrait = SubjectReference(portraitImport, Region(0.27f, 0.12f, 0.62f, 0.42f))
            fun workflow(request: WorkflowRequest): Long = ProjectStore(targetContext).use {
                it.queue(project, if (request.flow == Workflow.SCAN) "scan" else "png",
                    request.encode(), request.flow.title, request.references.first().photoId)
            }
            val repair = workflow(WorkflowRequest(Workflow.REPAIR, listOf(selectedPhoto), 0, 70))
            val cosmetic = workflow(WorkflowRequest(Workflow.COSMETIC, listOf(selectedPhoto), 1, 70))
            val collage = workflow(WorkflowRequest(Workflow.COMPOSITE, listOf(selectedPhoto, selectedPortrait), 0, 45))
            val subjectScan = workflow(WorkflowRequest(Workflow.SCAN, listOf(selectedPortrait), 0, 45))
            for (id in listOf(repair, cosmetic, collage, subjectScan)) await(id)
            for (id in listOf(repair, cosmetic)) {
                val derivative = requireNotNull(BitmapFactory.decodeFile(outputFile(targetContext, id, "png").path))
                check(derivative.getPixel(10, 10) == Color.rgb(30, 75, 105))
                check(derivative.getPixel(128, 128) != Color.rgb(30, 75, 105))
                derivative.recycle()
            }
            val collageOutput = requireNotNull(BitmapFactory.decodeFile(outputFile(targetContext, collage, "png").path))
            check(collageOutput.width == 1024 && collageOutput.height == 512)
            collageOutput.recycle()
            val selectionOutput = JSONObject(outputFile(targetContext, subjectScan, "json").readText())
                .getJSONArray("results").getJSONObject(0)
            verifyPhotographicEstimate(selectionOutput)
            check(selectionOutput.getString("coordinateSystem").contains("selected crop"))
            check(selectionOutput.getInt("landmarkCount") == 478)
            check(selectionOutput.getJSONObject("selection").getJSONArray("references")
                .getJSONObject(0).getLong("photoId") == selectedPortrait.photoId)
            ProjectStore(targetContext).use { workspace ->
                check(workspace.completedResults(project, "png", imported).map { it.id }.containsAll(listOf(repair, cosmetic, collage)))
                check(workspace.confirmedScans(project).map { it.id }.contains(subjectScan))
                check(workspace.confirmedScans(project).none { it.id == scan })
            }
            check(read(source).contentEquals(bytes) && read(portrait).contentEquals(portraitBytes))
            ProjectStore(targetContext).use { reopened ->
                check(reopened.task(imported)?.status == "done")
                check(reopened.result(project, "scan", imported)?.id != null)
                check(reopened.latestBatch(project)?.id == batch)
            }
            repeat(12) { attempt ->
                SystemClock.sleep((attempt % 4) * 17L)
                val duplicate = await(submit("import", source))
                check(duplicate.hash == photo.hash && duplicate.detail.contains("Exact SHA-256 match"))
            }
            val manualStroke = MaskBrush(true, 0.16f,
                listOf(CompositePoint(0.5f, 0.35f), CompositePoint(0.5f, 0.65f)))
            val manualLayer = ForegroundStyle(0.5f, 0.5f, manualOnly = true, brushes = listOf(manualStroke))
            val proof = CompositeDesign(layers = listOf(manualLayer), width = 512, height = 512, reviewed = true)
            val automaticLayer = ForegroundStyle(0.5f, 0.5f)
            CompositeRenderer(targetContext, project, 640).use { engine ->
                val automatic = engine.cutout(selectedPortrait, automaticLayer)
                try {
                    val all = IntArray(automatic.width * automatic.height)
                    automatic.getPixels(all, 0, automatic.width, 0, 0, automatic.width, automatic.height)
                    check(all.any { Color.alpha(it) == 0 } && all.any { Color.alpha(it) >= 240 })
                } finally { automatic.recycle() }
                for (mode in BackgroundMode.entries) {
                    val chosen = proof.copy(mode = mode, solid = Color.rgb(112, 75, 25),
                        backgroundPhoto = if (mode == BackgroundMode.CUSTOM) portraitImport else null)
                    val background = engine.render(listOf(selectedPhoto), chosen)
                    try {
                        check(background.width == 512 && background.height == 512)
                        val corner = background.getPixel(0, 0)
                        when (mode) {
                            BackgroundMode.GREEN -> check(corner == Color.GREEN)
                            BackgroundMode.TRANSPARENT -> check(Color.alpha(corner) == 0)
                            BackgroundMode.SOLID -> check(corner == Color.rgb(112, 75, 25))
                            BackgroundMode.ORIGINAL -> check(corner == Color.rgb(30, 75, 105))
                            BackgroundMode.CUSTOM -> check(Color.alpha(corner) == 255)
                        }
                    } finally { background.recycle() }
                }
                val eraser = MaskBrush(false, 0.12f, listOf(CompositePoint(0.5f, 0.5f)))
                val corrected = engine.cutout(selectedPhoto, manualLayer.copy(brushes = listOf(manualStroke, eraser)))
                try { check(Color.alpha(corrected.getPixel(corrected.width / 2, corrected.height / 2)) == 0) }
                finally { corrected.recycle() }
            }
            verifyBodyOffsetPixels()
            verifyOverlappingIsolation(imported)
            val geometry = BodyOffset(Region(0.15f, 0.30f, 0.85f, 0.78f), 22, -11)
            val offsetDesign = proof.copy(mode = BackgroundMode.TRANSPARENT,
                layers = listOf(manualLayer.copy(bodyOffsets = listOf(geometry))))
            val isolatedTask = workflow(WorkflowRequest(Workflow.COMPOSITE, listOf(selectedPhoto), 0, 50,
                composite = offsetDesign))
            await(isolatedTask)
            val alphaFile = outputFile(targetContext, isolatedTask, "mask-0.png")
            check(alphaFile.isFile && alphaFile.length() > 0)
            val ageTasks = (-40..40 step 40).map { years ->
                workflow(WorkflowRequest(Workflow.COSMETIC, listOf(selectedPortrait), 0, 100,
                    age = AgeDesign(years, 100, AgeScope.FACE_AND_VISIBLE_BODY))).also { await(it) }
            }
            val faceOnlyAge = workflow(WorkflowRequest(Workflow.COSMETIC, listOf(selectedPortrait), 0, 100,
                age = AgeDesign(-15, 70, AgeScope.FACE))).also { await(it) }
            val sourceBitmap = BitmapFactory.decodeByteArray(portraitBytes, 0, portraitBytes.size)
            try {
                val zero = BitmapFactory.decodeFile(outputFile(targetContext, ageTasks[1], "png").path)
                try { check(sourceBitmap.sameAs(zero)) } finally { zero.recycle() }
                for (ageTask in listOf(ageTasks.first(), ageTasks.last(), faceOnlyAge)) {
                    val aged = BitmapFactory.decodeFile(outputFile(targetContext, ageTask, "png").path)
                    try {
                        check(aged.width == sourceBitmap.width && aged.height == sourceBitmap.height)
                        check(!aged.sameAs(sourceBitmap))
                        check(aged.getPixel(5, 5) == sourceBitmap.getPixel(5, 5))
                    } finally { aged.recycle() }
                }
            } finally { sourceBitmap.recycle() }
            check(runCatching { AgeDesign(41, 50, AgeScope.FACE) }.isFailure)
            val backupTarget = doc("ant_subject.zip", "application/zip")
            val brokenTarget = doc("ant_truncated_subject.zip", "application/zip")
            val independent = ProjectStore(targetContext).use { it.addProject("Separate subject ${System.nanoTime()}") }
            ProjectStore(targetContext).use { subjects ->
                subjects.renameProject(project, "Renamed $subjectName")
                check(subjects.projects().first { it.id == project }.name == "Renamed $subjectName")
                check(subjects.photos(independent).isEmpty())
                check(runCatching { subjects.queue(independent, "scan", "", "Invalid reference", imported) }.isFailure)
            }
            val meshBytes = "v 0 0 0\nv 1 0 0\nv 0 1 0\nf 1 2 3\n".toByteArray()
            val meshUri = doc("surface.obj", "application/octet-stream", meshBytes)
            val meshFiles = MeshFiles(targetContext)
            val mesh = meshFiles.import(project, meshUri)
            check(mesh.sha256 == sha(meshBytes) && meshFiles.preview(project, mesh).faces == 1)
            check(meshFiles.import(project, meshUri) == mesh && read(meshUri).contentEquals(meshBytes))
            val renamedMeshUri = doc("renamed_surface.obj", "application/octet-stream", meshBytes)
            val renamedImport = meshFiles.import(project, renamedMeshUri)
            check(renamedImport == mesh && meshFiles.preview(project, renamedImport).vertices == 3)
            check(read(renamedMeshUri).contentEquals(meshBytes))
            check(runCatching { meshFiles.preview(independent, mesh) }.isFailure)
            val invalidMesh = doc("invalid.obj", "application/octet-stream", meshBytes + "f 1 2 99\n".toByteArray())
            check(runCatching { meshFiles.import(project, invalidMesh) }.isFailure)
            val capture = java.io.File(ScanCaptures.directory(targetContext, project),
                "FRONT-${java.util.UUID.randomUUID()}.jpg")
            check(capture.parentFile!!.mkdirs())
            capture.writeBytes(portraitBytes)
            val cameraUri = ScanCaptures.uri(targetContext, capture)
            check(runCatching { ScanCaptures.sourceFile(targetContext, independent, cameraUri) }.isFailure)
            check(read(cameraUri).contentEquals(portraitBytes))
            val cameraTask = ProjectStore(targetContext).use { store ->
                val id = store.keepCapture(project, cameraUri.toString(), "Scan photo · Straight ahead")
                check(id == store.keepCapture(project, cameraUri.toString(), "Scan photo · Straight ahead"))
                id
            }
            check(await(cameraTask).hash == sha(portraitBytes))
            val captureCleanupDeadline = SystemClock.elapsedRealtime() + 5_000
            while (capture.exists() && SystemClock.elapsedRealtime() < captureCleanupDeadline) SystemClock.sleep(20)
            check(!capture.exists())
            val guidedCamera = verifyGuidedCamera(project, portraitBytes)
            check(await(guidedCamera).hash == sha(portraitBytes))
            ProjectStore(targetContext).use { store ->
                check(store.meshes(project) == listOf(mesh) && store.meshes(independent).isEmpty())
                SQLiteDatabase.create(null).use { legacy ->
                    legacy.execSQL("CREATE TABLE project(id INTEGER PRIMARY KEY, name TEXT)")
                    legacy.execSQL("INSERT INTO project VALUES (8, 'Legacy subject')")
                    store.onUpgrade(legacy, 1, 4)
                    legacy.rawQuery("SELECT name FROM project WHERE id=8", null).use { rows ->
                        check(rows.moveToFirst() && rows.getString(0) == "Legacy subject")
                    }
                    for (table in listOf("metric_evidence", "raw_mesh", "mesh_distance")) {
                        legacy.rawQuery("SELECT count(*) FROM $table", null).use { rows ->
                            check(rows.moveToFirst() && rows.getInt(0) == 0)
                        }
                    }
                }
                SQLiteDatabase.create(null).use { legacy ->
                    legacy.execSQL("CREATE TABLE project(id INTEGER PRIMARY KEY, name TEXT)")
                    legacy.execSQL("CREATE TABLE metric_evidence(marker TEXT)")
                    legacy.execSQL("INSERT INTO metric_evidence VALUES ('keep me')")
                    store.onUpgrade(legacy, 2, 4)
                    legacy.rawQuery("SELECT marker FROM metric_evidence", null).use { rows ->
                        check(rows.moveToFirst() && rows.getString(0) == "keep me")
                    }
                }
            }
            val planBytes = """{
                "schema":"antares-6x-metric-plan-v1","subject_id":"synthetic","frame_id":"physical",
                "protocol_id":"fixture","samples":[{"id":"ipd","target":"interpupillary_distance",
                "kind":"distance","definition":"Synthetic distance"}]
            }""".trimIndent().toByteArray(Charsets.UTF_8)
            val planUri = doc("metric_plan.json", "application/json", planBytes)
            val plan = MetricEvidence.read(targetContext, planUri)
            val candidateText = """{
                "schema":"antares-6x-metric-evidence-v1","role":"candidate","subject_id":"synthetic",
                "frame_id":"physical","plan_sha256":"${plan.sha256}","measurement_space":"calibrated_physical",
                "unit":"mm","registration":"rigid","acquisition_id":"fixture-candidate","calibration_record_id":"fixture",
                "source_capture_ids":["synthetic-candidate-capture"],"uncertainty_method":"Synthetic bound",
                "measurements":{"ipd":{"value":61.3,"uncertainty_mm":0.2}}
            }""".trimIndent()
            val candidate = MetricEvidence.decode(candidateText.toByteArray(Charsets.UTF_8))
            check(runCatching { MetricEvidence.decode(candidateText.replace("\"unit\":\"mm\"", "\"unit\":\"normalized\"")
                .toByteArray(Charsets.UTF_8)) }.isFailure)
            check(runCatching { MetricEvidence.decode(planBytes.decodeToString().replace("\"schema\":",
                "\"subject_id\":\"forged\",\"schema\":").toByteArray(Charsets.UTF_8)) }.isFailure)
            ProjectStore(targetContext).use { store ->
                check(runCatching { store.importMetric(project, candidate) }.isFailure)
                check(store.importMetric(project, plan))
                check(store.importMetric(project, candidate))
                check(!store.importMetric(project, candidate))
                check(runCatching { store.importMetric(independent, candidate) }.isFailure)
                val wrongSubject = MetricEvidence.decode(planBytes.decodeToString().replace("synthetic", "other")
                    .toByteArray(Charsets.UTF_8))
                check(runCatching { store.importMetric(project, wrongSubject) }.isFailure)
                val wrongFrame = MetricEvidence.decode(candidateText.replace("\"frame_id\":\"physical\"",
                    "\"frame_id\":\"somewhere\"").toByteArray(Charsets.UTF_8))
                check(runCatching { store.importMetric(project, wrongFrame) }.isFailure)
                check(store.metricEvidence(project).size == 2 && store.metricEvidence(independent).isEmpty())
            }
            val archive = SubjectArchive(targetContext)
            val legacyTarget = doc("ant_legacy_subject.zip", "application/zip")
            archive.backup(independent, legacyTarget)
            val restoredLegacy = archive.restore(legacyTarget)
            ProjectStore(targetContext).use { store ->
                check(store.metricEvidence(restoredLegacy).isEmpty())
                store.deleteProject(restoredLegacy)
            }
            val priorMeshArchive = doc("ant_mesh_no_distance.zip", "application/zip")
            archive.backup(project, priorMeshArchive)
            val priorMeshSubject = archive.restore(priorMeshArchive)
            val meshPreview = meshFiles.preview(project, mesh)
            val distance = meshPreview.distance(0, 1)
            check(distance.sourceDistance == 1.0)
            ProjectStore(targetContext).use { subjects ->
                check(subjects.meshes(priorMeshSubject) == listOf(mesh))
                check(subjects.meshDistances(priorMeshSubject, mesh).isEmpty())
                subjects.deleteProject(priorMeshSubject)
                meshFiles.deleteSubject(priorMeshSubject)
                subjects.addMeshDistance(project, mesh, distance)
                subjects.addMeshDistance(project, mesh, distance)
                check(subjects.meshDistances(project, mesh) == listOf(distance))
                check(subjects.meshDistances(independent, mesh).isEmpty())
            }
            val distanceJson = distance.json(mesh)
            check(distanceJson.getDouble("distance_source_units") == 1.0)
            check(distanceJson.getString("source_units") == "unknown")
            check(distanceJson.getString("calibration_status") == "unverified")
            check(distanceJson.getString("physical_validation") == "unverified")
            check(distanceJson.isNull("uncertainty_source_units"))
            check(runCatching { MetricEvidence.decode(distanceJson.toString().toByteArray()) }.isFailure)
            val distanceJsonTarget = doc("distance.json", "application/json")
            val distanceCsvTarget = doc("distance.csv", "text/csv")
            val distanceJsonBytes = distanceJson.toString().toByteArray()
            val distanceCsvBytes = distance.csv(mesh).toByteArray()
            saveMeshDistance(targetContext, distanceJsonTarget, distanceJsonBytes)
            saveMeshDistance(targetContext, distanceCsvTarget, distanceCsvBytes)
            check(read(distanceJsonTarget).contentEquals(distanceJsonBytes))
            check(read(distanceCsvTarget).contentEquals(distanceCsvBytes))
            check(runCatching { saveMeshDistance(targetContext, occupied, distanceCsvBytes) }.isFailure)
            archive.backup(project, backupTarget)
            val archiveBytes = read(backupTarget)
            resolver.openOutputStream(brokenTarget, "wt")!!.use { it.write(archiveBytes, 0, archiveBytes.size / 2) }
            ProjectStore(targetContext).use { subjects ->
                val known = subjects.projects()
                check(runCatching { archive.restore(brokenTarget) }.isFailure)
                check(subjects.projects() == known)
            }
            val restored = archive.restore(backupTarget)
            check(restored != project && restored != independent)
            ProjectStore(targetContext).use { subjects ->
                check(subjects.metricEvidence(project) == subjects.metricEvidence(restored))
                check(subjects.meshes(restored) == listOf(mesh))
                check(subjects.meshDistances(restored, mesh) == listOf(distance))
                check(meshFiles.file(restored, mesh).readBytes().contentEquals(meshBytes))
                check(meshFiles.preview(restored, mesh).vertices == 3)
                check(subjects.metricBytes(restored, plan.sha256)?.contentEquals(planBytes) == true)
                check(subjects.metricBytes(restored, candidate.sha256)?.contentEquals(candidate.bytes) == true)
                check(subjects.metricEvidence(independent).isEmpty())
                val oldRows = subjects.snapshot(project)
                val newRows = subjects.snapshot(restored)
                check(oldRows.size == newRows.size && newRows.all { it.projectId == restored })
                check(newRows.map { it.id }.toSet().intersect(oldRows.map { it.id }.toSet()).isEmpty())
                check(subjects.photos(restored).map { it.hash } == subjects.photos(project).map { it.hash })
                val restoredScan = subjects.confirmedScans(restored).single()
                val rawScan = JSONObject(outputFile(targetContext, restoredScan.id, "json").readText())
                val restoredPhoto = rawScan.getJSONArray("results").getJSONObject(0).getLong("imageId")
                check(rawScan.getLong("projectId") == restored)
                check(subjects.task(restoredPhoto)?.projectId == restored)
                val reopenedIsolation = subjects.composites(restored).single()
                check(outputFile(targetContext, reopenedIsolation.id, "mask-0.png").isFile)
                val reopenedDesign = requireNotNull(WorkflowRequest.decode(reopenedIsolation.input).composite)
                check(reopenedDesign.layers.single().bodyOffsets == listOf(geometry))
                val reopenedRef = WorkflowRequest.decode(reopenedIsolation.input).references.single()
                val oldRendered = requireNotNull(BitmapFactory.decodeFile(outputFile(targetContext, isolatedTask, "png").path))
                val newRendered = requireNotNull(BitmapFactory.decodeFile(outputFile(targetContext, reopenedIsolation.id, "png").path))
                try { check(oldRendered.sameAs(newRendered)) }
                finally { oldRendered.recycle(); newRendered.recycle() }
                val reusedDesign = reopenedDesign.copy(mode = BackgroundMode.GREEN,
                    layers = listOf(reopenedDesign.layers.single().copy(reusedMask = reopenedIsolation.id, brushes = emptyList())))
                CompositeRenderer(targetContext, restored, 640).use { editor ->
                    val recolored = editor.render(listOf(reopenedRef), reusedDesign)
                    try { check(recolored.getPixel(0, 0) == Color.GREEN) } finally { recolored.recycle() }
                }
                val pending = subjects.queue(independent, "import", "", "Pending database safety check")
                check(runCatching { subjects.deleteProject(independent) }.isFailure)
                check(subjects.task(pending)?.projectId == independent)
                subjects.fail(pending, "Cancelled")
                subjects.deleteProject(project)
                check(subjects.projects().none { it.id == project })
                check(subjects.meshDistances(project, mesh).isEmpty())
                check(subjects.metricEvidence(project).isEmpty() && subjects.metricEvidence(restored).size == 2)
                check(subjects.photos(restored).isNotEmpty() && subjects.projects().any { it.id == independent })
            }
            check(read(source).contentEquals(bytes) && read(portrait).contentEquals(portraitBytes))
            check(read(planUri).contentEquals(planBytes) && read(meshUri).contentEquals(meshBytes))
            val firstPhoto = doc("antares-first.png", "image/png", bytes)
            verifyFirstPhoto(prefs, firstPhoto, bytes)
            check(read(firstPhoto).contentEquals(bytes))
            val crowdProject = ProjectStore(targetContext).use { it.addProject("Isolate overlapping people") }
            val twoPersonBytes = twoPersonFixture(portraitBytes)
            val crowdSource = doc("isolation-two-person.png", "image/png", twoPersonBytes)
            val crowdId = ProjectStore(targetContext).use {
                it.queue(crowdProject, "import", crowdSource.toString(), "Two-person fixture")
            }
            await(crowdId)
            verifyIsolationTap(crowdProject, crowdId)
            check(read(crowdSource).contentEquals(twoPersonBytes))
            report.putString("stream", "\nPASS: Android 15 import, new SUBJECT first-photo picker result and private staging, malformed isolation, exact match, no-face and 478-point inference, batch JSON/CSV/PNG readback, partial export recovery, occupied destination rejection, reopened queue, and 12 idle handoffs. Five backgrounds, native cutout, mask brushes, mask reuse, overlapping isolation target and bystander checks, two-person isolate button routing, body geometry offsets, and signed age controls passed. Subject creation, rename, isolation, verified backup, truncated restore rollback, remapped restore and pending-delete rejection passed. Metric JSON import, incompatible evidence rejection, legacy migration, scoped persistence and byte-exact backup/restore passed. Native scan intake routing, camera URI import, mesh validation, scoping, source-unit measurement, JSON and CSV readback, and backup passed. Four workflow routes, imported-photo scan preview, cancellation, region-limited edits, immutable two-face and 16-face isolation checks, and two-reference composite passed. Max normalized coordinate drift $maxDelta. Duration ${SystemClock.elapsedRealtime() - checkStarted} ms.\n")
            finish(Activity.RESULT_OK, report)
        } catch (error: Throwable) {
            report.putString("stream", "\nFAIL: ${error.stackTraceToString()}\n")
            finish(Activity.RESULT_CANCELED, report)
        } finally {
            owned.forEach { runCatching { targetContext.contentResolver.delete(it, null, null) } }
        }
    }

    private fun verifyPhotographicEstimate(result: JSONObject) {
        check(result.getString("mappingMode") == "photographic_reconstruction")
        check(result.getString("measurement") == "estimated")
        check(result.getString("calibrationStatus") == "uncalibrated")
        check(result.getString("physicalValidation") == "unverified")
        check(!result.has("physicalUnits"))
    }

    private fun twoPersonFixture(portrait: ByteArray): ByteArray {
        val original = requireNotNull(BitmapFactory.decodeByteArray(portrait, 0, portrait.size))
        val frame = Bitmap.createBitmap(512, 256, Bitmap.Config.ARGB_8888)
        try {
            Canvas(frame).apply {
                drawBitmap(original, null, android.graphics.Rect(0, 0, 256, 256), null)
                drawBitmap(original, null, android.graphics.Rect(256, 0, 512, 256), null)
            }
            return ByteArrayOutputStream().apply { check(frame.compress(Bitmap.CompressFormat.PNG, 100, this)) }.toByteArray()
        } finally {
            original.recycle()
            frame.recycle()
        }
    }

    private fun verifyIsolationTap(project: Long, photo: Long) {
        val page = startActivitySync(Intent(targetContext, WorkflowActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            .putExtra("workflow", Workflow.COMPOSITE.name).putExtra("project", project).putExtra("photo", photo))
        val requests = mutableListOf<WorkflowRequest>()
        val editor = object : ActivityMonitor() {
            override fun onStartActivity(intent: Intent): ActivityResult? {
                if (intent.component?.className != CompositeEditorActivity::class.java.name) return null
                check(intent.getBooleanExtra("isolate", false))
                requests.add(WorkflowRequest.decode(requireNotNull(intent.getStringExtra("request"))))
                return ActivityResult(Activity.RESULT_CANCELED, Intent())
            }
        }
        addMonitor(editor)
        try {
            val deadline = SystemClock.elapsedRealtime() + 35_000
            var loaded = false
            do {
                runOnMainSync {
                    val content = page.findViewById<View>(android.R.id.content)
                    loaded = view(content, "Tap the face of the person you want to keep.\nConfirmed references: 0 of 4 maximum.") != null
                }
                if (!loaded) SystemClock.sleep(100)
            } while (!loaded && SystemClock.elapsedRealtime() < deadline)
            check(loaded) { "Two-person image did not reach subject selection" }
            runOnMainSync {
                val content = page.findViewById<View>(android.R.id.content)
                val preview = requireNotNull(view(content, "Photo with numbered subject outlines. Use the buttons below for selection."))
                val rendered = Bitmap.createBitmap(preview.width, preview.height, Bitmap.Config.ARGB_8888)
                try { preview.draw(Canvas(rendered)) } finally { rendered.recycle() }
                val fit = minOf(preview.width / 512f, preview.height / 256f)
                val photoWidth = 512f * fit
                val photoHeight = 256f * fit
                val isolate = view(content, "Isolate Subject") as Button
                for (x in listOf(0.22f, 0.72f)) {
                    val pressX = (preview.width - photoWidth) / 2 + x * photoWidth
                    val pressY = (preview.height - photoHeight) / 2 + 0.25f * photoHeight
                    val time = SystemClock.uptimeMillis()
                    for (action in listOf(android.view.MotionEvent.ACTION_DOWN, android.view.MotionEvent.ACTION_UP)) {
                        val event = android.view.MotionEvent.obtain(time, time, action, pressX, pressY, 0)
                        try { check(preview.dispatchTouchEvent(event)) } finally { event.recycle() }
                    }
                    check(isolate.performClick())
                }
            }
            check(requests.size == 2) { "Both selected people should open an isolation preview" }
            val anchors = requests.map { request ->
                val reference = request.references.single()
                check(reference.photoId == photo)
                val target = requireNotNull(reference.target)
                reference.region.left + (reference.region.right - reference.region.left) * target.x
            }
            check(anchors.first() < 0.5f && anchors.last() > 0.5f)
        } finally {
            removeMonitor(editor)
            runOnMainSync { page.finish() }
            waitForIdleSync()
        }
    }

    private fun verifyOverlappingIsolation(photo: Long) {
        val left = Region(0.20f, 0.16f, 0.40f, 0.36f)
        val right = Region(0.46f, 0.16f, 0.66f, 0.36f)
        val leftBody = Region(0.05f, 0.1f, 0.60f, 0.94f)
        val rightBody = Region(0.36f, 0.1f, 0.95f, 0.94f)
        val broadSelection = Region(0.05f, 0.11f, 0.91f, 0.92f)
        val faces = listOf(left, right)
        val bodies = listOf(leftBody, rightBody)
        check(!isolatedRegion(broadSelection, bodies))
        val reference = cutoutReference(photo, broadSelection, left, faces, bodies)
        val automatic = cutoutReference(photo, left, left, faces, bodies)
        check(automatic.region == leftBody && automatic.bystanders.size == 1)
        val other = cutoutReference(photo, broadSelection, right, faces, bodies)
        check(reference.region == broadSelection && reference.target != other.target)
        check(reference.bystanders == listOf(other.target) && other.bystanders == listOf(reference.target))
        val design = CompositeDesign(layers = listOf(ForegroundStyle(0.5f, 0.5f, seed = requireNotNull(reference.target))))
        val work = WorkflowRequest(Workflow.COMPOSITE, listOf(reference), 0, 50, composite = design)
        check(WorkflowRequest.decode(work.encode()) == work)
        val layer = Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888)
        try {
            val selected = requireNotNull(reference.target)
            val excluded = reference.bystanders.single()
            fun opaque(point: CompositePoint) = layer.setPixel((point.x * 128).toInt(), (point.y * 128).toInt(), Color.WHITE)
            check(cutoutIssue(reference, layer)?.contains("missed") == true)
            opaque(selected)
            check(cutoutIssue(reference, layer) == null)
            opaque(excluded)
            check(cutoutIssue(reference, layer)?.contains("another face") == true)
            check(cutoutIssue(other, layer)?.contains("another face") == true)
        } finally { layer.recycle() }
    }

    private fun verifyBodyOffsetPixels() {
        val layer = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888)
        val edited = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888)
        val paint = android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG)
        val offset = BodyOffset(Region(0.125f, 0.125f, 0.875f, 0.875f), 22, -11)
        try {
            Canvas(layer).apply {
                drawRect(96f, 96f, 160f, 160f, paint.apply { color = Color.CYAN })
                drawRect(10f, 10f, 24f, 24f, paint.apply { color = 0x88E14090.toInt() })
            }
            val sourceBefore = requireNotNull(layer.copy(Bitmap.Config.ARGB_8888, false))
            try {
                drawBodyOffsets(Canvas(edited), layer, android.graphics.RectF(0f, 0f, 256f, 256f),
                    paint.apply { color = Color.WHITE }, listOf(offset))
                check(edited.getPixel(92, 128) == Color.CYAN) { "Positive width offset did not expand the region" }
                check(Color.alpha(edited.getPixel(128, 96)) == 0) { "Negative height offset did not shorten the region" }
                for (y in 0 until 256) for (x in 0 until 256) {
                    if (x !in 32 until 224 || y !in 32 until 224) check(edited.getPixel(x, y) == layer.getPixel(x, y))
                }
                check(layer.sameAs(sourceBefore))
            } finally { sourceBefore.recycle() }
        } finally {
            edited.recycle()
            layer.recycle()
        }
    }

    private fun verifyFirstPhoto(prefs: SharedPreferences, source: Uri, bytes: ByteArray) {
        val newSubject = "First photo ${System.nanoTime()}"
        val subject = ProjectStore(targetContext).use { store ->
            val id = store.addProject(newSubject)
            check(store.photos(id).isEmpty())
            id
        }
        check(prefs.edit().putLong("project", subject).remove("photo").commit())
        val main = startActivitySync(Intent(targetContext, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        waitForIdleSync()
        var opened = false
        val picker = object : ActivityMonitor() {
            override fun onStartActivity(intent: Intent): ActivityResult? {
                if (intent.action == Intent.ACTION_OPEN_DOCUMENT) {
                    check(intent.type == "image/*" && Intent.CATEGORY_OPENABLE in intent.categories.orEmpty())
                    check(intent.getBooleanExtra(Intent.EXTRA_ALLOW_MULTIPLE, false))
                    opened = true
                    return ActivityResult(Activity.RESULT_OK, Intent().setData(source)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
                }
                return null
            }
        }
        addMonitor(picker)
        try {
            runOnMainSync {
                val content = main.findViewById<View>(android.R.id.content)
                check(view(content, "SUBJECT · $newSubject  ▾") is Button)
                val add = requireNotNull(view(content, "Add photos") as? Button)
                check(add.isShown && add.performClick())
            }
        } finally { removeMonitor(picker) }
        check(opened) { "Add photos did not request Android Files" }
        val filename = documentName(targetContext, source)
        val deadline = SystemClock.elapsedRealtime() + 18_000
        var imported: ProjectStore.Task? = null
        ProjectStore(targetContext).use { db ->
            do {
                imported = db.photos(subject).singleOrNull()
                if (imported == null) SystemClock.sleep(100)
            } while (imported == null && SystemClock.elapsedRealtime() < deadline)
            val photo = requireNotNull(imported) { "First photo import did not finish: ${db.recent(subject)}" }
            check(photo.label == filename && photo.bytes == bytes.size.toLong())
            check(Uri.parse(photo.input).authority == "${targetContext.packageName}.scan-capture")
            check(originalFile(targetContext, requireNotNull(photo.hash)).readBytes().contentEquals(bytes))
            check(db.projects().filter { it.id != subject }.all { db.photos(it.id).none { p -> p.id == photo.id } })
        }
        runOnMainSync { main.finish() }
        waitForIdleSync()
    }

    private fun verifyWorkflowRoutes(main: Activity, subjectName: String) {
        for (workflow in Workflow.entries) {
            val monitor = addMonitor(WorkflowActivity::class.java.name, null, false)
            runOnMainSync {
                requireNotNull(view(main.findViewById(android.R.id.content), workflow.title) as? Button).performClick()
            }
            val screen = requireNotNull(waitForMonitorWithTimeout(monitor, 10000)) {
                "No dedicated screen for ${workflow.title}"
            }
            runOnMainSync {
                val contents = screen.findViewById<View>(android.R.id.content)
                check(view(contents, workflow.title) is TextView)
                check(view(contents, "SUBJECT · $subjectName") is TextView)
                if (workflow in listOf(Workflow.REPAIR, Workflow.COMPOSITE)) {
                    val isolate = view(contents, "Isolate Subject")
                    check(isolate is Button && isolate.parent === contents.let { (it as ViewGroup).getChildAt(0) })
                }
                val action = if (workflow == Workflow.COMPOSITE) "Confirm and add reference" else "Confirm subject and start"
                check(view(contents, action)?.isEnabled == false)
                requireNotNull(view(contents, "Cancel workflow") as? Button).performClick()
            }
            waitForIdleSync()
            removeMonitor(monitor)
        }
    }

    private fun verifyGuidedCamera(project: Long, picture: ByteArray): Long {
        val acquisition = startActivitySync(Intent(targetContext, ScanAcquisitionActivity::class.java)
            .putExtra("project", project).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        val captures = mutableListOf<Uri>()
        val simulatedCamera = object : ActivityMonitor() {
            override fun onStartActivity(intent: Intent): ActivityResult? {
                if (intent.action != MediaStore.ACTION_IMAGE_CAPTURE) return null
                val uri = requireNotNull(intent.getParcelableExtra(MediaStore.EXTRA_OUTPUT, Uri::class.java))
                check(intent.clipData?.getItemAt(0)?.uri == uri)
                val grants = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                check(intent.flags and grants == grants)
                captures.add(uri)
                targetContext.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(picture) }
                return ActivityResult(if (captures.size == 1) Activity.RESULT_CANCELED else Activity.RESULT_OK, Intent())
            }
        }
        addMonitor(simulatedCamera)
        try {
            fun click(label: String) = runOnMainSync {
                requireNotNull(view(acquisition.findViewById(android.R.id.content), label) as? Button).performClick()
            }
            click("Take scan photographs")
            click(ScanAngle.FRONT.label)
            waitForIdleSync()
            check(captures.size == 1)
            check(runCatching { targetContext.contentResolver.openInputStream(captures[0])?.close() }.isFailure)
            runOnMainSync {
                (view(acquisition.findViewById(android.R.id.content), "Take scan photographs") as? Button)?.performClick()
            }
            click(ScanAngle.LEFT.label)
            val keepLabel = "Keep photograph for this SUBJECT"
            val deadline = SystemClock.elapsedRealtime() + 30_000
            var reviewed = false
            while (!reviewed && SystemClock.elapsedRealtime() < deadline) {
                runOnMainSync {
                    val keep = view(acquisition.findViewById(android.R.id.content), keepLabel) as? Button
                    if (keep != null) {
                        check(keep.performClick())
                        reviewed = true
                    }
                }
                if (!reviewed) SystemClock.sleep(40)
            }
            check(reviewed && captures.size == 2) { "The camera photograph did not reach review" }
            return ProjectStore(targetContext).use {
                requireNotNull(it.captureTask(project, captures[1].toString())).also { job ->
                    check(job.label == "Scan photo · ${ScanAngle.LEFT.label}")
                }.id
            }
        } finally {
            removeMonitor(simulatedCamera)
            runOnMainSync { acquisition.finish() }
            waitForIdleSync()
        }
    }

    private fun verifyScanIntakeRoute(main: Activity, subject: String) {
        val mappingMonitor = addMonitor(WorkflowActivity::class.java.name, null, false)
        runOnMainSync {
            requireNotNull(view(main.findViewById(android.R.id.content), Workflow.SCAN.title) as? Button).performClick()
        }
        val mapping = requireNotNull(waitForMonitorWithTimeout(mappingMonitor, 10000))
        val intakeMonitor = addMonitor(ScanAcquisitionActivity::class.java.name, null, false)
        runOnMainSync {
            requireNotNull(view(mapping.findViewById(android.R.id.content),
                "Take scan photos or import a 3D mesh") as? Button).performClick()
        }
        val intake = requireNotNull(waitForMonitorWithTimeout(intakeMonitor, 10000))
        runOnMainSync {
            val contents = intake.findViewById<View>(android.R.id.content)
            check(view(contents, "SUBJECT · $subject") is TextView)
            check(view(contents, "Import 3D mesh (OBJ or PLY)") is Button)
            requireNotNull(view(contents, "Take scan photographs") as? Button).performClick()
            for (angle in ScanAngle.entries) check(view(contents, angle.label) is Button)
            intake.finish()
            mapping.finish()
        }
        waitForIdleSync()
        removeMonitor(intakeMonitor)
        removeMonitor(mappingMonitor)
    }

    private fun verifyImportedScanPreview(project: Long, photo: Long) {
        val mapping = startActivitySync(Intent(targetContext, WorkflowActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            .putExtra("workflow", Workflow.SCAN.name).putExtra("project", project).putExtra("photo", photo))
        try {
            val deadline = SystemClock.elapsedRealtime() + 35_000
            var displayed = false
            while (!displayed && SystemClock.elapsedRealtime() < deadline) {
                runOnMainSync {
                    val content = mapping.findViewById<View>(android.R.id.content)
                    val notices = view(content, "1 candidate outlines. Tap an outline or draw a region.")
                    val photoView = view(content, "Photo with numbered subject outlines. Use the buttons below for selection.")
                    if (notices != null && photoView != null && photoView.width > 0 && photoView.height > 0) {
                        val rendered = Bitmap.createBitmap(photoView.width, photoView.height, Bitmap.Config.ARGB_8888)
                        try {
                            photoView.draw(Canvas(rendered))
                            displayed = rendered.getPixel(rendered.width / 2, rendered.height / 2) != Color.rgb(26, 30, 36)
                        } finally { rendered.recycle() }
                    }
                }
                if (!displayed) SystemClock.sleep(100)
            }
            check(displayed) { "Imported portrait never rendered with its detected outline" }
        } finally {
            runOnMainSync { mapping.finish() }
            waitForIdleSync()
        }
    }

    private fun view(parent: View, label: String): View? {
        if ((parent is TextView && parent.text.toString() == label) ||
            parent.contentDescription?.toString() == label) return parent
        if (parent is ViewGroup) for (index in 0 until parent.childCount) {
            view(parent.getChildAt(index), label)?.let { return it }
        }
        return null
    }

    private fun verifyCrowd(portrait: ByteArray) {
        val original = requireNotNull(BitmapFactory.decodeByteArray(portrait, 0, portrait.size))
        val tile = 256
        try {
            for ((columns, rows) in listOf(2 to 1, 4 to 4)) {
                val frame = Bitmap.createBitmap(columns * tile, rows * tile, Bitmap.Config.ARGB_8888)
                try {
                    val canvas = Canvas(frame)
                    repeat(columns * rows) { index ->
                        val left = (index % columns) * tile
                        val top = (index / columns) * tile
                        canvas.drawBitmap(original, null, android.graphics.Rect(left, top, left + tile, top + tile), null)
                    }
                    val immutable = checkNotNull(frame.copy(Bitmap.Config.ARGB_8888, false))
                    val candidates = try {
                        val priorPixel = immutable.getPixel(0, 0)
                        detectSubjects(targetContext, immutable).also {
                            check(!immutable.isRecycled && immutable.getPixel(0, 0) == priorPixel) {
                                "Face detection invalidated the imported photo"
                            }
                        }
                    } finally { immutable.recycle() }
                    check(candidates.size >= columns * rows) {
                        "Expected ${columns * rows} crowd proposals, found ${candidates.size}"
                    }
                    check(!isolatedRegion(Region(0f, 0f, 1f, 1f), candidates))
                    check(candidates.any { isolatedRegion(it, candidates) })
                } finally { frame.recycle() }
            }
        } finally { original.recycle() }
    }
}
