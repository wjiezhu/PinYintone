package joy.pinyintone.app.ui.common

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import joy.pinyintone.app.PinyintoneApp
import joy.pinyintone.app.R
import joy.pinyintone.app.ui.theme.Pt

/**
 * 麦克风权限：首次**实际录音前**申请（不在启动时），先用所选语言说明用途，再弹系统框。
 * 被永久拒绝（系统不再弹框）时交给 [onDenied]，由页面给出「打开系统设置」的入口，不静默。
 * 与声调练习页同一套规则。返回一个「点了录音键」时调用的函数。
 */
@Composable
fun rememberMicGate(onGranted: () -> Unit, onDenied: () -> Unit): () -> Unit {
    val context = LocalContext.current
    val app = context.applicationContext as PinyintoneApp
    val c = Pt.colors
    var explain by rememberSaveable { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        app.practiceStore.micPermissionRequested = true
        if (granted) onGranted() else onDenied()
    }
    if (explain) {
        AlertDialog(
            onDismissRequest = { explain = false },
            title = { Text(stringResource(R.string.mic_explain_title)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Dimens.m)) {
                    Text(stringResource(R.string.onboarding_mic_body), color = c.textPrimary)
                    Text(stringResource(R.string.onboarding_mic_privacy), color = c.textSecondary,
                         style = MaterialTheme.typography.bodyMedium)
                }
            },
            confirmButton = {
                Button(onClick = { explain = false; launcher.launch(Manifest.permission.RECORD_AUDIO) }) {
                    Text(stringResource(R.string.onboarding_mic_allow))
                }
            },
            dismissButton = { TextButton(onClick = { explain = false }) { Text(stringResource(R.string.cancel)) } },
            containerColor = c.surface,
        )
    }
    return {
        val granted = context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        val activity = context as? Activity
        when {
            granted -> onGranted()
            !app.practiceStore.micPermissionRequested ||
                activity?.shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO) == true -> explain = true
            else -> onDenied()
        }
    }
}
