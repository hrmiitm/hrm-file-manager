package com.hrm.filemanager.remote

import android.media.projection.MediaProjectionConfig
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts

/** An invisible screen that lets Android ask whether this app may see the phone's screen. */
class ConsentActivity : ComponentActivity() {

    private val question = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val data = result.data
        if (result.resultCode == RESULT_OK && data != null) RemoteService.startCapture(this, result.resultCode, data)
        else RemoteService.onConsentRefused()
        finish()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState != null) return // Android is asking already.
        RemoteService.engine()?.setConsentShowing(true)
        val manager = getSystemService(MediaProjectionManager::class.java)
        question.launch(
            if (Build.VERSION.SDK_INT >= 34) manager.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay())
            else manager.createScreenCaptureIntent()
        )
    }

    override fun onDestroy() {
        if (isFinishing) RemoteService.engine()?.setConsentShowing(false)
        super.onDestroy()
    }
}
