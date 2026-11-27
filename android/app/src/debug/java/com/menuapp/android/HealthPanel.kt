package com.menuapp.android

import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

private val client = OkHttpClient.Builder()
    .callTimeout(5, TimeUnit.SECONDS)
    .followRedirects(false)
    .build()

@Composable
internal fun HealthPanel() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var loading by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<String?>(null) }

    Button(
        enabled = !loading,
        onClick = {
            loading = true
            result = null
            scope.launch {
                try {
                    result = withContext(Dispatchers.IO) {
                        val request = Request.Builder().url("http://127.0.0.1:18080/health").build()
                        client.newCall(request).execute().use { response ->
                            context.getString(R.string.health_response, response.code, response.body?.string().orEmpty())
                        }
                    }
                } catch (_: IOException) {
                    result = context.getString(R.string.health_unavailable)
                } finally {
                    loading = false
                }
            }
        },
    ) {
        Text(stringResource(R.string.check_health))
    }
    if (loading) Text(stringResource(R.string.checking_health))
    result?.let { Text(it) }
}
