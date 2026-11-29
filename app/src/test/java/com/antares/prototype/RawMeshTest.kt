package com.antares.prototype

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.random.Random
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RawMeshTest {
    private val vertices = "v 0 0 0\nv 100 0 0\nv 0 100 0\n"
    private val propertyLayout = """element vertex 3
property float x
property float y
property float z
element face 1
property list uchar int vertex_indices
end_header
"""

    private fun obj(text: String) = RawMesh.read(text.byteInputStream(), MeshFormat.OBJ)
    private fun ply(bytes: ByteArray) = RawMesh.read(bytes.inputStream(), MeshFormat.PLY)

    @Test fun indexFormsUseIdenticalSourceGeometry() {
        val standard = obj(vertices + "f 1 2 3")
        val relative = obj("mtllib other.mtl\n" + vertices + "f -3//1 -2//1 -1//1")
        assertEquals(3, standard.vertices)
        assertEquals(1, standard.faces)
        assertArrayEquals(standard.lines, relative.lines, 0.0)
        assertEquals(-0.5, standard.lines[0], 0.0)
        assertEquals(0.5, standard.lines[3], 0.0)
        assertEquals(100.0, standard.sourcePoints.getValue(0).distanceFrom(standard.sourcePoints.getValue(1)), 0.0)
    }

    @Test fun plyEncodingsMatchObjGeometryAndRejectTruncation() {
        val expected = obj(vertices + "f 1 2 3")
        val ascii = "ply\nformat ascii 1.0\n${propertyLayout}0 0 0\n100 0 0\n0 100 0\n3 0 1 2\n"
        assertArrayEquals(expected.lines, ply(ascii.toByteArray()).lines, 0.0)
        for ((name, byteOrder) in listOf("binary_little_endian" to ByteOrder.LITTLE_ENDIAN,
            "binary_big_endian" to ByteOrder.BIG_ENDIAN)) {
            val points = ByteBuffer.allocate(49).order(byteOrder)
            for (value in listOf(0, 0, 0, 100, 0, 0, 0, 100, 0)) points.putFloat(value.toFloat())
            points.put(3).putInt(0).putInt(1).putInt(2)
            val bytes = "ply\nformat $name 1.0\n$propertyLayout".toByteArray() + points.array()
            assertArrayEquals(expected.lines, ply(bytes).lines, 0.0)
            for (truncation in 1..49) assertTrue(runCatching { ply(bytes.copyOf(bytes.size - truncation)) }.isFailure)
        }
    }

    @Test fun malformedGeometryAndOversizedLinesFail() {
        for (suffix in listOf("f 0 2 3", "f 1 2 4", "f 1 1 3", "f -4 -2 -1",
            "v NaN 0 0\nf 1 2 3", "v 1e999 0 1\nf 1 2 3", "x".repeat(17_000))) {
            assertTrue(suffix.take(50), runCatching { obj(vertices + suffix) }.isFailure)
        }
        val invalidPly = "ply\nformat ascii 1.0\n${propertyLayout}0 0 0\n100 0 0\n0 100 0\n3 0 1 -1\n"
        assertTrue(runCatching { ply(invalidPly.toByteArray()) }.isFailure)
    }

    @Test fun archivedVertexCanBeReadOutsidePreviewSample() {
        val source = vertices + "v 0 0 10\nf 1 2 3"
        val preview = RawMesh.read(source.byteInputStream(), MeshFormat.OBJ, setOf(3))
        assertEquals(10.0, preview.sourcePoints.getValue(3).z, 0.0)
        assertTrue(3 !in preview.endpoints)
        assertTrue(runCatching { RawMesh.read(source.byteInputStream(), MeshFormat.OBJ, setOf(4)) }.isFailure)
    }

    @Test fun largeSeededSurfaceUsesBoundedPreview() {
        val random = Random(647811)
        val count = 100_000
        val source = buildString {
            append(vertices)
            repeat(count) {
                if (random.nextBoolean()) appendLine("f 1 2 3") else appendLine("f 3 2 1")
            }
        }
        val mesh = obj(source)
        assertEquals(count, mesh.faces)
        assertTrue(mesh.lines.size in 1..(3_000 * 18))
        assertTrue(mesh.lines.all(Double::isFinite))
    }
}
