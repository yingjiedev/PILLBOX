package com.pillbox.app.reminder

import com.pillbox.core.model.reminder.PermissionState

/** 是否已获得通知权限。 */
fun PermissionState.isGranted(): Boolean = this == PermissionState.GRANTED
