package com.truedata.mobile

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.provider.ContactsContract
import android.widget.Toast

class ContactPickActivity : Activity() {

    companion object {
        @Volatile var active = false
        var onPicked: ((String?) -> Unit)? = null
        private const val PICK = 2001
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        active = true
        if (savedInstanceState != null) return
        try {
            val i = Intent(Intent.ACTION_PICK, ContactsContract.CommonDataKinds.Phone.CONTENT_URI)
            startActivityForResult(i, PICK)
        } catch (e: Throwable) {
            Toast.makeText(this, "Could not open your contacts", Toast.LENGTH_SHORT).show()
            done(null)
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != PICK) return
        var number: String? = null
        try {
            val uri = data?.data
            if (resultCode == RESULT_OK && uri != null) {
                contentResolver.query(
                    uri,
                    arrayOf(ContactsContract.CommonDataKinds.Phone.NUMBER),
                    null, null, null
                )?.use { c ->
                    if (c.moveToFirst()) number = c.getString(0)
                }
            }
        } catch (e: Throwable) {
            Toast.makeText(this, "Could not read that contact", Toast.LENGTH_SHORT).show()
        }
        done(number)
    }

    private fun done(number: String?) {
        val cb = onPicked
        onPicked = null
        try { cb?.invoke(number) } catch (_: Throwable) { }
        finish()
        overridePendingTransition(0, 0)
        active = false
    }

    override fun onDestroy() {
        super.onDestroy()
        active = false
    }
}
