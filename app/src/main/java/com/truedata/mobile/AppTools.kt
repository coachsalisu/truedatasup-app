package com.truedata.mobile

import android.app.Activity
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Environment
import android.print.PrintAttributes
import android.print.PrintManager
import android.provider.MediaStore
import android.util.Base64
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.core.content.FileProvider
import java.io.File

/**
 * Printing, saving and sharing for the website inside the app (Nov 2026).
 * A normal WebView can't run window.print(), save blob/data pictures or share
 * picture files - these helpers do it with Android's own print menu, Gallery
 * and share sheet. Called from WebAppInterface (window.Android.* in the site).
 */
object AppTools {

    // Keep the hidden print page alive until Android has finished printing.
    private var printView: WebView? = null

    private fun decode(b64: String): ByteArray {
        val clean = if (b64.contains(",")) b64.substringAfter(",") else b64
        return Base64.decode(clean, Base64.DEFAULT)
    }

    private fun safeName(name: String): String {
        val n = name.replace(Regex("[^A-Za-z0-9._-]"), "_").take(80)
        return if (n.lowercase().endsWith(".png")) n else "$n.png"
    }

    /** Load a page of our site off-screen, then open the phone's print menu (Print / Save as PDF). */
    fun printUrl(activity: Activity, url: String, jobName: String) {
        val wv = WebView(activity)
        wv.settings.javaScriptEnabled = true
        wv.settings.domStorageEnabled = true
        var done = false
        wv.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView, u: String) {
                if (done) return
                done = true
                // give pictures and drawn cards a moment to appear
                view.postDelayed({ startPrint(activity, view, jobName) }, 900)
            }
        }
        printView = wv
        wv.loadUrl(url)
        Toast.makeText(activity, "Preparing to print...", Toast.LENGTH_SHORT).show()
    }

    /** Print a small piece of HTML (e.g. the thermal receipt picture). */
    fun printHtml(activity: Activity, html: String, jobName: String) {
        val wv = WebView(activity)
        var done = false
        wv.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView, u: String) {
                if (done) return
                done = true
                view.postDelayed({ startPrint(activity, view, jobName) }, 500)
            }
        }
        printView = wv
        wv.loadDataWithBaseURL("https://truedata.com.ng/", html, "text/html", "utf-8", null)
    }

    private fun startPrint(activity: Activity, view: WebView, jobName: String) {
        try {
            val pm = activity.getSystemService(Context.PRINT_SERVICE) as PrintManager
            pm.print(jobName, view.createPrintDocumentAdapter(jobName), PrintAttributes.Builder().build())
        } catch (e: Throwable) {
            Toast.makeText(activity, "Printing is not available on this phone", Toast.LENGTH_LONG).show()
        }
    }

    /** Save a PNG picture into the Gallery (Pictures/TrueData). Returns true when saved. */
    fun saveImage(activity: Activity, b64: String, fileName: String): Boolean {
        return try {
            val bytes = decode(b64)
            val name = safeName(fileName)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, name)
                    put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                    put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/TrueData")
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
                val resolver = activity.contentResolver
                val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return false
                resolver.openOutputStream(uri)?.use { it.write(bytes) }
                values.clear()
                values.put(MediaStore.Images.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                Toast.makeText(activity, "Saved to Gallery (Pictures/TrueData)", Toast.LENGTH_LONG).show()
                true
            } else {
                // Older Android: open the share menu so the picture can be saved or sent.
                shareImage(activity, b64, fileName, "")
                true
            }
        } catch (e: Throwable) {
            Toast.makeText(activity, "Could not save the picture", Toast.LENGTH_SHORT).show()
            false
        }
    }

    /** Share a PNG picture (WhatsApp, Bluetooth, Gallery, print shop...). */
    fun shareImage(activity: Activity, b64: String, fileName: String, text: String) {
        try {
            val dir = File(activity.cacheDir, "shared")
            dir.mkdirs()
            val file = File(dir, safeName(fileName))
            file.writeBytes(decode(b64))
            val uri = FileProvider.getUriForFile(activity, activity.packageName + ".fileprovider", file)
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "image/png"
                putExtra(Intent.EXTRA_STREAM, uri)
                if (text.isNotBlank()) putExtra(Intent.EXTRA_TEXT, text)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            activity.startActivity(Intent.createChooser(send, "Share picture"))
        } catch (e: Throwable) {
            Toast.makeText(activity, "Could not share the picture", Toast.LENGTH_SHORT).show()
        }
    }
}
