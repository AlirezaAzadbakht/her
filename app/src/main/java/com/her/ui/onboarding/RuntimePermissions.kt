package com.her.ui.onboarding

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat

object RuntimePermissions {
    fun calendar(): Array<String> = arrayOf(
        Manifest.permission.READ_CALENDAR,
        Manifest.permission.WRITE_CALENDAR,
    )

    fun hasCalendar(context: Context): Boolean =
        calendar().all { permission ->
            ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
        }

    fun calendarGranted(result: Map<String, Boolean>): Boolean =
        calendar().all { result[it] == true }
}

/**
 * Asks once, after her first reply has landed, to show notifications, so reminders and her morning note can reach them.
 * Calendar and contacts are not asked up front: they are switched on in Settings, which asks then, and she says
 * so when a request needs them. [onFinished] runs once the ask is done or not needed.
 */
@Composable
fun RequestNotificationsAfterFirstReply(asked: Boolean, ready: Boolean, onFinished: () -> Unit) {
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { onFinished() }
    LaunchedEffect(asked, ready) {
        if (asked || !ready) return@LaunchedEffect
        if (Build.VERSION.SDK_INT >= 33) launcher.launch(Manifest.permission.POST_NOTIFICATIONS) else onFinished()
    }
}

/** After a refusal with no rationale left to show, Android stops showing the prompt: only its settings can allow it. */
private fun isBlocked(activity: Activity?, permission: String): Boolean =
    activity != null && !ActivityCompat.shouldShowRequestPermissionRationale(activity, permission)

/** Asks for read access to contacts, or runs [onGranted] straight away when it is already allowed. */
@Composable
fun rememberContactsPermissionRequester(onBlocked: () -> Unit = {}, onGranted: () -> Unit): () -> Unit {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) onGranted() else if (isBlocked(activity, Manifest.permission.READ_CONTACTS)) onBlocked()
    }
    return {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED) {
            onGranted()
        } else {
            launcher.launch(Manifest.permission.READ_CONTACTS)
        }
    }
}

/**
 * Asks for precise location, or with [background] for "Allow all the time" (Android 11+ opens its settings page for
 * that). Runs [onDone] after the answer either way, so the caller can re-check what was granted.
 */
@Composable
fun rememberLocationPermissionRequester(background: Boolean = false, onBlocked: () -> Unit = {}, onDone: () -> Unit): () -> Unit {
    val activity = LocalActivity.current
    val wanted = if (background) arrayOf(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
    else arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        if (result[wanted.first()] != true && isBlocked(activity, wanted.first())) onBlocked()
        onDone()
    }
    return { launcher.launch(wanted) }
}

@Composable
fun rememberCalendarPermissionRequester(
    onBlocked: () -> Unit = {},
    onGranted: () -> Unit,
): () -> Unit {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { result ->
        if (RuntimePermissions.calendarGranted(result)) {
            onGranted()
        } else if (isBlocked(activity, Manifest.permission.READ_CALENDAR)) {
            onBlocked()
        }
    }
    return {
        if (RuntimePermissions.hasCalendar(context)) {
            onGranted()
        } else {
            launcher.launch(RuntimePermissions.calendar())
        }
    }
}
