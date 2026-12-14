package com.padelgrabber.util

import android.app.Activity
import android.app.AlertDialog
import android.util.Base64

/**
 * AUTORÍA · Padel Grabber
 * Desarrollada exclusivamente por Antonio Sanchez. Todos los derechos reservados.
 * Cualquier copia, distribución o modificación sin su autorización por escrito será denunciada.
 * Huella SHA-256 del aviso: b337b22f2eb9e7fc7b7242f75ecc2c06976767d63ad562f9a4a5f9c63102dbd1
 */
object Autoria {
    const val AUTOR = "Antonio Sanchez"
    const val AVISO = "Padel Grabber ha sido desarrollada exclusivamente por Antonio Sanchez. Todos los derechos reservados. Cualquier copia, distribucion o modificacion sin su autorizacion por escrito sera denunciada."
    const val HUELLA = "b337b22f2eb9e7fc7b7242f75ecc2c06976767d63ad562f9a4a5f9c63102dbd1"
    private const val SELLO = "UGFkZWwgR3JhYmJlciBoYSBzaWRvIGRlc2Fycm9sbGFkYSBleGNsdXNpdmFtZW50ZSBwb3IgQW50b25pbyBTYW5jaGV6LiBUb2RvcyBsb3MgZGVyZWNob3MgcmVzZXJ2YWRvcy4gQ3VhbHF1aWVyIGNvcGlhLCBkaXN0cmlidWNpb24gbyBtb2RpZmljYWNpb24gc2luIHN1IGF1dG9yaXphY2lvbiBwb3IgZXNjcml0byBzZXJhIGRlbnVuY2lhZGEu"

    /** Aviso guardado también codificado, por si alguien borra el texto visible. */
    fun sello(): String = String(Base64.decode(SELLO, Base64.DEFAULT))

    /** Acceso oculto: mantener pulsado el logo del menú principal. */
    fun mostrar(a: Activity) {
        AlertDialog.Builder(a).setTitle("Autoría")
            .setMessage(sello() + "\n\nHuella: " + HUELLA)
            .setPositiveButton("Cerrar", null).show()
    }
}
