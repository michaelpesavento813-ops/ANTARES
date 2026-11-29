package com.antares.prototype

import android.content.Context
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject

internal data class MeshDistance(
    val firstIndex: Int,
    val secondIndex: Int,
    val first: MeshPoint,
    val second: MeshPoint
) {
    val sourceDistance get() = first.distanceFrom(second)

    init {
        require(firstIndex >= 0 && secondIndex >= 0 && firstIndex != secondIndex) { "Choose two different mesh points" }
        require(listOf(first.x, first.y, first.z, second.x, second.y, second.z).all {
            it.isFinite() && kotlin.math.abs(it) <= 1e100
        }) { "Invalid distance coordinates" }
        require(sourceDistance > 0.0) { "Choose two points with different coordinates" }
    }

    fun json(mesh: ProjectStore.Mesh) = JSONObject()
        .put("schema", "antares-mesh-preview-distance-v1")
        .put("source_mesh_sha256", mesh.sha256)
        .put("source_mesh_format", mesh.format.name)
        .put("vertex_index_base", 1)
        .put("first_vertex", firstIndex + 1).put("second_vertex", secondIndex + 1)
        .put("first_xyz", position(first)).put("second_xyz", position(second))
        .put("distance_source_units", sourceDistance)
        .put("source_units", "unknown")
        .put("calibration_status", "unverified")
        .put("physical_validation", "unverified")
        .put("uncertainty_source_units", JSONObject.NULL)

    fun csv(mesh: ProjectStore.Mesh): String =
        "schema,source_mesh_sha256,source_mesh_format,vertex_index_base,first_vertex,second_vertex," +
            "first_x,first_y,first_z,second_x,second_y,second_z,distance_source_units,source_units," +
            "calibration_status,physical_validation,uncertainty_source_units\n" +
            "antares-mesh-preview-distance-v1,${mesh.sha256},${mesh.format.name},1,${firstIndex + 1},${secondIndex + 1}," +
            "${first.x},${first.y},${first.z},${second.x},${second.y},${second.z},$sourceDistance,unknown,unverified,unverified,\n"

    private fun position(point: MeshPoint) = JSONArray(listOf(point.x, point.y, point.z))
}

internal fun MeshPreview.distance(first: Int, second: Int) = MeshDistance(
    first, second, sourcePoints.getValue(first), sourcePoints.getValue(second)
)

internal fun saveMeshDistance(context: Context, destination: Uri, bytes: ByteArray): String {
    require(destination.scheme == "content") { "Choose a location through Android Files" }
    val resolver = context.contentResolver
    val observed = resolver.openInputStream(destination)?.use { readPrefix(it, bytes.size + 1) }
        ?: error("Could not read the chosen destination")
    if (!observed.contentEquals(bytes)) {
        require(observed.isEmpty()) { "Choose a new empty file to preserve the existing document" }
        resolver.openOutputStream(destination, "wt")?.use { it.write(bytes) }
            ?: error("Could not write the chosen file")
    }
    val actual = resolver.openInputStream(destination)?.use { readPrefix(it, bytes.size + 1) }
    check(actual?.contentEquals(bytes) == true) { "Saved file did not pass readback. Use Save As with a new file." }
    return documentName(context, destination)
}

private fun readPrefix(input: java.io.InputStream, limit: Int): ByteArray {
    val bytes = ByteArray(limit)
    var length = 0
    while (length < bytes.size) {
        val count = input.read(bytes, length, bytes.size - length)
        if (count < 0) break
        length += count
    }
    return bytes.copyOf(length)
}
