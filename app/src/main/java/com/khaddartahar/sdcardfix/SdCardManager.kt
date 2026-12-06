package com.khaddartahar.sdcardfix

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.os.storage.StorageManager
import android.provider.DocumentsContract
import android.provider.Settings
import androidx.documentfile.provider.DocumentFile
import java.io.File

data class SdCardInfo(
    val label: String,
    val state: String,
    val isRemovable: Boolean,
    val directoryPath: String?,
    val totalBytes: Long,
    val availableBytes: Long
)

data class ScanReport(
    val totalFilesScanned: Int,
    val totalFoldersScanned: Int,
    val zeroByteFiles: List<DocumentFile>,
    val hiddenOrSystemFiles: List<DocumentFile>
)

class SdCardManager(private val context: Context) {

    fun inspectSdCard(): SdCardInfo {
        val storageManager = context.getSystemService(Context.STORAGE_SERVICE) as StorageManager

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            val volumes = storageManager.storageVolumes
            val sdVolume = volumes.firstOrNull { it.isRemovable }
                ?: volumes.firstOrNull { it.isPrimary }

            if (sdVolume != null) {
                val dir: File? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    sdVolume.directory
                } else {
                    @Suppress("DEPRECATION")
                    Environment.getExternalStorageDirectory()
                }

                val (total, avail) = getSpaceForPath(dir)
                return SdCardInfo(
                    label = sdVolume.getDescription(context) ?: "بطاقة الذاكرة",
                    state = sdVolume.state ?: "غير معروف",
                    isRemovable = sdVolume.isRemovable,
                    directoryPath = dir?.absolutePath,
                    totalBytes = total,
                    availableBytes = avail
                )
            }
        }

        val fallbackDir = Environment.getExternalStorageDirectory()
        val (total, avail) = getSpaceForPath(fallbackDir)
        return SdCardInfo(
            label = "التخزين الخارجي",
            state = Environment.getExternalStorageState(),
            isRemovable = Environment.isExternalStorageRemovable(),
            directoryPath = fallbackDir.absolutePath,
            totalBytes = total,
            availableBytes = avail
        )
    }

    private fun getSpaceForPath(dir: File?): Pair<Long, Long> {
        if (dir == null || !dir.exists()) return Pair(0L, 0L)
        return try {
            val stat = StatFs(dir.path)
            Pair(stat.totalBytes, stat.availableBytes)
        } catch (_: Exception) {
            Pair(0L, 0L)
        }
    }

    fun scanFolder(treeUri: Uri): ScanReport {
        val root = DocumentFile.fromTreeUri(context, treeUri)
            ?: return ScanReport(0, 0, emptyList(), emptyList())

        var filesCount = 0
        var foldersCount = 0
        val zeroFiles = mutableListOf<DocumentFile>()
        val hiddenFiles = mutableListOf<DocumentFile>()

        fun traverse(current: DocumentFile) {
            for (child in current.listFiles()) {
                val name = child.name ?: ""
                if (name.startsWith(".")) {
                    hiddenFiles.add(child)
                }
                if (child.isDirectory) {
                    foldersCount++
                    traverse(child)
                } else if (child.isFile) {
                    filesCount++
                    if (child.length() == 0L) {
                        zeroFiles.add(child)
                    }
                }
            }
        }

        traverse(root)
        return ScanReport(
            totalFilesScanned = filesCount,
            totalFoldersScanned = foldersCount,
            zeroByteFiles = zeroFiles,
            hiddenOrSystemFiles = hiddenFiles
        )
    }

    fun repairZeroByteFiles(files: List<DocumentFile>): Int {
        var deletedCount = 0
        for (file in files) {
            try {
                if (file.delete()) {
                    deletedCount++
                }
            } catch (_: Exception) {
            }
        }
        return deletedCount
    }

    fun launchFormatSdCard(activity: Activity, requestCode: Int = 1001) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            val storageManager = activity.getSystemService(Context.STORAGE_SERVICE) as StorageManager
            val sdVolume = storageManager.storageVolumes.firstOrNull { it.isRemovable }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && sdVolume != null) {
                val formatIntent: Intent? = sdVolume.createFormatVolumeIntent()
                if (formatIntent != null) {
                    activity.startActivityForResult(formatIntent, requestCode)
                    return
                }
            }
        }

        val settingsIntent = Intent(Settings.ACTION_MEMORY_CARD_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (settingsIntent.resolveActivity(activity.packageManager) != null) {
            activity.startActivity(settingsIntent)
        } else {
            activity.startActivity(Intent(Settings.ACTION_INTERNAL_STORAGE_SETTINGS))
        }
    }

    fun createPickFolderIntent(): Intent {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
            addFlags(
                Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                    Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
            )
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val storageManager = context.getSystemService(Context.STORAGE_SERVICE) as StorageManager
                val sdVolume = storageManager.storageVolumes.firstOrNull { it.isRemovable }
                sdVolume?.createOpenDocumentTreeIntent()?.extras?.getParcelable<Uri>(
                    DocumentsContract.EXTRA_INITIAL_URI
                )?.let { initialUri ->
                    putExtra(DocumentsContract.EXTRA_INITIAL_URI, initialUri)
                }
            }
        }
        return intent
    }

    fun formatSize(bytes: Long): String {
        if (bytes <= 0L) return "0 MB"
        val mb = bytes / (1024.0 * 1024.0)
        return if (mb >= 1024.0) {
            String.format("%.2f GB", mb / 1024.0)
        } else {
            String.format("%.1f MB", mb)
        }
    }
}
