    @JavascriptInterface
    fun canPickContact(): Boolean = true

    @JavascriptInterface
    fun pickContact(callback: String) {
        if (!Regex("^[A-Za-z_][A-Za-z0-9_]{0,40}$").matches(callback)) return
        val activity = context as? Activity ?: return
        activity.runOnUiThread {
            if (ContactPickActivity.active) return@runOnUiThread
            ContactPickActivity.onPicked = { number ->
                val clean = number?.replace(Regex("[^0-9+]"), "")
                val js = if (clean.isNullOrEmpty()) "null" else "\"" + clean + "\""
                webView?.let { w ->
                    w.post { w.evaluateJavascript("window.$callback && window.$callback($js);", null) }
                }
            }
            try {
                activity.startActivity(android.content.Intent(activity, ContactPickActivity::class.java))
                activity.overridePendingTransition(0, 0)
            } catch (e: Throwable) {
                ContactPickActivity.onPicked = null
            }
        }
    }

    @JavascriptInterface
    fun canReview(): Boolean = true

    @JavascriptInterface
    fun requestReview() {
        val activity = context as? Activity ?: return
        activity.runOnUiThread {
            try {
                val manager = com.google.android.play.core.review.ReviewManagerFactory.create(activity)
                manager.requestReviewFlow().addOnCompleteListener { task ->
                    if (task.isSuccessful) {
                        try { manager.launchReviewFlow(activity, task.result) } catch (_: Throwable) { }
                    }
                }
            } catch (_: Throwable) { }
        }
    }

    @JavascriptInterface
    fun openRateUs() {
        val activity = context as? Activity ?: return
        activity.runOnUiThread {
            val pkg = activity.packageName
            try {
                activity.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW,
                    android.net.Uri.parse("market://details?id=$pkg")).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (_: Throwable) {
                try {
                    activity.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW,
                        android.net.Uri.parse("https://play.google.com/store/apps/details?id=$pkg")))
                } catch (_: Throwable) { }
            }
        }
    }
}
