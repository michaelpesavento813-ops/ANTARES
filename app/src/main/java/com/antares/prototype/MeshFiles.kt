package com.antares.prototype

import android.content.Context
import android.net.Uri
import java.io.File
import java.util.Locale
import java.util.UUID
import kotlin.concurrent.withLock

internal class MeshFiles(private val context: Context) {
    fun import(project: Long, source: Uri): ProjectStore.Mesh = subjectArchiveLock.withLock {
        require(source.scheme == "content") { "Choose a mesh through Android Files" }
        val label = documentName(context, source).take(180)
        val extension = label.substringAfterLast('.', "").lowercase(Locale.ROOT)
        val format = MeshFormat.entries.firstOrNull { it.extension == extension }
            ?: error("Choose an OBJ or PLY surface mesh")
        val temporary = File(context.cacheDir, "mesh-${UUID.randomUUID()}.tmp")
        try {
            context.contentResolver.openInputStream(source)?.use { input ->
                temporary.outputStream().use { output ->
                    copy(input, output, java.security.MessageDigest.getInstance("SHA-256"), RawMesh.MAX_BYTES)
                }
            } ?: error("Cannot open the chosen mesh")
            val hash = temporary.inputStream().use { digest(it, RawMesh.MAX_BYTES) }
            val mesh = ProjectStore.Mesh(hash, format, label)
            ProjectStore(context).use { store ->
                install(store, project, mesh, temporary)
                store.meshes(project).single { it.sha256 == hash && it.format == format }
            }
        } finally { temporary.delete() }
    }

    fun file(project: Long, mesh: ProjectStore.Mesh): File {
        require(project > 0 && mesh.sha256.matches(Regex("[0-9a-f]{64}"))) { "Invalid mesh reference" }
        return File(File(directory(), project.toString()), "${mesh.sha256}.${mesh.format.extension}")
    }

    private fun directory() = File(context.filesDir, "meshes")

    fun preview(project: Long, mesh: ProjectStore.Mesh): MeshPreview = subjectArchiveLock.withLock {
        require(ProjectStore(context).use { mesh in it.meshes(project) }) { "Mesh does not belong to this SUBJECT" }
        val source = file(project, mesh)
        check(source.inputStream().use { digest(it, RawMesh.MAX_BYTES) } == mesh.sha256) { "Saved mesh failed checksum verification" }
        source.inputStream().use { RawMesh.read(it, mesh.format) }
    }

    fun install(store: ProjectStore, project: Long, mesh: ProjectStore.Mesh, staged: File,
        requested: Set<Int> = emptySet()): MeshPreview {
        require(mesh.label.isNotBlank() && mesh.label.length <= 180) { "Invalid mesh label" }
        require(staged.length() in 1..RawMesh.MAX_BYTES) { "Invalid mesh file size" }
        check(staged.inputStream().use { digest(it, RawMesh.MAX_BYTES) } == mesh.sha256) { "Mesh failed checksum verification" }
        val preview = staged.inputStream().use { RawMesh.read(it, mesh.format, requested) }
        val target = file(project, mesh)
        if (target.isFile) {
            check(target.inputStream().use { digest(it, RawMesh.MAX_BYTES) } == mesh.sha256) { "Saved mesh failed checksum verification" }
        } else {
            check(target.parentFile?.let { it.isDirectory || it.mkdirs() } == true) { "Could not open subject storage" }
            atomic(target) { output -> staged.inputStream().use { it.copyTo(output) } }
        }
        store.addMesh(project, mesh)
        return preview
    }

    fun deleteSubject(project: Long) {
        require(project > 0)
        File(directory(), project.toString()).deleteRecursively()
    }
}
