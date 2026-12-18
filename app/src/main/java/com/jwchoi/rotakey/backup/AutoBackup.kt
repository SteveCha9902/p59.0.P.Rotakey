package com.jwchoi.rotakey.backup

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.documentfile.provider.DocumentFile
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.jwchoi.rotakey.MainActivity
import com.jwchoi.rotakey.R
import com.jwchoi.rotakey.RotakeyApp
import com.jwchoi.rotakey.security.AppPrefs
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * 자동 백업: 사용자가 한 번 고른 폴더(SAF, 영구 권한)에 주 1회 암호화 백업을 쓰고 최근 5개만 남긴다.
 * - 금고를 열지 않는다(결정 D3): 디스크의 암호화된 금고 파일에서 열쇠B만 빼서 복사.
 * - 네트워크를 쓰지 않는다. 폴더가 구글 드라이브 등이라면 동기화는 그 앱이 맡는다.
 * - 실패(폴더 권한 상실 등) 시 알림 + 홈 배너로 폴더 재지정을 요청한다.
 */
object AutoBackup {
    private const val WORK_PERIODIC = "rotakey-auto-backup"
    private const val WORK_NOW = "rotakey-backup-now"
    private const val CHANNEL = "backup"
    private const val NOTI_ID = 1001

    enum class Result { OK, NO_FOLDER, FAILED }

    /** 폴더가 지정되어 있으면 주 1회 작업을 예약(이미 있으면 유지) */
    fun ensureScheduled(context: Context) {
        if (AppPrefs(context).backupFolderUri == null) return
        val req = PeriodicWorkRequestBuilder<AutoBackupWorker>(7, TimeUnit.DAYS).build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(WORK_PERIODIC, ExistingPeriodicWorkPolicy.KEEP, req)
    }

    fun cancel(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(WORK_PERIODIC)
    }

    /** 지금 한 번 백업(백그라운드) */
    fun runNow(context: Context) {
        val req = OneTimeWorkRequestBuilder<AutoBackupWorker>().build()
        WorkManager.getInstance(context).enqueueUniqueWork(WORK_NOW, ExistingWorkPolicy.REPLACE, req)
    }

    /** 폴더 지정: 영구 읽기/쓰기 권한을 받아 두고 예약 + 즉시 1회 실행 */
    fun setFolder(context: Context, tree: Uri) {
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        context.contentResolver.takePersistableUriPermission(tree, flags)
        val prefs = AppPrefs(context)
        prefs.backupFolderUri?.let { old ->
            if (old != tree.toString()) runCatching { context.contentResolver.releasePersistableUriPermission(Uri.parse(old), flags) }
        }
        prefs.backupFolderUri = tree.toString()
        prefs.backupFailed = false
        ensureScheduled(context)
        runNow(context)
    }

    fun folderName(context: Context): String? {
        val uri = AppPrefs(context).backupFolderUri ?: return null
        return runCatching { DocumentFile.fromTreeUri(context, Uri.parse(uri))?.name }.getOrNull() ?: "지정됨"
    }

    /** 실제 백업 수행(작업자/화면 공용) */
    fun backupToFolder(context: Context): Result {
        val prefs = AppPrefs(context)
        val uriStr = prefs.backupFolderUri ?: return Result.NO_FOLDER
        return try {
            val vault = File(context.filesDir, RotakeyApp.VAULT_FILE)
            if (!vault.exists()) return Result.NO_FOLDER
            val bytes = BackupFiles.toBackupBytes(vault.readBytes())
            val dir = DocumentFile.fromTreeUri(context, Uri.parse(uriStr))
            if (dir == null || !dir.exists() || !dir.canWrite()) throw IllegalStateException("folder")
            val now = System.currentTimeMillis()
            val doc = dir.createFile(BackupFiles.MIME, BackupFiles.fileName(now)) ?: throw IllegalStateException("create")
            context.contentResolver.openOutputStream(doc.uri, "w")?.use { it.write(bytes) } ?: throw IllegalStateException("open")
            // 최근 5개만 유지(우리 백업 이름 형식만 대상으로 삭제)
            val files = dir.listFiles().filter { BackupFiles.isBackupName(it.name) }
            val del = BackupFiles.namesToDelete(files.mapNotNull { it.name }).toSet()
            files.filter { it.name in del }.forEach { runCatching { it.delete() } }
            prefs.lastBackupAt = now
            prefs.backupFailed = false
            cancelFailureNotification(context)
            Result.OK
        } catch (e: Exception) {
            prefs.backupFailed = true
            notifyFailure(context)
            Result.FAILED
        }
    }

    private fun notifyFailure(context: Context) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return // 알림 권한이 없으면 홈 배너로만 안내
        val nm = context.getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "백업", NotificationManager.IMPORTANCE_DEFAULT))
        }
        val pi = PendingIntent.getActivity(
            context, 0,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        // 보안: 알림에는 비밀번호·아이디·항목 정보를 넣지 않는다.
        val n = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("Rotakey 자동 백업 실패")
            .setContentText("백업 폴더에 저장할 수 없습니다. 눌러서 폴더를 다시 지정하세요.")
            .setContentIntent(pi)
            .setAutoCancel(true)
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(NOTI_ID, n) }
    }

    private fun cancelFailureNotification(context: Context) {
        NotificationManagerCompat.from(context).cancel(NOTI_ID)
    }
}

class AutoBackupWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        AutoBackup.backupToFolder(applicationContext)
        // 실패는 알림/배너로 사용자에게 맡기고 무한 재시도하지 않는다.
        return Result.success()
    }
}
