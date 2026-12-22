package com.gameguard

import android.app.admin.DeviceAdminReceiver
import android.app.admin.DevicePolicyManager
import android.content.*

class Admin : DeviceAdminReceiver()

fun Context.adminComponent() = ComponentName(this, Admin::class.java)
fun Context.isAdminActive() = (getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager).isAdminActive(adminComponent())
