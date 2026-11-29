package com.antares.prototype

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.util.Locale

internal class ProjectStore(context: Context) :
    SQLiteOpenHelper(context, "antares.db", null, 4) {

    init { setWriteAheadLoggingEnabled(true) }

    data class Project(val id: Long, val name: String)
    data class Task(
        val id: Long, val projectId: Long, val kind: String, val input: String,
        val label: String, val status: String, val detail: String, val parent: Long?,
        val hash: String?, val bytes: Long, val width: Int, val height: Int,
        val orientation: Int, val perceptualHash: String?, val created: Long
    ) {
        val imageAlias: String get() = exportName("IMG", id, "IMG").substringBefore('.')
    }

    override fun onConfigure(db: SQLiteDatabase) = db.setForeignKeyConstraintsEnabled(true)

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE project(id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL UNIQUE)")
        db.execSQL("""
            CREATE TABLE task(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                project_id INTEGER NOT NULL REFERENCES project(id),
                kind TEXT NOT NULL CHECK(kind IN ('import','scan','batch','png','json','csv','save_png')),
                input TEXT NOT NULL,
                label TEXT NOT NULL,
                status TEXT NOT NULL DEFAULT 'queued' CHECK(status IN ('queued','done','failed')),
                detail TEXT NOT NULL DEFAULT '',
                parent INTEGER REFERENCES task(id),
                hash TEXT, bytes INTEGER DEFAULT 0, width INTEGER DEFAULT 0,
                height INTEGER DEFAULT 0, orientation INTEGER, perceptual_hash TEXT,
                created INTEGER NOT NULL
            )
        """.trimIndent())
        db.execSQL("CREATE INDEX queue ON task(status, id)")
        db.execSQL("CREATE INDEX project_tasks ON task(project_id, id)")
        createMetricTable(db)
        createMeshTable(db)
        createMeshDistanceTable(db)
        db.execSQL("INSERT INTO project(name) VALUES ('My photos')")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        require(oldVersion in 1..3 && newVersion == 4) { "Unsupported database migration" }
        if (oldVersion == 1) createMetricTable(db)
        if (oldVersion < 3) createMeshTable(db)
        createMeshDistanceTable(db)
    }

    private fun createMetricTable(db: SQLiteDatabase) {
        db.execSQL("""
            CREATE TABLE metric_evidence(
                project_id INTEGER NOT NULL REFERENCES project(id) ON DELETE CASCADE,
                sha256 TEXT NOT NULL,
                kind TEXT NOT NULL CHECK(kind IN ('plan','candidate','reference')),
                external_subject TEXT NOT NULL,
                frame TEXT NOT NULL,
                packet BLOB NOT NULL,
                PRIMARY KEY(project_id, sha256)
            )
        """.trimIndent())
    }

    private fun createMeshTable(db: SQLiteDatabase) {
        db.execSQL("""
            CREATE TABLE raw_mesh(
                project_id INTEGER NOT NULL REFERENCES project(id) ON DELETE CASCADE,
                sha256 TEXT NOT NULL,
                format TEXT NOT NULL CHECK(format IN ('OBJ','PLY')),
                label TEXT NOT NULL,
                PRIMARY KEY(project_id, sha256, format)
            )
        """.trimIndent())
    }

    data class Mesh(val sha256: String, val format: MeshFormat, val label: String)

    fun meshes(project: Long): List<Mesh> = readableDatabase.rawQuery(
        "SELECT sha256,format,label FROM raw_mesh WHERE project_id=? ORDER BY label,sha256",
        arrayOf(project.toString())
    ).use {
        buildList {
            while (it.moveToNext()) add(Mesh(it.getString(0), MeshFormat.valueOf(it.getString(1)), it.getString(2)))
        }
    }

    fun addMesh(project: Long, mesh: Mesh): Boolean =
        writableDatabase.insertWithOnConflict("raw_mesh", null, ContentValues().apply {
            put("project_id", project)
            put("sha256", mesh.sha256)
            put("format", mesh.format.name)
            put("label", mesh.label)
        }, SQLiteDatabase.CONFLICT_IGNORE) != -1L

    private fun createMeshDistanceTable(db: SQLiteDatabase) {
        db.execSQL("""
            CREATE TABLE mesh_distance(
                project_id INTEGER NOT NULL,
                sha256 TEXT NOT NULL,
                format TEXT NOT NULL,
                first_index INTEGER NOT NULL,
                second_index INTEGER NOT NULL,
                first_x REAL NOT NULL, first_y REAL NOT NULL, first_z REAL NOT NULL,
                second_x REAL NOT NULL, second_y REAL NOT NULL, second_z REAL NOT NULL,
                FOREIGN KEY(project_id, sha256, format) REFERENCES raw_mesh(project_id, sha256, format) ON DELETE CASCADE,
                PRIMARY KEY(project_id, sha256, format, first_index, second_index)
            )
        """.trimIndent())
    }

    fun meshDistances(project: Long, mesh: Mesh): List<MeshDistance> = readableDatabase.rawQuery(
        "SELECT first_index,second_index,first_x,first_y,first_z,second_x,second_y,second_z FROM mesh_distance " +
            "WHERE project_id=? AND sha256=? AND format=? ORDER BY first_index,second_index",
        arrayOf(project.toString(), mesh.sha256, mesh.format.name)
    ).use {
        buildList {
            while (it.moveToNext()) add(MeshDistance(it.getInt(0), it.getInt(1),
                MeshPoint(it.getDouble(2), it.getDouble(3), it.getDouble(4)),
                MeshPoint(it.getDouble(5), it.getDouble(6), it.getDouble(7))))
        }
    }

    fun addMeshDistance(project: Long, mesh: Mesh, distance: MeshDistance) {
        writableDatabase.insertWithOnConflict("mesh_distance", null, ContentValues().apply {
            put("project_id", project)
            put("sha256", mesh.sha256)
            put("format", mesh.format.name)
            put("first_index", distance.firstIndex)
            put("second_index", distance.secondIndex)
            put("first_x", distance.first.x)
            put("first_y", distance.first.y)
            put("first_z", distance.first.z)
            put("second_x", distance.second.x)
            put("second_y", distance.second.y)
            put("second_z", distance.second.z)
        }, SQLiteDatabase.CONFLICT_IGNORE)
    }

    fun captureTask(project: Long, uri: String): Task? = tasks(
        "WHERE project_id=? AND kind='import' AND input=? ORDER BY id DESC LIMIT 1",
        arrayOf(project.toString(), uri)
    ).firstOrNull()

    fun keepCapture(project: Long, uri: String, label: String): Long {
        val database = writableDatabase
        database.beginTransactionNonExclusive()
        try {
            val existing = captureTask(project, uri)
            if (existing?.status == "failed") retry(existing.id)
            val id = existing?.id ?: queue(project, "import", uri, label)
            database.setTransactionSuccessful()
            return id
        } finally { database.endTransaction() }
    }

    data class MetricSummary(val sha256: String, val kind: String, val subject: String, val frame: String)

    fun metricEvidence(project: Long): List<MetricSummary> = readableDatabase.rawQuery(
        "SELECT sha256,kind,external_subject,frame FROM metric_evidence WHERE project_id=? ORDER BY kind,sha256",
        arrayOf(project.toString())
    ).use {
        buildList {
            while (it.moveToNext()) add(MetricSummary(it.getString(0), it.getString(1), it.getString(2), it.getString(3)))
        }
    }

    fun metricBytes(project: Long, hash: String): ByteArray? = readableDatabase.rawQuery(
        "SELECT packet FROM metric_evidence WHERE project_id=? AND sha256=?", arrayOf(project.toString(), hash)
    ).use { if (it.moveToFirst()) it.getBlob(0) else null }

    fun importMetric(project: Long, evidence: MetricEvidence): Boolean {
        val database = writableDatabase
        // A restore already owns the transaction for the entire subject.
        val ownsTransaction = !database.inTransaction()
        if (ownsTransaction) database.beginTransactionNonExclusive()
        try {
            val knownSubject = database.rawQuery(
                "SELECT external_subject FROM metric_evidence WHERE project_id=? LIMIT 1", arrayOf(project.toString())
            ).use { if (it.moveToFirst()) it.getString(0) else null }
            require(knownSubject == null || knownSubject == evidence.externalSubject) {
                "This SUBJECT is already associated with a different external subject"
            }
            evidence.planHash?.let { hash ->
                val plan = metricBytes(project, hash) ?: error("Import the matching measurement plan into this SUBJECT first")
                evidence.requireMatchingPlan(MetricEvidence.decode(plan))
            }
            val duplicate = metricBytes(project, evidence.sha256) != null
            if (!duplicate) database.insertOrThrow("metric_evidence", null, ContentValues().apply {
                put("project_id", project)
                put("sha256", evidence.sha256)
                put("kind", evidence.kind)
                put("external_subject", evidence.externalSubject)
                put("frame", evidence.frame)
                put("packet", evidence.bytes)
            })
            if (ownsTransaction) database.setTransactionSuccessful()
            return !duplicate
        } finally { if (ownsTransaction) database.endTransaction() }
    }

    fun projects(): List<Project> = readableDatabase.rawQuery("SELECT id,name FROM project ORDER BY id", null).use {
        buildList { while (it.moveToNext()) add(Project(it.getLong(0), it.getString(1))) }
    }

    fun addProject(name: String): Long = writableDatabase.insertOrThrow("project", null, ContentValues().apply {
        put("name", name.trim().also { require(it.isNotEmpty() && it.length <= 80) })
    })

    fun renameProject(id: Long, name: String) {
        val title = name.trim()
        require(title.isNotEmpty() && title.length <= 80) { "Enter a subject name with 1 to 80 characters" }
        check(writableDatabase.update("project", ContentValues().apply { put("name", title) },
            "id=?", arrayOf(id.toString())) == 1) { "Subject no longer exists" }
    }

    fun snapshot(project: Long): List<Task> {
        val rows = tasks("WHERE project_id=? ORDER BY id", arrayOf(project.toString()))
        require(rows.none { it.status == "queued" }) { "Wait for this subject's active jobs before continuing" }
        return rows
    }

    fun deleteProject(project: Long): List<Long> {
        val database = writableDatabase
        database.beginTransactionNonExclusive()
        try {
            val rows = snapshot(project)
            val arguments = arrayOf(project.toString())
            database.execSQL("UPDATE task SET parent=NULL WHERE project_id=?", arguments)
            database.delete("task", "project_id=?", arguments)
            check(database.delete("project", "id=?", arguments) == 1) { "Subject no longer exists" }
            database.setTransactionSuccessful()
            return rows.map { it.id }
        } finally { database.endTransaction() }
    }

    fun restoreTask(project: Long, row: Task, input: String, parent: Long?): Long {
        val newId = queue(project, row.kind, input, row.label, parent)
        update(newId, ContentValues().apply {
            put("status", row.status)
            put("detail", row.detail)
            put("hash", row.hash)
            put("bytes", row.bytes)
            put("width", row.width)
            put("height", row.height)
            put("orientation", row.orientation)
            put("perceptual_hash", row.perceptualHash)
            put("created", row.created)
        })
        return newId
    }

    fun queue(
        project: Long, kind: String, input: String, label: String, parent: Long? = null
    ): Long {
        if (parent != null) require(task(parent)?.projectId == project) { "Referenced record belongs to another subject" }
        return writableDatabase.insertOrThrow("task", null, ContentValues().apply {
            put("project_id", project)
            put("kind", kind)
            put("input", input)
            put("label", label)
            put("parent", parent)
            put("created", System.currentTimeMillis())
        })
    }

    fun queueBatch(project: Long): Long {
        val db = writableDatabase
        db.beginTransactionNonExclusive()
        try {
            val photos = photos(project)
            require(photos.isNotEmpty()) { "Add photos before starting a project scan" }
            val children = photos.map { queue(project, "scan", "", "Deep Scan · ${it.imageAlias}", it.id) }
            val batch = queue(project, "batch", children.joinToString(","), "Project scan")
            db.setTransactionSuccessful()
            return batch
        } finally { db.endTransaction() }
    }

    fun confirmedScans(project: Long) = tasks(
        "WHERE project_id=? AND kind='scan' AND status='done' AND input!='' ORDER BY id DESC",
        arrayOf(project.toString())
    )

    fun queueConfirmedBatch(project: Long, selected: List<Long>): Long {
        val eligible = confirmedScans(project).map { it.id }.toSet()
        require(selected.isNotEmpty() && selected.distinct().size == selected.size && selected.all { it in eligible }) {
            "Choose at least one completed, confirmed scan"
        }
        return queue(project, "batch", selected.joinToString(","), "Confirmed project scans")
    }

    private fun tasks(where: String, arguments: Array<String>): List<Task> = readableDatabase.rawQuery(
        "SELECT id,project_id,kind,input,label,status,detail,parent,hash,bytes,width,height,orientation,perceptual_hash,created FROM task $where", arguments
    ).use {
        buildList {
            while (it.moveToNext()) add(Task(
                it.getLong(0), it.getLong(1), it.getString(2), it.getString(3),
                it.getString(4), it.getString(5), it.getString(6),
                if (it.isNull(7)) null else it.getLong(7), it.getString(8),
                it.getLong(9), it.getInt(10), it.getInt(11), it.getInt(12), it.getString(13), it.getLong(14)
            ))
        }
    }

    fun queuedCount(project: Long): Int = readableDatabase.rawQuery(
        "SELECT count(*) FROM task WHERE project_id=? AND status='queued'", arrayOf(project.toString())
    ).use { it.moveToFirst(); it.getInt(0) }

    fun next() = tasks("WHERE status='queued' ORDER BY id LIMIT 1", emptyArray()).firstOrNull()
    fun task(id: Long) = tasks("WHERE id=?", arrayOf(id.toString())).singleOrNull()
    fun recent(project: Long) = tasks("WHERE project_id=? ORDER BY id DESC LIMIT 30", arrayOf(project.toString()))
    fun photos(project: Long) = tasks("WHERE project_id=? AND kind='import' AND status='done' ORDER BY id", arrayOf(project.toString()))
    fun composites(project: Long) = tasks(
        "WHERE project_id=? AND kind='png' AND status='done' AND input!='' ORDER BY id DESC",
        arrayOf(project.toString())
    ).filter { runCatching { WorkflowRequest.decode(it.input).composite != null }.getOrDefault(false) }

    fun projectBatches(project: Long) = tasks(
        "WHERE project_id=? AND kind='batch' AND status='done' ORDER BY id DESC",
        arrayOf(project.toString())
    )
    fun latestBatch(project: Long) = projectBatches(project).firstOrNull()
    fun completedResults(project: Long, kind: String, parent: Long) = tasks(
        "WHERE project_id=? AND kind=? AND parent=? AND status='done' ORDER BY id DESC",
        arrayOf(project.toString(), kind, parent.toString())
    )
    fun result(project: Long, kind: String, parent: Long) = completedResults(project, kind, parent).firstOrNull()
    fun duplicate(project: Long, hash: String) = tasks(
        "WHERE project_id=? AND hash=? AND kind='import' AND status='done' ORDER BY id LIMIT 1",
        arrayOf(project.toString(), hash)
    ).firstOrNull()

    fun complete(id: Long, detail: String, metadata: ImageMetadata? = null) {
        update(id, ContentValues().apply {
            put("status", "done")
            put("detail", detail)
            if (metadata != null) {
                put("hash", metadata.hash)
                put("bytes", metadata.bytes)
                put("width", metadata.width)
                put("height", metadata.height)
                put("orientation", metadata.orientation)
                put("perceptual_hash", metadata.perceptualHash)
            }
        })
    }

    fun fail(id: Long, detail: String) = update(id, ContentValues().apply {
        put("status", "failed")
        put("detail", detail)
    })

    fun retry(id: Long) = update(id, ContentValues().apply {
        put("status", "queued")
        put("detail", "")
    })

    private fun update(id: Long, values: ContentValues) {
        check(writableDatabase.update("task", values, "id=?", arrayOf(id.toString())) == 1)
    }
}

internal data class ImageMetadata(
    val hash: String, val bytes: Long, val width: Int, val height: Int,
    val orientation: Int, val perceptualHash: String
)

internal fun exportName(prefix: String, id: Long, ext: String): String {
    require(id > 0 && prefix.matches(Regex("[A-Z]{1,3}")) && ext.matches(Regex("[A-Z]{3}")))
    val sequence = id.toString(36).uppercase(Locale.ROOT)
    return "$prefix${sequence.padStart(8 - prefix.length, '0')}.$ext"
}

internal fun csvCell(value: Any?): String {
    val text = value?.toString().orEmpty()
    val safe = if (value is String && (
            text.trimStart().firstOrNull() in listOf('=', '+', '-', '@') ||
            text.firstOrNull() in listOf('\t', '\r', '\n')
        )) "'$text" else text
    return "\"${safe.replace("\"", "\"\"")}\""
}
