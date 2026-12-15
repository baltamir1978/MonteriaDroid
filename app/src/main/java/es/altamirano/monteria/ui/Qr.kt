package es.altamirano.monteria.ui

import android.graphics.Bitmap
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import androidx.core.graphics.createBitmap
import androidx.core.graphics.set

import es.altamirano.monteria.core.Codigo

/** El QR de una montería (lleva [Codigo.texto]). */
object Qr {
    fun imagen(codigo: String, lado: Int = 512): Bitmap {
        val m = QRCodeWriter().encode(Codigo.texto(codigo), BarcodeFormat.QR_CODE, lado, lado, mapOf(EncodeHintType.MARGIN to 1))
        val bmp = createBitmap(lado, lado)
        for (y in 0 until lado) for (x in 0 until lado) bmp[x, y] = if (m[x, y]) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
        return bmp
    }
}
