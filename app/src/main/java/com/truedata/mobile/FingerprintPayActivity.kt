package com.truedata.mobile

import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity

class FingerprintPayActivity : AppCompatActivity() {

    companion object {
        @Volatile var active = false
        private const val RC = 7001
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        active = true
        if (savedInstanceState != null) return
        try {
            startActivityForResult(Intent(this, LockActivity::class.java).putExtra("pay", true), RC)
            overridePendingTransition(0, 0)
        } catch (e: Throwable) {
            setResult(RESULT_CANCELED)
            finish()
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == RC) {
            setResult(resultCode, data)
            finish()
            overridePendingTransition(0, 0)
        }
    }

    override fun onDestroy() {
        active = false
        super.onDestroy()
    }
}
