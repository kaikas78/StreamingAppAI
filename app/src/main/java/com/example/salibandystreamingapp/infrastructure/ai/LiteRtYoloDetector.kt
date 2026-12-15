package com.example.salibandystreamingapp.infrastructure.ai

import android.content.Context
import android.util.Log
import com.example.salibandystreamingapp.domain.panorama.AnalysisFrame
import com.example.salibandystreamingapp.domain.panorama.Detection
import com.example.salibandystreamingapp.domain.panorama.DetectionKind
import com.example.salibandystreamingapp.domain.port.outbound.ObjectDetectorPort
import dagger.hilt.android.qualifiers.ApplicationContext
import org.tensorflow.lite.DataType
import org.tensorflow.lite.Interpreter
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

private const val TAG = "YoloDetector"

/**
 * Optional on-device detector for people and the ball, running an Ultralytics
 * YOLO (v8 / 11) model exported with `yolo export model=yolo11n.pt format=tflite`
 * (float32 or float16 weights, float32 input).
 *
 * Drop the model into `app/src/main/assets/models/detector.tflite`. Class names go
 * one per line in `detector_labels.txt`; without it a COCO model is assumed
 * (0 = person, 32 = sports ball). A custom floorball model should name its classes
 * `player`/`person` and `ball`. With no model file, [isAvailable] is false and the
 * app follows motion only.
 *
 * The panorama is much wider than tall, so it's cut into square tiles (side = the
 * frame height, slightly overlapping), each resized to the model input. Boxes are
 * mapped back to panorama coordinates and de-duplicated with NMS.
 */
@Singleton
class LiteRtYoloDetector @Inject constructor(
    @ApplicationContext private val context: Context,
) : ObjectDetectorPort {

    private var interpreter: Interpreter? = null
    private var loaded = false
    private var inputSize = 640
    private var personClass = -1
    private var ballClass = -1
    private var numClasses = 0
    private var numCandidates = 0
    /** true: output is [1, 4+nc, N]; false: [1, N, 4+nc]. */
    private var channelsFirst = true
    private var inputBuffer: ByteBuffer? = null
    private var output: Array<Array<FloatArray>>? = null

    override val isAvailable: Boolean
        get() {
            ensureLoaded()
            return interpreter != null && (personClass >= 0 || ballClass >= 0)
        }

    @Synchronized
    override fun detect(frame: AnalysisFrame): List<Detection> {
        ensureLoaded()
        val interp = interpreter ?: return emptyList()
        val input = inputBuffer ?: return emptyList()
        val out = output ?: return emptyList()
        if (frame.width <= 0 || frame.height <= 0) return emptyList()

        val tile = min(frame.height, frame.width)
        val count = max(1, ceil(frame.width.toFloat() / tile).toInt())
        val step = if (count > 1) (frame.width - tile).toFloat() / (count - 1) else 0f

        val all = ArrayList<Detection>()
        for (t in 0 until count) {
            val x0 = (t * step).toInt()
            fillInput(frame, x0, tile, input)
            try {
                interp.run(input, out)
            } catch (e: Exception) {
                Log.w(TAG, "Inference failed", e)
                return emptyList()
            }
            parse(out[0], x0, tile, frame, all)
        }
        return nms(all.filter { it.kind == DetectionKind.PERSON }) + nms(all.filter { it.kind == DetectionKind.BALL })
    }

    // ── internals ────────────────────────────────────────────────────────

    @Synchronized
    private fun ensureLoaded() {
        if (loaded) return
        loaded = true
        val bytes = try {
            context.assets.open(MODEL_PATH).use { it.readBytes() }
        } catch (_: Exception) {
            Log.i(TAG, "No $MODEL_PATH in assets — AI detection off, motion-only following")
            return
        }
        try {
            val model = ByteBuffer.allocateDirect(bytes.size).order(ByteOrder.nativeOrder()).apply { put(bytes); rewind() }
            val interp = Interpreter(model, Interpreter.Options().apply { setNumThreads(4) })
            val inT = interp.getInputTensor(0)
            if (inT.dataType() != DataType.FLOAT32) {
                Log.w(TAG, "Only float32-input models are supported (got ${inT.dataType()})")
                interp.close(); return
            }
            val inShape = inT.shape()            // [1, H, W, 3]
            inputSize = inShape[1]
            val outShape = interp.getOutputTensor(0).shape()   // [1, 4+nc, N] or [1, N, 4+nc]
            channelsFirst = outShape[1] < outShape[2]
            val channels = if (channelsFirst) outShape[1] else outShape[2]
            numCandidates = if (channelsFirst) outShape[2] else outShape[1]
            numClasses = channels - 4

            val labels = runCatching {
                context.assets.open(LABELS_PATH).bufferedReader().readLines().map { it.trim().lowercase() }
            }.getOrNull()
            if (labels != null) {
                personClass = labels.indexOfFirst { it == "person" || it == "player" }
                ballClass = labels.indexOfFirst { it == "ball" || it == "sports ball" || it == "floorball" }
            } else if (numClasses == 80) {
                personClass = 0; ballClass = 32   // COCO
            }

            inputBuffer = ByteBuffer.allocateDirect(inputSize * inputSize * 3 * 4).order(ByteOrder.nativeOrder())
            output = Array(1) { Array(outShape[1]) { FloatArray(outShape[2]) } }
            interpreter = interp
            Log.i(TAG, "Loaded detector: input $inputSize, classes $numClasses, person=$personClass ball=$ballClass")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to load detector", e)
            interpreter = null
        }
    }

    /** Nearest-neighbour resize of a [tile]×[tile] square at x0 into the model input (RGB float 0..1). */
    private fun fillInput(frame: AnalysisFrame, x0: Int, tile: Int, buf: ByteBuffer) {
        buf.rewind()
        val px = frame.rgba
        val w = frame.width
        val s = inputSize
        for (y in 0 until s) {
            val sy = (y * tile / s).coerceAtMost(frame.height - 1)
            val rowBase = sy * w
            for (x in 0 until s) {
                val sx = (x0 + x * tile / s).coerceAtMost(w - 1)
                val o = (rowBase + sx) * 4
                buf.putFloat((px[o].toInt() and 0xFF) / 255f)
                buf.putFloat((px[o + 1].toInt() and 0xFF) / 255f)
                buf.putFloat((px[o + 2].toInt() and 0xFF) / 255f)
            }
        }
        buf.rewind()
    }

    private fun parse(o: Array<FloatArray>, x0: Int, tile: Int, frame: AnalysisFrame, into: MutableList<Detection>) {
        fun v(channel: Int, i: Int): Float = if (channelsFirst) o[channel][i] else o[i][channel]

        // Ultralytics exports normalised xywh in recent versions, pixels in older ones.
        var maxCoord = 0f
        for (i in 0 until min(numCandidates, 64)) maxCoord = max(maxCoord, v(0, i))
        val scale = if (maxCoord > 2f) 1f / inputSize else 1f

        for (i in 0 until numCandidates) {
            var bestCls = -1
            var best = 0f
            for (c in 0 until numClasses) {
                if (c != personClass && c != ballClass) continue
                val sc = v(4 + c, i)
                if (sc > best) { best = sc; bestCls = c }
            }
            if (bestCls < 0 || best < MIN_SCORE) continue
            val cx = v(0, i) * scale; val cy = v(1, i) * scale
            val bw = v(2, i) * scale; val bh = v(3, i) * scale
            into += Detection(
                kind = if (bestCls == ballClass) DetectionKind.BALL else DetectionKind.PERSON,
                confidence = best,
                centerX = (x0 + cx * tile) / frame.width,
                centerY = cy * tile / frame.height,
                width = bw * tile / frame.width,
                height = bh * tile / frame.height,
            )
        }
    }

    private fun nms(dets: List<Detection>): List<Detection> {
        val sorted = dets.sortedByDescending { it.confidence }
        val kept = ArrayList<Detection>()
        for (d in sorted) {
            if (kept.none { iou(it, d) > 0.5f }) kept += d
            if (kept.size >= 60) break
        }
        return kept
    }

    private fun iou(a: Detection, b: Detection): Float {
        val l = max(a.centerX - a.width / 2, b.centerX - b.width / 2)
        val r = min(a.centerX + a.width / 2, b.centerX + b.width / 2)
        val t = max(a.centerY - a.height / 2, b.centerY - b.height / 2)
        val bt = min(a.centerY + a.height / 2, b.centerY + b.height / 2)
        val inter = max(0f, r - l) * max(0f, bt - t)
        val union = a.width * a.height + b.width * b.height - inter
        return if (union <= 0f) 0f else inter / union
    }

    private companion object {
        const val MODEL_PATH = "models/detector.tflite"
        const val LABELS_PATH = "models/detector_labels.txt"
        const val MIN_SCORE = 0.25f
    }
}
