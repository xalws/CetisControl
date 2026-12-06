package com.cetisasiste.data

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import android.util.Log
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import java.io.ByteArrayOutputStream

object FotoRepo {
    private val db get() = FirebaseFirestore.getInstance()
    private val memoria = HashMap<String, Bitmap>()

    private fun ref(id: String) =
        db.collection("alumnos").document(id).collection("foto").document("perfil")

    // Recorta al centro en cuadrado
    fun cuadrada(src: Bitmap, lado: Int = 320): Bitmap {
        val s = minOf(src.width, src.height)
        val recorte = Bitmap.createBitmap(src, (src.width - s) / 2, (src.height - s) / 2, s, s)
        return if (s > lado) Bitmap.createScaledBitmap(recorte, lado, lado, true) else recorte
    }

    fun guardar(id: String, foto: Bitmap, ok: () -> Unit, error: (String) -> Unit) {
        val salida = ByteArrayOutputStream()
        foto.compress(Bitmap.CompressFormat.JPEG, 70, salida)
        val b64 = Base64.encodeToString(salida.toByteArray(), Base64.NO_WRAP)
        ref(id).set(mapOf("b64" to b64, "actualizadoEn" to FieldValue.serverTimestamp()))
            .addOnSuccessListener { memoria[id] = foto; ok() }
            .addOnFailureListener { error(it.localizedMessage ?: "No se pudo guardar la foto") }
    }

    fun existe(id: String, cb: (Boolean?) -> Unit) {
        ref(id).get()
            .addOnSuccessListener { cb(it.exists()) }
            .addOnFailureListener { Log.e("Foto", "existe: ${it.message}"); cb(null) }
    }

    fun cargar(id: String, cb: (Bitmap?) -> Unit) {
        memoria[id]?.let { return cb(it) }
        ref(id).get()
            .addOnSuccessListener { d ->
                val b64 = d.getString("b64")
                val bmp = b64?.let {
                    runCatching {
                        val bytes = Base64.decode(it, Base64.DEFAULT)
                        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                    }.getOrNull()
                }
                if (bmp != null) memoria[id] = bmp
                cb(bmp)
            }
            .addOnFailureListener { Log.e("Foto", "cargar: ${it.message}"); cb(null) }
    }

    fun limpiarMemoria() = memoria.clear()
}