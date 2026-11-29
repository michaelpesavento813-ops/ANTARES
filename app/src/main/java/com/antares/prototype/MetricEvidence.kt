package com.antares.prototype

import android.content.Context
import android.net.Uri
import android.util.JsonReader
import android.util.JsonToken
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.StringReader
import java.math.BigDecimal
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.Locale

internal class MetricEvidence private constructor(
    private val packet: ByteArray,
    val sha256: String,
    val kind: String,
    val externalSubject: String,
    val frame: String,
    val planHash: String?,
    private val document: JSONObject
) {
    val bytes: ByteArray get() = packet.copyOf()

    fun requireMatchingPlan(plan: MetricEvidence) {
        require(plan.kind == "plan" && plan.sha256 == planHash &&
            plan.externalSubject == externalSubject && plan.frame == frame) {
            "Metric evidence subject or frame does not match its measurement plan"
        }
        val samples = plan.document.getJSONArray("samples")
        val kinds = (0 until samples.length()).associate { index ->
            val sample = samples.getJSONObject(index)
            sample.getString("id") to sample.getString("kind")
        }
        val rows = document.getJSONObject("measurements")
        for (id in rows.keys()) {
            val kind = kinds[id] ?: error("Metric evidence contains an unplanned sample")
            val row = rows.getJSONObject(id)
            val value = row.opt("value")
            when (kind) {
                "point_3d" -> require(value is JSONArray && value.length() == 3 &&
                    (0..2).all { value.opt(it) is BigDecimal }) { "A 3D sample requires three numeric coordinates" }
                "distance" -> require(value is BigDecimal && value.signum() >= 0) { "A distance must be nonnegative" }
            }
            val uncertainty = row.opt("uncertainty_mm")
            require(uncertainty is BigDecimal && uncertainty.signum() >= 0) { "A measurement requires a nonnegative uncertainty bound" }
        }
    }

    companion object {
        // This is a measurement packet, not a mesh or a raw scanner capture. Keep its
        // SQLite result row well below the platform cursor window capacity.
        const val MAX_BYTES = 512 * 1024
        private val sha256Pattern = Regex("[0-9a-f]{64}")

        fun read(context: Context, source: Uri): MetricEvidence {
            require(source.scheme == "content") { "Choose a measurement JSON document through Android Files" }
            val bytes = context.contentResolver.openInputStream(source)?.use { input ->
                val output = ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    require(output.size() + count <= MAX_BYTES) { "Measurement JSON exceeds the supported packet size" }
                    output.write(buffer, 0, count)
                }
                output.toByteArray()
            } ?: error("Could not read the measurement JSON")
            return decode(bytes)
        }

        fun decode(bytes: ByteArray): MetricEvidence {
            require(bytes.size in 1..MAX_BYTES) { "Invalid measurement JSON size" }
            val source = Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString()
            val document = JsonReader(StringReader(source)).use { reader ->
                val value = readValue(reader, 0)
                require(value is JSONObject && reader.peek() == JsonToken.END_DOCUMENT) { "Expected one JSON object" }
                value
            }
            val subject = document.identifier("subject_id")
            val frame = document.identifier("frame_id")
            val kind: String
            val planHash: String?
            when (document.opt("schema")) {
                "antares-6x-metric-plan-v1" -> {
                    kind = "plan"
                    planHash = null
                    document.identifier("protocol_id")
                    val samples = document.getJSONArray("samples")
                    require(samples.length() > 0) { "The measurement plan is empty" }
                    val ids = mutableSetOf<String>()
                    repeat(samples.length()) { index ->
                        val sample = samples.getJSONObject(index)
                        require(ids.add(sample.identifier("id"))) { "Repeated sample ID in measurement plan" }
                        sample.identifier("target")
                        sample.identifier("definition")
                        require(sample.opt("kind") in setOf("point_3d", "distance")) { "Unsupported sample type" }
                    }
                }
                "antares-6x-metric-evidence-v1" -> {
                    kind = document.identifier("role")
                    require(kind == "candidate" || kind == "reference") { "Unsupported metric evidence role" }
                    planHash = document.identifier("plan_sha256")
                    require(sha256Pattern.matches(planHash)) { "Invalid measurement plan checksum" }
                    require(document.opt("unit") == "mm" && document.opt("measurement_space") == "calibrated_physical") {
                        "Measurement evidence must use calibrated physical millimeters"
                    }
                    require(document.opt("registration") in setOf("native_frame", "rigid")) {
                        "Metric evidence registration must preserve scale"
                    }
                    document.identifier("acquisition_id")
                    document.identifier("calibration_record_id")
                    document.identifier("uncertainty_method")
                    val captures = document.getJSONArray("source_capture_ids")
                    val ids = (0 until captures.length()).map { captures.opt(it) }
                    require(ids.isNotEmpty() && ids.all { it is String && it.isNotBlank() && it == it.trim() } &&
                        ids.distinct().size == ids.size) { "Evidence requires distinct source capture IDs" }
                    document.getJSONObject("measurements")
                }
                else -> error("Choose a 6X measurement plan or calibrated evidence JSON")
            }
            val hash = MessageDigest.getInstance("SHA-256").digest(bytes)
                .joinToString("") { "%02x".format(Locale.ROOT, it) }
            return MetricEvidence(bytes.copyOf(), hash, kind, subject, frame, planHash, document)
        }

        private fun JSONObject.identifier(key: String): String {
            val value = opt(key)
            require(value is String && value.isNotBlank() && value == value.trim()) { "Missing or invalid $key" }
            return value
        }

        private fun readValue(reader: JsonReader, depth: Int): Any {
            require(depth <= 20) { "Measurement JSON is nested too deeply" }
            return when (reader.peek()) {
                JsonToken.BEGIN_OBJECT -> JSONObject().apply {
                    reader.beginObject()
                    while (reader.hasNext()) {
                        val name = reader.nextName()
                        require(!has(name)) { "Measurement JSON contains duplicate keys" }
                        put(name, readValue(reader, depth + 1))
                    }
                    reader.endObject()
                }
                JsonToken.BEGIN_ARRAY -> JSONArray().apply {
                    reader.beginArray()
                    while (reader.hasNext()) put(readValue(reader, depth + 1))
                    reader.endArray()
                }
                JsonToken.STRING -> reader.nextString()
                JsonToken.NUMBER -> reader.nextString().toBigDecimal().also {
                    require(it.precision() <= 64 && it.scale() in -1000..1000) { "Unsupported numeric precision" }
                }
                JsonToken.BOOLEAN -> reader.nextBoolean()
                JsonToken.NULL -> {
                    reader.nextNull()
                    JSONObject.NULL
                }
                else -> error("Malformed measurement JSON")
            }
        }
    }
}
