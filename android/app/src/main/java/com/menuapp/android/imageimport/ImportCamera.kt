package com.menuapp.android.imageimport

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import java.io.IOException

@Composable
internal fun ImportCamera(vm: ImportViewModel, sessionId: String, replacement: String?, busy: Boolean) {
    val context = LocalContext.current
    val activity = context.findActivity()
    val owner = LocalLifecycleOwner.current
    val preferences = remember { context.getSharedPreferences("camera-permission", Context.MODE_PRIVATE) }
    fun granted() = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
    var allowed by remember { mutableStateOf(granted()) }
    var asked by remember { mutableStateOf(preferences.getBoolean("asked", false)) }
    var canAsk by remember { mutableStateOf(true) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { value ->
        allowed = value
        canAsk = activity?.let { ActivityCompat.shouldShowRequestPermissionRationale(it, Manifest.permission.CAMERA) } == true
    }
    LaunchedEffect(Unit) {
        if (!allowed && !asked) {
            asked = true
            preferences.edit().putBoolean("asked", true).apply()
            permission.launch(Manifest.permission.CAMERA)
        } else if (!allowed) {
            canAsk = activity?.let { ActivityCompat.shouldShowRequestPermissionRationale(it, Manifest.permission.CAMERA) } == true
        }
    }
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) allowed = granted()
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    if (!allowed) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("拍摄菜单需要相机权限。也可以返回并从相册导入。", modifier = Modifier.testTag("camera-denied"))
            if (canAsk) {
                Button(onClick = { permission.launch(Manifest.permission.CAMERA) }, modifier = Modifier.testTag("camera-allow")) {
                    Text("允许相机")
                }
            } else {
                Button(onClick = {
                    context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")))
                }, modifier = Modifier.testTag("camera-settings")) { Text("打开系统设置") }
            }
        }
    } else {
        val view = remember { PreviewView(context).apply { implementationMode = PreviewView.ImplementationMode.COMPATIBLE } }
        var camera by remember { mutableStateOf<ImageCapture?>(null) }
        var activeCapture by remember { mutableStateOf(false) }
        var error by remember { mutableStateOf<String?>(null) }
        var acceptsCapture by remember { mutableStateOf(true) }
        val executor = remember { ContextCompat.getMainExecutor(context) }
        DisposableEffect(owner, view) {
            acceptsCapture = true
            var live = true
            var bound: ProcessCameraProvider? = null
            var previewUse: Preview? = null
            var photoUse: ImageCapture? = null
            val provider = ProcessCameraProvider.getInstance(context)
            provider.addListener({
                if (live) {
                    try {
                        val current = provider.get()
                        val preview = Preview.Builder().build().also { it.setSurfaceProvider(view.surfaceProvider) }
                        val photo = ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY).build()
                        val lens = if (current.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA)) CameraSelector.DEFAULT_BACK_CAMERA
                            else CameraSelector.DEFAULT_FRONT_CAMERA
                        current.bindToLifecycle(owner, lens, preview, photo)
                        bound = current
                        previewUse = preview
                        photoUse = photo
                        camera = photo
                    } catch (_: Exception) {
                        error = "相机无法启动，可返回并从相册选择。"
                    }
                }
            }, executor)
            onDispose {
                live = false
                acceptsCapture = false
                val useCases = listOfNotNull(previewUse, photoUse)
                if (useCases.isNotEmpty()) bound?.unbind(*useCases.toTypedArray())
            }
        }
        Column(Modifier.fillMaxSize().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            AndroidView(factory = { view }, modifier = Modifier.fillMaxWidth().weight(1f))
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Button(enabled = camera != null && !activeCapture && !busy, modifier = Modifier.testTag("shutter"), onClick = {
                try {
                    val capture = requireNotNull(camera)
                    view.display?.let { capture.targetRotation = it.rotation }
                    val file = vm.cameraFile()
                    activeCapture = true
                    capture.takePicture(ImageCapture.OutputFileOptions.Builder(file).build(), executor,
                        object : ImageCapture.OnImageSavedCallback {
                            override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                                activeCapture = false
                                if (acceptsCapture) vm.addCamera(file, sessionId, replacement) else file.delete()
                            }
                            override fun onError(exception: ImageCaptureException) {
                                file.delete()
                                activeCapture = false
                                error = "拍摄失败，请重试。"
                            }
                        })
                } catch (_: IOException) {
                    error = "设备存储空间不足或不可写。"
                }
            }) { Text("拍摄") }
        }
    }
}

private fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
