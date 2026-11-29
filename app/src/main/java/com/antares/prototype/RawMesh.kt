package com.antares.prototype

import java.io.BufferedInputStream
import java.io.InputStream

internal enum class MeshFormat(val extension: String) { OBJ("obj"), PLY("ply") }

internal data class MeshPreview(
    val vertices: Int,
    val faces: Int,
    val lines: DoubleArray,
    val endpoints: IntArray,
    val sourcePoints: Map<Int, MeshPoint>
)

internal data class MeshPoint(val x: Double, val y: Double, val z: Double) {
    fun distanceFrom(other: MeshPoint): Double =
        Math.hypot(Math.hypot(x - other.x, y - other.y), z - other.z)
}

internal object RawMesh {
    const val MAX_BYTES = 48L * 1024 * 1024
    private const val MAX_VERTICES = 750_000
    private const val MAX_FACES = 1_500_000
    private const val MAX_LINE = 16_384
    private const val PREVIEW_FACES = 1_500

    fun read(source: InputStream, format: MeshFormat, requested: Set<Int> = emptySet()): MeshPreview {
        val input = BufferedInputStream(source, 64 * 1024)
        return when (format) {
            MeshFormat.OBJ -> readObj(input, requested)
            MeshFormat.PLY -> readPly(input, requested)
        }
    }

    private class Surface {
        private var points = DoubleArray(3 * 1024)
        private val sample = ArrayList<IntArray>()
        var vertices = 0
            private set
        private var faces = 0
        private var stride = 1
        private val low = DoubleArray(3) { Double.POSITIVE_INFINITY }
        private val high = DoubleArray(3) { Double.NEGATIVE_INFINITY }

        fun vertex(x: Double, y: Double, z: Double) {
            require(vertices < MAX_VERTICES) { "Mesh has too many vertices" }
            if ((vertices + 1) * 3 > points.size) {
                points = points.copyOf(minOf(MAX_VERTICES * 3, points.size * 2))
            }
            set(0, x)
            set(1, y)
            set(2, z)
            vertices++
        }

        private fun set(axis: Int, value: Double) {
            require(value.isFinite() && kotlin.math.abs(value) <= 1e100) { "Invalid mesh coordinate" }
            points[vertices * 3 + axis] = value
            low[axis] = minOf(low[axis], value)
            high[axis] = maxOf(high[axis], value)
        }

        fun face(indices: IntArray) {
            require(indices.size in 3..64 && indices.toSet().size == indices.size) { "Invalid mesh face" }
            require(indices.all { it in 0 until vertices }) { "Mesh face references a missing vertex" }
            require(faces < MAX_FACES) { "Mesh has too many faces" }
            if (faces % stride == 0) sample.add(indices)
            faces++
            if (sample.size == PREVIEW_FACES * 2) {
                for (index in sample.lastIndex downTo 0 step 2) sample.removeAt(index)
                stride *= 2
            }
        }

        fun result(requested: Set<Int>): MeshPreview {
            require(vertices >= 3 && faces > 0) { "Choose a surface mesh containing vertices and faces" }
            val span = low.indices.maxOf { high[it] - low[it] }
            require(span > 0) { "Mesh has zero extent" }
            val segments = sample.sumOf { it.size }
            val step = ((segments + 15_999) / 16_000).coerceAtLeast(1)
            val displayed = (segments + step - 1) / step
            val lines = DoubleArray(displayed * 6)
            val endpoints = IntArray(displayed * 2)
            fun point(index: Int) = MeshPoint(points[index * 3], points[index * 3 + 1], points[index * 3 + 2])
            require(requested.all { it in 0 until vertices }) { "Saved distance references a missing vertex" }
            val sourcePoints = requested.associateWithTo(mutableMapOf(), ::point)
            var offset = 0
            var segment = 0
            for (face in sample) for (edge in face.indices) {
                if (segment++ % step != 0) continue
                for (vertex in intArrayOf(face[edge], face[(edge + 1) % face.size])) {
                    endpoints[offset / 3] = vertex
                    sourcePoints.getOrPut(vertex) { point(vertex) }
                    for (axis in 0..2) {
                        lines[offset++] = (points[vertex * 3 + axis] - low[axis]) / span -
                            ((high[axis] - low[axis]) / span) / 2
                    }
                }
            }
            return MeshPreview(vertices, faces, lines, endpoints, sourcePoints)
        }
    }

    private fun readObj(input: InputStream, requested: Set<Int>): MeshPreview {
        val mesh = Surface()
        while (true) {
            val line = line(input) ?: break
            val row = fields(line.substringBefore('#'))
            when (row.firstOrNull()) {
                null, "vt", "vn", "o", "g", "s", "usemtl", "mtllib" -> Unit
                "v" -> {
                    require(row.size in setOf(4, 7)) { "Use OBJ vertices with XYZ or XYZ and RGB" }
                    mesh.vertex(number(row[1]), number(row[2]), number(row[3]))
                }
                "f" -> {
                    require(row.size in 4..65) { "Unsupported OBJ face size" }
                    mesh.face(IntArray(row.size - 1) { index ->
                        val value = row[index + 1].substringBefore('/').toIntOrNull() ?: error("Invalid OBJ vertex index")
                        require(value != 0) { "OBJ vertex indices start at 1" }
                        if (value > 0) value - 1 else mesh.vertices + value
                    })
                }
                else -> error("Unsupported OBJ statement: ${row[0].take(24)}")
            }
        }
        return mesh.result(requested)
    }

    private enum class Scalar(val bytes: Int) {
        I8(1), U8(1), I16(2), U16(2), I32(4), U32(4), F32(4), F64(8);

        val integer get() = this != F32 && this != F64

        fun read(input: InputStream, littleEndian: Boolean): Double {
            var bits = 0L
            repeat(bytes) { index ->
                val next = input.read()
                check(next >= 0) { "PLY data ended early" }
                val shift = if (littleEndian) index else bytes - index - 1
                bits = bits or (next.toLong() shl (shift * 8))
            }
            return when (this) {
                I8 -> bits.toByte().toDouble()
                I16 -> bits.toShort().toDouble()
                I32 -> bits.toInt().toDouble()
                F32 -> Float.fromBits(bits.toInt()).toDouble()
                F64 -> Double.fromBits(bits)
                else -> bits.toDouble()
            }
        }

        companion object {
            fun named(value: String) = when (value) {
                "char", "int8" -> I8
                "uchar", "uint8" -> U8
                "short", "int16" -> I16
                "ushort", "uint16" -> U16
                "int", "int32" -> I32
                "uint", "uint32" -> U32
                "float", "float32" -> F32
                "double", "float64" -> F64
                else -> error("Unsupported PLY numeric type")
            }
        }
    }

    private data class Property(val name: String, val value: Scalar, val count: Scalar? = null)

    private fun readPly(input: InputStream, requested: Set<Int>): MeshPreview {
        require(line(input) == "ply") { "Invalid PLY signature" }
        val format = fields(line(input) ?: error("Missing PLY format"))
        require(format.size == 3 && format[0] == "format" && format[2] == "1.0") { "Use a PLY 1.0 file" }
        val ascii = format[1] == "ascii"
        val littleEndian = format[1] == "binary_little_endian"
        require(ascii || littleEndian || format[1] == "binary_big_endian") { "Unsupported PLY encoding" }
        val vertices = mutableListOf<Property>()
        val faces = mutableListOf<Property>()
        var countVertices = -1
        var countFaces = -1
        var headerLines = 0
        while (true) {
            require(++headerLines <= 128) { "PLY header is too large" }
            val row = fields(line(input) ?: error("Incomplete PLY header"))
            if (row == listOf("end_header")) break
            when (row.firstOrNull()) {
                "comment", "obj_info" -> Unit
                "element" -> {
                    require(row.size == 3)
                    val count = row[2].toIntOrNull() ?: error("Invalid PLY element count")
                    when {
                        row[1] == "vertex" && countVertices < 0 && count in 3..MAX_VERTICES -> countVertices = count
                        row[1] == "face" && countVertices >= 0 && countFaces < 0 && count in 1..MAX_FACES -> countFaces = count
                        else -> error("Unsupported PLY elements or counts")
                    }
                }
                "property" -> {
                    require(countVertices >= 0)
                    val target = if (countFaces < 0) vertices else faces
                    val field = when {
                        row.size == 3 -> Property(row[2], Scalar.named(row[1]))
                        row.size == 5 && row[1] == "list" && countFaces >= 0 ->
                            Property(row[4], Scalar.named(row[3]), Scalar.named(row[2]))
                        else -> error("Unsupported PLY property")
                    }
                    require(target.none { it.name == field.name } && target.size < 24) { "Invalid PLY property layout" }
                    require(field.count == null || field.count.integer && field.value.integer) { "Invalid PLY face list" }
                    target.add(field)
                }
                else -> error("Invalid PLY header")
            }
        }
        require(countFaces > 0) { "PLY contains no surface faces" }
        val axes = listOf("x", "y", "z").map { axis -> vertices.indexOfFirst { it.name == axis } }
        require(axes.all { it >= 0 }) { "PLY is missing XYZ coordinates" }
        val indexProperty = faces.singleOrNull { it.name in setOf("vertex_indices", "vertex_index") && it.count != null }
            ?: error("PLY is missing its face index list")
        require(faces.count { it.count != null } == 1) { "Unsupported extra PLY lists" }

        val mesh = Surface()
        val values = DoubleArray(vertices.size)
        repeat(countVertices) {
            val row = Values(input, ascii, littleEndian)
            for (index in vertices.indices) values[index] = row.read(vertices[index].value)
            row.finish()
            mesh.vertex(values[axes[0]], values[axes[1]], values[axes[2]])
        }
        repeat(countFaces) {
            val row = Values(input, ascii, littleEndian)
            for (field in faces) {
                if (field == indexProperty) {
                    val count = integer(row.read(requireNotNull(field.count)), 3, 64)
                    mesh.face(IntArray(count) { integer(row.read(field.value), 0, countVertices - 1) })
                } else row.read(field.value)
            }
            row.finish()
        }
        require(if (ascii) generateSequence { line(input) }.all { it.isBlank() } else input.read() == -1) {
            "Unexpected data after PLY faces"
        }
        return mesh.result(requested)
    }

    private class Values(private val input: InputStream, ascii: Boolean, private val littleEndian: Boolean) {
        private val row = if (ascii) fields(line(input) ?: error("PLY data ended early")).iterator() else null

        fun read(type: Scalar): Double {
            if (row == null) return type.read(input, littleEndian)
            check(row.hasNext()) { "PLY row ended early" }
            val number = number(row.next())
            if (type.integer) {
                val range = when (type) {
                    Scalar.I8 -> -128.0..127.0
                    Scalar.U8 -> 0.0..255.0
                    Scalar.I16 -> -32768.0..32767.0
                    Scalar.U16 -> 0.0..65535.0
                    Scalar.I32 -> Int.MIN_VALUE.toDouble()..Int.MAX_VALUE.toDouble()
                    Scalar.U32 -> 0.0..4294967295.0
                    else -> error("Invalid PLY integer type")
                }
                require(number in range && number % 1.0 == 0.0) { "Invalid PLY integer" }
            }
            return number
        }

        fun finish() {
            require(row?.hasNext() != true) { "Unexpected PLY columns" }
        }
    }

    private val whitespace = Regex("[ \\t]+")

    private fun fields(line: String) = line.trim().let { if (it.isEmpty()) emptyList() else it.split(whitespace) }

    private fun number(value: String): Double = value.toDoubleOrNull()?.takeIf { it.isFinite() }
        ?: error("Invalid mesh number")

    private fun integer(value: Double, min: Int, max: Int): Int {
        require(value in min.toDouble()..max.toDouble() && value % 1.0 == 0.0) { "Invalid PLY face index or size" }
        return value.toInt()
    }

    private fun line(input: InputStream): String? {
        val text = StringBuilder()
        while (true) {
            when (val byte = input.read()) {
                -1 -> return if (text.isEmpty()) null else text.toString().trimEnd('\r')
                10 -> return text.toString().trimEnd('\r')
                else -> {
                    require(text.length < MAX_LINE && byte in 9..255 && (byte >= 32 || byte == 9 || byte == 13)) {
                        "Invalid or overlong mesh line"
                    }
                    text.append(byte.toChar())
                }
            }
        }
    }
}
