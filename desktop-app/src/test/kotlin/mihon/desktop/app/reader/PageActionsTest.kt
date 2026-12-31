package mihon.desktop.app.reader

import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO

class PageActionsTest {
    @Test
    fun `an interrupted save keeps the original file`(@org.junit.jupiter.api.io.TempDir dir: java.io.File) {
        val output = dir.resolve("existing.png").apply { writeText("old") }
        io.kotest.assertions.throwables.shouldThrow<java.io.IOException> {
            PageActions.save(output) { throw java.io.IOException("read failed") }
        }
        output.readText() shouldBe "old"
        dir.list()!!.size shouldBe 1
        PageActions.save(output) { "new".byteInputStream() }
        output.readText() shouldBe "new"
    }

    private fun image(format: String): ByteArray = ByteArrayOutputStream().also {
        ImageIO.write(BufferedImage(30, 40, BufferedImage.TYPE_INT_RGB), format, it)
    }.toByteArray()

    @Test
    fun `any page image becomes a PNG the clipboard can take`() {
        ImageIO.read(PageActions.toPng(image("jpg")).inputStream()).shouldNotBeNull().height shouldBe 40
    }

    @Test
    fun `the saved file keeps the image's real format`() {
        PageActions.extensionOf(image("png")) shouldBe "png"
        PageActions.extensionOf(image("jpg")) shouldBe "jpg"
        PageActions.extensionOf("?".toByteArray()) shouldBe "png"
    }
}
