package eu.kanade.tachiyomi.util

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import javax.imageio.ImageIO

class ImageDecoderTest {

    @Test
    fun `decodes a valid PNG stream into a Bitmap`() {
        val out = ByteArrayOutputStream()
        val img = BufferedImage(4, 3, BufferedImage.TYPE_INT_ARGB)
        ImageIO.write(img, "png", out)

        val bitmap = ImageDecoder.decode(ByteArrayInputStream(out.toByteArray()))
        bitmap.width shouldBe 4
        bitmap.height shouldBe 3
    }

    @Test
    fun `throws IOException on invalid image bytes`() {
        shouldThrow<IOException> {
            ImageDecoder.decode(ByteArrayInputStream(byteArrayOf(1, 2, 3, 4)))
        }
    }
}
