package com.example.memelcscanare

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import androidx.core.graphics.createBitmap
import java.io.File
import java.nio.FloatBuffer

internal class FaceCaptureError : Exception()

/** buffalo_l SCRFD-10GF followed by the five-point aligned ArcFace R50. */
internal object ArcFace {
    private const val DETECTOR = "det_10g.onnx"
    private const val RECOGNIZER = "w600k_r50.onnx"
    private const val SIDE = 320
    private val reference = floatArrayOf(
        38.2946f, 51.6963f, 73.5318f, 51.5014f, 56.0252f, 71.7366f,
        41.5493f, 92.3655f, 70.7299f, 92.2041f
    )
    private val sessions = mutableMapOf<String, OrtSession>()

    fun available(context: Context): Boolean {
        val assets = context.assets.list("").orEmpty()
        return DETECTOR in assets && RECOGNIZER in assets
    }

    // Only one inference at a time. Never retain a portrait or camera frame in this object.
    @Synchronized
    fun embed(context: Context, image: Bitmap): ByteArray {
        val scale = SIDE.toFloat() / maxOf(image.width, image.height)
        val resized = draw(image, SIDE, Matrix().apply { setScale(scale, scale) })
        val outputs = run(context, DETECTOR, resized, 128f)
        val points = detect(outputs, scale)
        val aligned = draw(image, 112, alignment(points))
        return packFace(run(context, RECOGNIZER, aligned, 127.5f).single())
    }

    private fun draw(src: Bitmap, size: Int, transform: Matrix): Bitmap =
        createBitmap(size, size).also {
            Canvas(it).drawBitmap(src, transform, Paint(Paint.FILTER_BITMAP_FLAG))
        }

    private fun run(context: Context, name: String, image: Bitmap, divisor: Float): List<FloatArray> {
        val env = OrtEnvironment.getEnvironment()
        val session = sessions.getOrPut(name) {
            // Loading by path avoids a 166 MB Java heap allocation for R50.
            val file = File(context.noBackupFilesDir, "$FACE_MODEL-$name")
            if (!file.exists()) {
                val temp = File(file.path + ".tmp")
                context.assets.open(name).use { src -> temp.outputStream().use { src.copyTo(it) } }
                check(temp.renameTo(file))
            }
            OrtSession.SessionOptions().use {
                it.setIntraOpNumThreads(2)
                it.setInterOpNumThreads(1)
                env.createSession(file.path, it)
            }
        }
        val n = image.width
        val pixels = IntArray(n * n)
        image.getPixels(pixels, 0, n, 0, 0, n, n)
        val rgb = FloatArray(3 * pixels.size)
        for (c in 0..2) {
            for (i in pixels.indices) {
                val value = (pixels[i] ushr (16 - 8 * c)) and 255
                rgb[c * pixels.size + i] = (value - 127.5f) / divisor
            }
        }
        val shape = longArrayOf(1, 3, n.toLong(), n.toLong())
        return OnnxTensor.createTensor(env, FloatBuffer.wrap(rgb), shape).use { input ->
            session.run(mapOf(session.inputNames.single() to input)).use { output ->
                List(output.size()) { index ->
                    val buffer = (output[index] as OnnxTensor).floatBuffer
                    FloatArray(buffer.remaining()).also { buffer.get(it) }
                }
            }
        }
    }

    private data class Detection(val confidence: Float, val box: RectF, val points: FloatArray)

    private fun detect(out: List<FloatArray>, scale: Float): FloatArray {
        val candidates = mutableListOf<Detection>()
        for ((level, stride) in listOf(8, 16, 32).withIndex()) {
            val width = SIDE / stride
            val boxes = out[level + 3]
            val points = out[level + 6]
            for ((i, score) in out[level].withIndex()) {
                if (score < 0.55f) continue
                val x = (i / 2 % width).toFloat()
                val y = (i / 2 / width).toFloat()
                val step = stride / scale
                val box = RectF(
                    (x - boxes[4*i]) * step, (y - boxes[4*i+1]) * step,
                    (x + boxes[4*i+2]) * step, (y + boxes[4*i+3]) * step
                )
                candidates += Detection(score, box, FloatArray(10) { j ->
                    (points[10*i+j] + if (j % 2 == 0) x else y) * step
                })
            }
        }
        val best = candidates.maxByOrNull { it.confidence } ?: throw FaceCaptureError()
        if (best.box.width() < 60f) throw FaceCaptureError()
        // Suppress duplicate detections of the same face. Reject any second face.
        for (other in candidates) {
            val overlap = RectF()
            if (!overlap.setIntersect(best.box, other.box)) throw FaceCaptureError()
            val intersection = overlap.width() * overlap.height()
            val union = best.box.width() * best.box.height() +
                other.box.width() * other.box.height() - intersection
            if (intersection < 0.4f * union) throw FaceCaptureError()
        }
        return best.points
    }

    // Least-squares similarity transform, without reflection.
    private fun alignment(points: FloatArray): Matrix {
        fun mean(data: FloatArray, offset: Int) = (0..4).map { data[2 * it + offset] }.average().toFloat()
        val x = mean(points, 0)
        val y = mean(points, 1)
        val u = mean(reference, 0)
        val v = mean(reference, 1)
        var a = 0f
        var b = 0f
        var norm = 0f
        for (i in points.indices step 2) {
            val dx = points[i] - x
            val dy = points[i + 1] - y
            val du = reference[i] - u
            val dv = reference[i + 1] - v
            a += dx * du + dy * dv
            b += dx * dv - dy * du
            norm += dx * dx + dy * dy
        }
        if (norm < 1f) throw FaceCaptureError()
        a /= norm
        b /= norm
        return Matrix().apply {
            setValues(floatArrayOf(a, -b, u - a*x + b*y, b, a, v - b*x - a*y, 0f, 0f, 1f))
        }
    }
}
