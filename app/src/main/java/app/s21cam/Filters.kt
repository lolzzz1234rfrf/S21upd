package app.s21cam

import android.graphics.*
import androidx.exifinterface.media.ExifInterface
import java.io.ByteArrayOutputStream
import java.io.File

/** Filtros inspirados nos do iPhone (aproximação com matrizes de cor, não são idênticos). */
object Filters {
    class F(val name: String, val matrix: ColorMatrix?)

    private fun sat(s: Float) = ColorMatrix().apply { setSaturation(s) }

    private fun con(c: Float, b: Float = 0f): ColorMatrix {
        val t = 128f * (1f - c) + b
        return ColorMatrix(floatArrayOf(
            c, 0f, 0f, 0f, t,
            0f, c, 0f, 0f, t,
            0f, 0f, c, 0f, t,
            0f, 0f, 0f, 1f, 0f
        ))
    }

    private fun tint(r: Float, g: Float, b: Float) = ColorMatrix(floatArrayOf(
        r, 0f, 0f, 0f, 0f,
        0f, g, 0f, 0f, 0f,
        0f, 0f, b, 0f, 0f,
        0f, 0f, 0f, 1f, 0f
    ))

    private fun mix(vararg ms: ColorMatrix) = ColorMatrix().apply { ms.forEach { postConcat(it) } }

    private val warm = tint(1.08f, 1f, 0.92f)
    private val cool = tint(0.93f, 1f, 1.08f)

    val all: List<F> = listOf(
        F("Original", null),
        F("Vívido", mix(sat(1.35f), con(1.1f))),
        F("Vívido Quente", mix(sat(1.35f), con(1.1f), warm)),
        F("Vívido Frio", mix(sat(1.35f), con(1.1f), cool)),
        F("Dramático", mix(sat(0.8f), con(1.35f, -12f))),
        F("Dramático Quente", mix(sat(0.8f), con(1.35f, -12f), warm)),
        F("Dramático Frio", mix(sat(0.8f), con(1.35f, -12f), cool)),
        F("Mono", sat(0f)),
        F("Prateado", mix(sat(0f), con(0.9f, 18f), tint(0.97f, 1f, 1.03f))),
        F("Noir", mix(sat(0f), con(1.5f, -20f)))
    )

    /** Devolve os bytes do JPEG já com o filtro aplicado (Original mantém o arquivo intacto). */
    fun render(file: File, idx: Int): ByteArray {
        val m = all[idx].matrix ?: return file.readBytes()
        val orient = ExifInterface(file.absolutePath)
            .getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        val src = BitmapFactory.decodeFile(file.absolutePath)
        val rot = Matrix().apply {
            when (orient) {
                ExifInterface.ORIENTATION_ROTATE_90 -> postRotate(90f)
                ExifInterface.ORIENTATION_ROTATE_180 -> postRotate(180f)
                ExifInterface.ORIENTATION_ROTATE_270 -> postRotate(270f)
            }
        }
        val upright = Bitmap.createBitmap(src, 0, 0, src.width, src.height, rot, true)
        if (upright !== src) src.recycle()
        val out = Bitmap.createBitmap(upright.width, upright.height, Bitmap.Config.ARGB_8888)
        val paint = Paint().apply { colorFilter = ColorMatrixColorFilter(m) }
        Canvas(out).drawBitmap(upright, 0f, 0f, paint)
        upright.recycle()
        val bos = ByteArrayOutputStream()
        out.compress(Bitmap.CompressFormat.JPEG, 95, bos)
        out.recycle()
        return bos.toByteArray()
    }
}
