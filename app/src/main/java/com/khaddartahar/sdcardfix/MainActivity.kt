package com.khaddartahar.sdcardfix

import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.documentfile.provider.DocumentFile
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {

    private lateinit var sdCardManager: SdCardManager
    private lateinit var tvStatus: TextView
    private var lastZeroFiles: List<DocumentFile> = emptyList()
    private var selectedTreeUri: Uri? = null
    private val executor = Executors.newSingleThreadExecutor()

    private val pickFolderLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val uri = result.data?.data
            if (result.resultCode == RESULT_OK && uri != null) {
                val takeFlags = Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                try {
                    contentResolver.takePersistableUriPermission(uri, takeFlags)
                } catch (_: Exception) {
                }
                selectedTreeUri = uri
                runDeepScan(uri)
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        sdCardManager = SdCardManager(this)

        val scrollView = ScrollView(this)
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(36, 36, 36, 36)
        }

        val tvTitle = TextView(this).apply {
            text = "فحص وإصلاح وفرمتة بطاقة الذاكرة"
            textSize = 20f
            setTextColor(Color.BLACK)
        }

        tvStatus = TextView(this).apply {
            text = "اضغط على (فحص البطاقة) للبدء..."
            textSize = 15f
            setPadding(0, 24, 0, 24)
            setTextColor(Color.DKGRAY)
        }

        val btnInspect = Button(this).apply {
            text = "1. فحص حالة ومساحة بطاقة الذاكرة"
            setOnClickListener { showCardInfo() }
        }

        val btnScanFiles = Button(this).apply {
            text = "2. فحص ملفات البطاقة (اختيار مجلد)"
            setOnClickListener {
                pickFolderLauncher.launch(sdCardManager.createPickFolderIntent())
            }
        }

        val btnRepair = Button(this).apply {
            text = "3. إصلاح / حذف الملفات التالفة (0 بايت)"
            setOnClickListener { repairDetectedIssues() }
        }

        val btnFormat = Button(this).apply {
            text = "4. فرمتة بطاقة الذاكرة"
            setBackgroundColor(Color.parseColor("#B71C1C"))
            setTextColor(Color.WHITE)
            setOnClickListener { confirmAndFormat() }
        }

        layout.addView(tvTitle)
        layout.addView(tvStatus)
        layout.addView(btnInspect)
        layout.addView(btnScanFiles)
        layout.addView(btnRepair)
        layout.addView(btnFormat)
        scrollView.addView(
            layout,
            ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )

        setContentView(scrollView)
        showCardInfo()
    }

    private fun showCardInfo() {
        val info = sdCardManager.inspectSdCard()
        tvStatus.text = """
            الاسم: ${info.label}
            الحالة: ${info.state}
            بطاقة قابلة للإزالة: ${if (info.isRemovable) "نعم" else "لا"}
            المساحة الكلية: ${sdCardManager.formatSize(info.totalBytes)}
            المساحة المتاحة: ${sdCardManager.formatSize(info.availableBytes)}
        """.trimIndent()
    }

    private fun runDeepScan(uri: Uri) {
        tvStatus.text = "جاري فحص الملفات والمجلدات..."
        executor.execute {
            val report = sdCardManager.scanFolder(uri)
            lastZeroFiles = report.zeroByteFiles
            runOnUiThread {
                tvStatus.text = """
                    اكتمل الفحص:
                    - عدد الملفات: ${report.totalFilesScanned}
                    - عدد المجلدات: ${report.totalFoldersScanned}
                    - ملفات تالفة / فارغة (0 بايت): ${report.zeroByteFiles.size}
                    - ملفات مخفية/نظام (.): ${report.hiddenOrSystemFiles.size}
                """.trimIndent()
            }
        }
    }

    private fun repairDetectedIssues() {
        if (lastZeroFiles.isEmpty()) {
            tvStatus.text = "لا توجد ملفات تالفة (0 بايت) مسجلة. قم بالفحص أولاً."
            return
        }
        executor.execute {
            val deleted = sdCardManager.repairZeroByteFiles(lastZeroFiles)
            lastZeroFiles = emptyList()
            runOnUiThread {
                tvStatus.text = "تم إصلاح/حذف $deleted ملف تالف بنجاح."
                selectedTreeUri?.let { runDeepScan(it) }
            }
        }
    }

    private fun confirmAndFormat() {
        AlertDialog.Builder(this)
            .setTitle("تحذير قبل الفرمتة")
            .setMessage("فرمتة بطاقة الذاكرة ستحذف جميع البيانات نهائياً. سيتم نقلك إلى شاشة النظام لإتمام التهيئة. هل تريد المتابعة؟")
            .setPositiveButton("متابعة للفرمتة") { _, _ ->
                sdCardManager.launchFormatSdCard(this)
            }
            .setNegativeButton("إلغاء", null)
            .show()
    }

    override fun onDestroy() {
        super.onDestroy()
        executor.shutdown()
    }
}
