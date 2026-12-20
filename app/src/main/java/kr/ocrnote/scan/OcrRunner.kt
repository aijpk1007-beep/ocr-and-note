package kr.ocrnote.scan

import android.content.Context
import android.net.Uri
import com.google.android.gms.common.moduleinstall.InstallStatusListener
import com.google.android.gms.common.moduleinstall.ModuleInstall
import com.google.android.gms.common.moduleinstall.ModuleInstallRequest
import com.google.android.gms.common.moduleinstall.ModuleInstallStatusUpdate.InstallState
import com.google.android.gms.tasks.Task
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.korean.KoreanTextRecognizerOptions
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kr.ocrnote.core.scan.TextBox
import java.io.File

internal class ModelUnavailable : Exception()

private suspend fun <T> Task<T>.awaitModelTask(): T {
    val result = CompletableDeferred<T>()
    addOnCompleteListener {
        if (it.isSuccessful) result.complete(it.result)
        else result.completeExceptionally(ModelUnavailable())
    }
    return result.await()
}

private suspend fun prepareModel(context: Context, client: TextRecognizer, downloading: () -> Unit) {
    val installer = ModuleInstall.getClient(context)
    if (installer.areModulesAvailable(client).awaitModelTask().areModulesAvailable()) return

    downloading()
    // 설치 요청 성공과 실제 설치 완료는 별개다.
    val installed = CompletableDeferred<Boolean>()
    val listener = InstallStatusListener { update ->
        when (update.installState) {
            InstallState.STATE_COMPLETED -> installed.complete(true)
            InstallState.STATE_FAILED, InstallState.STATE_CANCELED -> installed.complete(false)
        }
    }
    val request = ModuleInstallRequest.newBuilder().addApi(client).setListener(listener).build()
    try {
        val response = installer.installModules(request).awaitModelTask()
        if (!response.areModulesAlreadyInstalled() && !installed.await()) throw ModelUnavailable()
    } finally {
        installer.unregisterListener(listener)
    }
}

internal suspend fun saveScan(
    context: Context,
    files: List<File>,
    uri: Uri,
    downloading: () -> Unit,
    progress: (Int) -> Unit,
) = withContext(Dispatchers.IO) {
    val client = try {
        TextRecognition.getClient(KoreanTextRecognizerOptions.Builder().build())
    } catch (_: Exception) {
        throw ModelUnavailable()
    }
    try {
        try {
            // 연결이 끊겨 설치 종료 알림이 오지 않아도 다시 시도할 수 있도록 한다.
            withTimeoutOrNull(5 * 60_000L) { prepareModel(context, client, downloading) }
                ?: throw ModelUnavailable()
        } catch (_: Exception) {
            ensureActive()
            throw ModelUnavailable()
        }
        ensureActive()
        checkNotNull(context.contentResolver.openOutputStream(uri)).use { output ->
            buildScanPdf(context, files, output) { index, bitmap ->
                ensureActive()
                progress(index + 1)
                // 인식 작업이 끝난 뒤에만 비트맵을 해제한다.
                val result = Tasks.await(client.process(InputImage.fromBitmap(bitmap, 0)))
                result.textBlocks.flatMap { block ->
                    block.lines.mapNotNull { line ->
                        line.boundingBox?.let {
                            ScanLine(line.text, TextBox(it.left, it.top, it.right, it.bottom))
                        }
                    }
                }
            }
        }
    } finally {
        client.close()
    }
}
