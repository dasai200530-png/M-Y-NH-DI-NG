package com.tetherlut.app.ui.settings

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.google.android.gms.common.api.ApiException
import com.tetherlut.R
import com.tetherlut.app.TetherApp
import com.tetherlut.app.drive.DriveAuth
import com.tetherlut.app.drive.DriveSettings
import com.tetherlut.app.drive.SigningInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Mục "Google Drive": trạng thái đăng nhập, tự tải lên khi Lưu, số ngày tự xóa, hướng dẫn cài đặt lần đầu. */
@Composable
internal fun DriveSection(app: TetherApp) {
    val context = LocalContext.current
    val uiScope = rememberCoroutineScope()
    val signedIn by app.driveAuth.signedIn.collectAsState()
    val needsReauth by app.driveAuth.needsReauth.collectAsState()
    var settings by remember { mutableStateOf(DriveSettings()) }
    var daysText by remember { mutableStateOf("") }
    var errorRes by remember { mutableStateOf<Int?>(null) }
    var errorCode by remember { mutableStateOf("?") }
    var busy by remember { mutableStateOf(false) }
    var sha1 by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            settings = app.driveSettings.get()
            sha1 = SigningInfo.currentSha1(context)
        }
        daysText = settings.retentionDays.toString()
    }

    fun failed(e: Throwable) {
        app.log("Drive: đăng nhập lỗi ${e.javaClass.simpleName}")
        errorCode = if (e is ApiException) e.statusCode.toString() else e.javaClass.simpleName
        errorRes = if (e is ApiException && e.statusCode == DriveAuth.DEVELOPER_ERROR) {
            R.string.drive_dev_error
        } else {
            R.string.drive_sign_in_failed
        }
    }

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        busy = false
        val data = result.data
        if (result.resultCode != Activity.RESULT_OK) {
            // Hủy, hoặc Google từ chối (tài khoản chưa là Test user…): đọc mã lỗi nếu có, không im lặng.
            app.log("Drive: màn đồng ý trả về ${result.resultCode}")
            uiScope.launch {
                try {
                    if (data == null) throw IllegalStateException("cancelled")
                    app.driveAuth.completeSignIn(data)
                    errorRes = null
                } catch (e: CancellationException) {
                    throw e
                } catch (e: ApiException) {
                    failed(e)
                } catch (e: Exception) {
                    errorRes = R.string.drive_sign_in_cancelled
                }
            }
            return@rememberLauncherForActivityResult
        }
        uiScope.launch {
            try {
                app.driveAuth.completeSignIn(data)
                errorRes = null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failed(e)
            }
        }
    }

    Text(stringResource(R.string.drive_title), style = MaterialTheme.typography.titleMedium)
    Text(
        stringResource(
            when {
                signedIn -> R.string.drive_status_in
                needsReauth -> R.string.drive_status_reauth
                else -> R.string.drive_status_out
            },
        ),
    )
    errorRes?.let {
        val msg = if (it == R.string.drive_sign_in_failed) stringResource(it, errorCode) else stringResource(it)
        Text(msg, color = MaterialTheme.colorScheme.error)
    }

    if (signedIn) {
        Button(enabled = !busy, onClick = {
            app.log("UI: đăng xuất Drive")
            uiScope.launch {
                app.driveAuth.signOut()
                errorRes = null
            }
        }) { Text(stringResource(R.string.drive_sign_out)) }
        Text(stringResource(R.string.drive_sign_out_note), style = MaterialTheme.typography.bodySmall)
    } else {
        Button(enabled = !busy, onClick = {
            app.log("UI: đăng nhập Drive")
            busy = true
            errorRes = null
            uiScope.launch {
                try {
                    val pending = app.driveAuth.beginSignIn()
                    if (pending == null) {
                        busy = false
                    } else {
                        launcher.launch(IntentSenderRequest.Builder(pending.intentSender).build())
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    busy = false
                    failed(e)
                }
            }
        }) { Text(stringResource(R.string.drive_sign_in)) }
    }

    Row(verticalAlignment = Alignment.CenterVertically) {
        Switch(checked = settings.uploadOnSave, onCheckedChange = { v ->
            settings = settings.copy(uploadOnSave = v)
            app.scope.launch(Dispatchers.IO) {
                app.driveSettings.update { it.copy(uploadOnSave = v) }
                // Bật lại thì chạy đồng bộ ngay (settingsFlow cũng kích; gọi trực tiếp cho chắc, kick() dồn lại).
                if (v) app.driveSync.kick()
            }
        })
        Text(stringResource(R.string.drive_upload_on_save), Modifier.padding(start = 8.dp))
    }
    OutlinedTextField(
        value = daysText,
        onValueChange = { text ->
            daysText = text.filter(Char::isDigit).take(2)
            daysText.toIntOrNull()?.let { n ->
                val clamped = n.coerceIn(DriveSettings.MIN_DAYS, DriveSettings.MAX_DAYS)
                app.scope.launch(Dispatchers.IO) { app.driveSettings.update { it.copy(retentionDays = clamped) } }
            }
        },
        label = { Text(stringResource(R.string.drive_retention)) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = Modifier.fillMaxWidth(),
    )

    Text(stringResource(R.string.drive_setup_title), style = MaterialTheme.typography.titleSmall)
    Text(stringResource(R.string.drive_package, context.packageName))
    val sha = sha1
    Text(if (sha != null) stringResource(R.string.drive_sha1, sha) else stringResource(R.string.drive_sha1_unknown))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(enabled = sha != null, onClick = { copyText(context, "SHA-1", sha.orEmpty()) }) {
            Text(stringResource(R.string.drive_copy))
        }
    }
    Text(stringResource(R.string.drive_setup_steps), style = MaterialTheme.typography.bodySmall)
}

private fun copyText(context: Context, label: String, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    cm.setPrimaryClip(ClipData.newPlainText(label, text))
    Toast.makeText(context, R.string.drive_copied, Toast.LENGTH_SHORT).show()
}
