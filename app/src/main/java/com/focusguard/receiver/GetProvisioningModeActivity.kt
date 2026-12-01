package com.focusguard.receiver

import android.app.Activity
import android.app.admin.DevicePolicyManager
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.util.Log

class GetProvisioningModeActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val resultIntent = Intent()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            resultIntent.putExtra(
                DevicePolicyManager.EXTRA_PROVISIONING_MODE,
                DevicePolicyManager.PROVISIONING_MODE_FULLY_MANAGED_DEVICE
            )
        }
        Log.i("FocusGuard_QRProv", "GetProvisioningModeActivity returning FULLY_MANAGED_DEVICE")
        setResult(RESULT_OK, resultIntent)
        finish()
    }
}
