package com.antares.prototype

import android.content.Context
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

internal val subjectArchiveLock = ReentrantLock()

internal class SubjectArchive(private val context: Context) {
    private val resolver get() = context.contentResolver

    fun backup(project: Long, destination: Uri) = temporary { directory ->
        val archive = File(directory, "backup.zip")
        ProjectStore(context).use { db ->
            val subject = db.projects().firstOrNull { it.id == project } ?: error("Subject no longer exists")
            val rows = db.snapshot(project)
            val files = linkedMapOf<String, File>()
            for (row in rows.filter { it.status == "done" }) {
                when (row.kind) {
                    "import" -> {
                        val hash = requireNotNull(row.hash)
                        files["original-$hash"] = originalFile(context, hash)
                    }
                    "scan", "batch" -> files["result-${row.id}.json"] = outputFile(context, row.id, "json")
                    "png" -> {
                        files["result-${row.id}.png"] = outputFile(context, row.id, "png")
                        val design = row.input.takeIf { it.isNotEmpty() }?.let(WorkflowRequest::decode)?.composite
                        design?.layers?.indices?.forEach { index ->
                            files["mask-${row.id}-$index.png"] = outputFile(context, row.id, "mask-$index.png")
                        }
                    }
                }
            }
            val metric = db.metricEvidence(project)
            for (packet in metric) {
                val name = "metric-${packet.kind}-${packet.sha256}.json"
                val file = File(directory, name)
                file.writeBytes(requireNotNull(db.metricBytes(project, packet.sha256)))
                files[name] = file
            }
            val meshes = db.meshes(project)
            for (mesh in meshes) files[meshName(mesh)] = MeshFiles(context).file(project, mesh)
            val distances = meshes.associateWith { db.meshDistances(project, it) }
            val version = when {
                distances.values.any { it.isNotEmpty() } -> 4
                meshes.isNotEmpty() -> 3
                metric.isNotEmpty() -> 2
                else -> 1
            }
            val manifest = JSONObject().put("format", "antares-subject").put("version", version)
            if (version >= 3) manifest.put("meshes", JSONArray(meshes.map { mesh ->
                JSONObject().put("sha256", mesh.sha256).put("format", mesh.format.name).put("label", mesh.label).apply {
                    if (version >= 4) put("distances", JSONArray(distances.getValue(mesh).map { distance ->
                        JSONArray(listOf(distance.firstIndex, distance.secondIndex))
                    }))
                }
            }))
            manifest
                .put("subject", subject.name).put("tasks", JSONArray(rows.map { encode(it) }))
                .put("files", JSONObject().apply {
                    files.forEach { (name, file) ->
                        check(file.isFile) { "Missing subject file $name" }
                        val checksum = file.inputStream().use(::archiveDigest)
                        if (name.startsWith("original-")) check(checksum == name.substringAfter("original-")) {
                            "An original failed verification"
                        }
                        if (name.startsWith("metric-")) check(name.endsWith("-$checksum.json")) {
                            "Metric evidence failed verification"
                        }
                        if (name.startsWith("mesh-")) check(name.substringAfter("mesh-").substringBefore('.') == checksum) {
                            "A mesh failed verification"
                        }
                        put(name, checksum)
                    }
                })
            ZipOutputStream(archive.outputStream().buffered()).use { zip ->
                zip.putNextEntry(ZipEntry("manifest.json"))
                zip.write(manifest.toString().toByteArray(Charsets.UTF_8))
                zip.closeEntry()
                for ((name, file) in files) {
                    zip.putNextEntry(ZipEntry(name))
                    file.inputStream().use { it.copyTo(zip) }
                    zip.closeEntry()
                }
            }
        }
        require(destination.scheme == "content") { "Choose a destination through Android Files" }
        check(resolver.openInputStream(destination)?.use { it.read() } == -1) {
            "Choose a new empty backup file"
        }
        resolver.openOutputStream(destination, "wt")?.use { output ->
            archive.inputStream().use { it.copyTo(output) }
        } ?: error("Could not write the backup")
        val expected = archive.inputStream().use(::archiveDigest)
        val actual = resolver.openInputStream(destination)?.use(::archiveDigest)
        check(actual == expected) { "Backup failed readback verification" }
        documentName(context, destination)
    }

    fun restore(source: Uri): Long = temporary { directory ->
        require(source.scheme == "content") { "Choose an ANTARES backup through Android Files" }
        val manifest = resolver.openInputStream(source)?.use { input ->
            ZipInputStream(input.buffered()).use { zip ->
                check(zip.nextEntry?.name == "manifest.json") { "Choose an ANTARES subject backup" }
                val first = ByteArrayOutputStream()
                copyBounded(zip, first, 32L * 1024 * 1024)
                val record = JSONObject(first.toString(Charsets.UTF_8.name()))
                val version = record.getInt("version")
                check(record.getString("format") == "antares-subject" && version in 1..4)
                val files = record.getJSONObject("files")
                val permitted = files.keys().asSequence().toSet()
                require(permitted.size <= 100_000 &&
                    permitted.all { FILE_NAME.matches(it) || (version >= 2 && METRIC_FILE.matches(it)) ||
                        (version >= 3 && MESH_FILE.matches(it)) }) {
                    "Invalid backup entries"
                }
                val seen = mutableSetOf<String>()
                var budget = 2L * 1024 * 1024 * 1024
                while (true) {
                    val entry = zip.nextEntry ?: break
                    check(entry.name in permitted && seen.add(entry.name) && !entry.isDirectory) { "Unexpected backup entry" }
                    val staged = File(directory, entry.name)
                    val entryLimit = when {
                        METRIC_FILE.matches(entry.name) -> MetricEvidence.MAX_BYTES.toLong()
                        MESH_FILE.matches(entry.name) -> RawMesh.MAX_BYTES
                        else -> 160L * 1024 * 1024
                    }
                    budget -= staged.outputStream().use { copyBounded(zip, it, minOf(budget, entryLimit)) }
                    val hash = staged.inputStream().use(::archiveDigest)
                    check(hash == files.getString(entry.name)) { "Backup data failed checksum verification" }
                    if (entry.name.startsWith("original-")) check(entry.name == "original-$hash")
                }
                check(seen == permitted) { "The backup is incomplete" }
                record
            }
        } ?: error("Could not read the backup")
        install(manifest, directory)
    }

    private fun install(manifest: JSONObject, directory: File): Long {
        val rows = manifest.getJSONArray("tasks")
        require(rows.length() <= 100_000)
        val records = List(rows.length()) { decode(rows.getJSONObject(it)) }
        require(records.map { it.id }.distinct().size == records.size)
        require(records.all { it.status in setOf("done", "failed") && it.kind in KINDS })
        val version = manifest.getInt("version")
        val meshRows = if (version >= 3) manifest.getJSONArray("meshes") else JSONArray()
        require(meshRows.length() <= 100_000)
        val meshes = List(meshRows.length()) { index ->
            val mesh = meshRows.getJSONObject(index)
            ProjectStore.Mesh(mesh.getString("sha256"), MeshFormat.valueOf(mesh.getString("format")), mesh.getString("label"))
        }
        val meshNames = meshes.map(::meshName)
        val archivedMeshes = manifest.getJSONObject("files").keys().asSequence().filter { MESH_FILE.matches(it) }.toSet()
        require(meshNames.toSet() == archivedMeshes && meshNames.size == archivedMeshes.size) {
            "Mesh records do not match backup entries"
        }
        val subject = manifest.getString("subject").trim()
        require(subject.length in 1..80)
        val remapped = mutableMapOf<Long, Long>()
        val createdOutputs = mutableListOf<File>()
        ProjectStore(context).use { store ->
            val database = store.writableDatabase
            database.beginTransactionNonExclusive()
            var restoredProject = 0L
            try {
                val names = store.projects().map { it.name }.toSet()
                val candidateName = if (subject !in names) subject else generateSequence(1) { it + 1 }
                    .map { "${subject.take(56)} (restored $it)" }.first { it !in names }
                val id = store.addProject(candidateName)
                restoredProject = id
                for (row in records.sortedBy { it.id }) {
                    val parent = row.parent?.let { remapped.getValue(it) }
                    val archivedInput = when {
                        row.kind == "batch" -> row.input.split(',').joinToString(",") { remapped.getValue(it.toLong()).toString() }
                        row.kind in setOf("png", "scan") && row.input.isNotEmpty() -> {
                            val request = WorkflowRequest.decode(row.input)
                            val design = request.composite?.let { value ->
                                value.copy(backgroundPhoto = value.backgroundPhoto?.let(remapped::getValue),
                                    layers = value.layers.map { style -> style.copy(reusedMask = style.reusedMask?.let(remapped::getValue)) })
                            }
                            request.copy(references = request.references.map { it.copy(photoId = remapped.getValue(it.photoId)) },
                                composite = design).encode()
                        }
                        else -> ""
                    }
                    val newId = store.restoreTask(id, row, archivedInput, parent)
                    remapped[row.id] = newId
                    if (row.status != "done") continue
                    when (row.kind) {
                        "import" -> {
                            val hash = requireNotNull(row.hash)
                            val backup = File(directory, "original-$hash")
                            check(backup.isFile) { "An original is missing from the backup" }
                            val original = originalFile(context, hash)
                            if (original.isFile) check(original.inputStream().use(::archiveDigest) == hash)
                            else {
                                val temporary = File(original.parentFile, ".${UUID.randomUUID()}.restore")
                                try {
                                    temporary.outputStream().use { output ->
                                        backup.inputStream().use { it.copyTo(output) }
                                        output.fd.sync()
                                    }
                                    if (!original.exists()) check(temporary.renameTo(original))
                                } finally { temporary.delete() }
                            }
                        }
                        "scan", "batch", "png" -> {
                            val ext = if (row.kind == "png") "png" else "json"
                            val backup = File(directory, "result-${row.id}.$ext")
                            check(backup.isFile) { "A result is missing from the backup" }
                            val target = outputFile(context, newId, ext)
                            createdOutputs += target
                            if (ext == "png") {
                                atomic(target) { stream -> backup.inputStream().use { it.copyTo(stream) } }
                                val design = archivedInput.takeIf { it.isNotEmpty() }?.let(WorkflowRequest::decode)?.composite
                                design?.layers?.indices?.forEach { index ->
                                    val staged = File(directory, "mask-${row.id}-$index.png")
                                    check(staged.isFile) { "A saved isolation mask is missing" }
                                    val mask = outputFile(context, newId, "mask-$index.png")
                                    createdOutputs += mask
                                    atomic(mask) { stream -> staged.inputStream().use { it.copyTo(stream) } }
                                }
                            } else {
                                val document = JSONObject(backup.readText()).put("projectId", id).put("batchId", newId)
                                val results = document.getJSONArray("results")
                                repeat(results.length()) {
                                    val record = results.getJSONObject(it)
                                    val imageId = remapped.getValue(record.getLong("imageId"))
                                    record.put("imageId", imageId).put("alias", exportName("IMG", imageId, "IMG").substringBefore('.'))
                                    val selection = record.optJSONObject("selection")
                                    if (selection != null) {
                                        val refs = selection.getJSONArray("references")
                                        repeat(refs.length()) { index ->
                                            val reference = refs.getJSONObject(index)
                                            reference.put("photoId", remapped.getValue(reference.getLong("photoId")))
                                        }
                                    }
                                }
                                atomic(target) { it.write(document.toString().toByteArray(Charsets.UTF_8)) }
                            }
                        }
                    }
                }
                val metric = manifest.getJSONObject("files").keys().asSequence()
                    .filter { METRIC_FILE.matches(it) }.sortedBy { !it.startsWith("metric-plan-") }
                for (name in metric) {
                    val evidence = MetricEvidence.decode(File(directory, name).readBytes())
                    check(name == "metric-${evidence.kind}-${evidence.sha256}.json") { "Metric backup entry identity mismatch" }
                    check(store.importMetric(id, evidence))
                }
                val meshFiles = MeshFiles(context)
                for ((index, mesh) in meshes.withIndex()) {
                    val distances = if (version >= 4) meshRows.getJSONObject(index).getJSONArray("distances") else JSONArray()
                    require(distances.length() <= 100_000) { "Too many mesh distances in the backup" }
                    val pairs = List(distances.length()) {
                        val pair = distances.getJSONArray(it)
                        require(pair.length() == 2) { "Invalid mesh distance in the backup" }
                        val first = pair.get(0) as? Int ?: error("Invalid first vertex in the backup")
                        val second = pair.get(1) as? Int ?: error("Invalid second vertex in the backup")
                        require(first >= 0 && second >= 0 && first != second) { "Invalid vertex pair in the backup" }
                        first to second
                    }
                    require(pairs.toSet().size == pairs.size) { "Duplicate distances in the backup" }
                    val requested = pairs.flatMap { listOf(it.first, it.second) }.toSet()
                    val preview = meshFiles.install(store, id, mesh, File(directory, meshName(mesh)), requested)
                    for ((first, second) in pairs) store.addMeshDistance(id, mesh, preview.distance(first, second))
                }
                database.setTransactionSuccessful()
                return id
            } catch (error: Exception) {
                createdOutputs.forEach { it.delete() }
                if (restoredProject != 0L) MeshFiles(context).deleteSubject(restoredProject)
                throw error
            } finally { database.endTransaction() }
        }
    }

    private fun <T> temporary(work: (File) -> T): T = subjectArchiveLock.withLock {
        val directory = File(context.cacheDir, "subject-${UUID.randomUUID()}")
        check(directory.mkdir())
        try { work(directory) } finally { directory.deleteRecursively() }
    }

    private fun encode(row: ProjectStore.Task) = JSONObject()
        .put("id", row.id).put("kind", row.kind)
        .put("input", if (row.kind in setOf("scan", "png", "batch")) row.input else "")
        .put("label", row.label).put("status", row.status)
        .put("detail", row.detail.substringBefore('\n'))
        .put("parent", row.parent ?: JSONObject.NULL).put("hash", row.hash ?: JSONObject.NULL)
        .put("bytes", row.bytes).put("width", row.width).put("height", row.height)
        .put("orientation", row.orientation).put("perceptualHash", row.perceptualHash ?: JSONObject.NULL)
        .put("created", row.created)

    private fun decode(data: JSONObject) = ProjectStore.Task(
        data.getLong("id"), 0, data.getString("kind"), data.getString("input"), data.getString("label"),
        data.getString("status"), data.getString("detail"), if (data.isNull("parent")) null else data.getLong("parent"),
        if (data.isNull("hash")) null else data.getString("hash"), data.getLong("bytes"), data.getInt("width"),
        data.getInt("height"), data.getInt("orientation"),
        if (data.isNull("perceptualHash")) null else data.getString("perceptualHash"), data.getLong("created")
    )

    private fun meshName(mesh: ProjectStore.Mesh) = "mesh-${mesh.sha256}.${mesh.format.extension}"

    private companion object {
        val MESH_FILE = Regex("mesh-[a-f0-9]{64}\\.(obj|ply)")
        val FILE_NAME = Regex("original-[a-f0-9]{64}|result-[1-9][0-9]*\\.(json|png)|mask-[1-9][0-9]*-[0-3]\\.png")
        val METRIC_FILE = Regex("metric-(plan|candidate|reference)-[a-f0-9]{64}\\.json")
        val KINDS = setOf("import", "scan", "batch", "png", "csv", "json", "save_png")
    }
}

private fun copyBounded(input: InputStream, output: OutputStream, maximum: Long): Long {
    val buffer = ByteArray(64 * 1024)
    var bytes = 0L
    while (true) {
        val count = input.read(buffer)
        if (count < 0) return bytes
        bytes += count
        check(bytes <= maximum) { "Backup exceeds supported size limits" }
        output.write(buffer, 0, count)
    }
}

private fun archiveDigest(input: InputStream): String {
    val digest = MessageDigest.getInstance("SHA-256")
    val buffer = ByteArray(64 * 1024)
    while (true) {
        val count = input.read(buffer)
        if (count < 0) break
        digest.update(buffer, 0, count)
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
}
