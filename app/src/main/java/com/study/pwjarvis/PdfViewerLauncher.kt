package com.study.pwjarvis

import android.app.Activity
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.core.content.FileProvider
import java.io.File

/** Internal routes preserve the original document identity for bookmarks and progress.
 * The reader receives a granted content URI. Never forward an external Intent wholesale.
 */
object PdfViewerLauncher {
    const val LOCAL_ID = "local_pdf_identity"
    @JvmStatic fun intent(context: Context, id: String, page: Int): Intent {
        require(id.isNotEmpty() && id.length <= 16384 && id.none { it.isISOControl() })
        val incoming = if (id.startsWith('/')) Uri.fromFile(File(id)) else Uri.parse(id)
        val target = Intent(context, PdfActivity::class.java).setAction(Intent.ACTION_VIEW)
        val uri = when (incoming.scheme) {
            "content" -> {
                require(!incoming.authority.isNullOrBlank() && !incoming.path.isNullOrBlank())
                require(incoming.path.orEmpty().none { it.isISOControl() })
                incoming
            }
            "file" -> {
                require(incoming.authority.isNullOrEmpty())
                val file = File(requireNotNull(incoming.path))
                require(file.isAbsolute && file.name.endsWith(".pdf", ignoreCase = true))
                require(incoming.pathSegments.none { it == ".." || it == "." })
                // Android aliases /data/user/0 and /data/data. Resolve the parent
                // before testing the final component and FileProvider's allowed roots.
                val resolved = file.canonicalFile
                require(resolved == File(requireNotNull(file.parentFile).canonicalFile, file.name))
                require(resolved.isFile && resolved.canRead())
                target.putExtra(LOCAL_ID,file.absolutePath)
                FileProvider.getUriForFile(context,context.packageName+".provider",resolved)
            }
            else -> throw IllegalArgumentException("Unsupported PDF location")
        }
        target.setDataAndType(uri,"application/pdf")
        target.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        target.clipData = ClipData.newRawUri("PDF",uri)
        if (page >= 0) target.putExtra("initial_page",page)
        return target
    }
    @JvmStatic fun open(host: Activity,id: String?,page: Int) {
        try {
            host.startActivity(intent(host,requireNotNull(id),page))
        } catch (failure: Exception) {
            PdfDiagnostics.failure(host,"Launch",failure)
            Toast.makeText(host,"PDF unavailable. Choose it again from Files.",Toast.LENGTH_LONG).show()
        }
    }
}
