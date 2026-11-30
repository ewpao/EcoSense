package com.ecosense.app.feature.monitor

import android.graphics.Bitmap
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.ecosense.app.core.model.PollutionType
import com.google.common.truth.Truth.assertWithMessage
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PollutionDemoRenderingTest {
    @Test
    fun landscapeAndPortraitViewportsPreserveTheSameArtGeometry() {
        val type = PollutionType.VIBRATION
        val original = render(type, 0.24f, 0.61f)
        val wide = render(type, 0.24f, 0.61f, width = 1000)
        val tall = render(type, 0.24f, 0.61f, height = 805)
        try {
            val reference = readStagePixels(original)
            writePreview(original, "vibration-viewport-reference.png")
            writePreview(wide, "vibration-viewport-wide.png")
            writePreview(tall, "vibration-viewport-tall.png")
            assertSameStage(reference, readStagePixels(wide, x = 140), "wide")
            assertSameStage(reference, readStagePixels(tall, y = 200), "tall")
        } finally {
            original.recycle()
            wide.recycle()
            tall.recycle()
        }
    }

    @Test
    fun everyDemoRendersAndRespondsToTimeAndInput() {
        for (type in PollutionType.entries) {
            val amount = if (type == PollutionType.LIGHT) 0.30f else 0.68f
            val base = render(type, 0.24f, amount)
            val advanced = render(type, 0.47f, amount)
            val reduced = render(type, 0.24f, 0.16f)
            val light = render(type, 0.24f, amount, dark = false)
            try {
                val reference = readStagePixels(base)
                assertWithMessage("${type.name} changes as time advances")
                    .that(changedPixels(reference, readStagePixels(advanced))).isGreaterThan(600)
                assertWithMessage("${type.name} responds to the user input")
                    .that(changedPixels(reference, readStagePixels(reduced))).isGreaterThan(600)
                writePreview(base, "${type.name.lowercase()}-dark.png")
                writePreview(light, "${type.name.lowercase()}-light.png")
            } finally {
                base.recycle()
                advanced.recycle()
                reduced.recycle()
                light.recycle()
            }
        }
    }

    private fun render(
        type: PollutionType,
        phase: Float,
        amount: Float,
        dark: Boolean = true,
        width: Int = 720,
        height: Int = 405
    ): Bitmap {
        val image = ImageBitmap(width, height)
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(image), Size(width.toFloat(), height.toFloat())) {
            drawPollutionDemo(type, phase, amount, demoPalette(type, dark))
        }
        return image.asAndroidBitmap()
    }

    private fun readStagePixels(bitmap: Bitmap, x: Int = 0, y: Int = 0): IntArray {
        return IntArray(720 * 405).also { bitmap.getPixels(it, 0, 720, x, y, 720, 405) }
    }

    private fun changedPixels(reference: IntArray, candidate: IntArray): Int {
        return reference.indices.count { reference[it] != candidate[it] }
    }

    private fun assertSameStage(reference: IntArray, candidate: IntArray, viewport: String) {
        // Translation can change the rounding of antialiased edges and shader samples.
        val significantDifferences = reference.indices.count {
            val a = reference[it]
            val b = candidate[it]
            abs((a shr 16 and 255) - (b shr 16 and 255)) > 8 ||
                abs((a shr 8 and 255) - (b shr 8 and 255)) > 8 ||
                abs((a and 255) - (b and 255)) > 8
        }
        assertWithMessage("$viewport viewport changed $significantDifferences rendered pixels")
            .that(significantDifferences).isAtMost(reference.size / 400)
    }

    private fun writePreview(bitmap: Bitmap, name: String) {
        val outputPath = System.getenv("ECOSENSE_DEMO_PREVIEW_DIR") ?: return
        val outputDir = File(outputPath)
        check(outputDir.isDirectory || outputDir.mkdirs())
        File(outputDir, name).outputStream().use { stream ->
            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream))
        }
    }
}
