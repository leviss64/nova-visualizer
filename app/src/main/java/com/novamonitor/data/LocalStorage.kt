package com.novamonitor.data

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.documentfile.provider.DocumentFile
import java.io.FilterOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest

/**
 * Destinos locais do app: pasta escolhida pelo usuário (Storage Access
 * Framework) ou pasta Download pública. Portado do protótipo Nova FTP, que
 * já resolvia os detalhes de MediaStore/DocumentFile no console real.
 */
class LocalStorage(private val context: Context) {

    private val prefs = context.getSharedPreferences("nova_ftp", Context.MODE_PRIVATE)
    private val resolver = context.contentResolver

    fun savedFolderUri(): Uri? =
        prefs.getString(KEY_FOLDER_URI, null)?.let(Uri::parse)

    fun savedFolderName(): String? {
        val uri = savedFolderUri() ?: return null
        return DocumentFile.fromTreeUri(context, uri)?.name
    }

    fun saveFolder(uri: Uri) {
        resolver.takePersistableUriPermission(
            uri,
            android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or
                android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
        )
        prefs.edit().putString(KEY_FOLDER_URI, uri.toString()).apply()
    }

    fun sha256Of(input: InputStream): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(64 * 1024)
        input.use {
            while (true) {
                val read = it.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { b -> "%02x".format(b) }
    }

    // ---- download simples ------------------------------------------------

    class DownloadHandle(
        val out: OutputStream,
        val displayPath: String,
        val pendingUri: Uri?,
    )

    /**
     * Abre [name] para escrita: pasta escolhida, Download pública (Android
     * 10+) ou pasta externa do app (Android 8/9).
     */
    fun openDownload(name: String): DownloadHandle {
        val folderUri = savedFolderUri()
        if (folderUri != null) {
            val tree = DocumentFile.fromTreeUri(context, folderUri)
                ?: throw Exception(context.getString(com.novamonitor.R.string.error_folder_access))
            tree.findFile(name)?.delete()
            val doc = tree.createFile("application/octet-stream", name)
                ?: throw Exception("Could not create $name")
            val out = resolver.openOutputStream(doc.uri)
                ?: throw Exception("Could not open $name for writing")
            return DownloadHandle(out, "${tree.name}/$name", null)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, name)
                put(MediaStore.Downloads.MIME_TYPE, "application/octet-stream")
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw Exception("Could not create $name in Download")
            val out = resolver.openOutputStream(uri)
                ?: throw Exception("Could not open $name for writing")
            return DownloadHandle(out, "Download/$name", uri)
        }
        val dir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir
        val dest = java.io.File(dir, name)
        return DownloadHandle(dest.outputStream(), dest.absolutePath, null)
    }

    fun finishDownload(handle: DownloadHandle) {
        val uri = handle.pendingUri ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            resolver.update(uri, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null)
        }
    }

    // ---- destino dos backups --------------------------------------------

    /**
     * Destino do backup no celular: pasta escolhida ou Download pública,
     * sempre com subpasta datada e a estrutura do perfil preservada.
     */
    inner class BackupDestination(backupName: String, profile: String) {
        private val treeRoot: DocumentFile?
        private val mediaBase: String
        val description: String

        init {
            val folderUri = savedFolderUri()
            if (folderUri != null) {
                val tree = DocumentFile.fromTreeUri(context, folderUri)
                    ?: throw Exception(context.getString(com.novamonitor.R.string.error_folder_access))
                var dir: DocumentFile = tree
                for (part in listOf("Nova_Backup", "profile-save", backupName, profile)) {
                    dir = dir.findFile(part)?.takeIf { it.isDirectory }
                        ?: dir.createDirectory(part)
                        ?: throw Exception("Could not create backup folder $part")
                }
                treeRoot = dir
                mediaBase = ""
                description = "${tree.name}/Nova_Backup/profile-save/$backupName/$profile"
            } else {
                treeRoot = null
                mediaBase = "${Environment.DIRECTORY_DOWNLOADS}/Nova_Backup/profile-save/$backupName/$profile"
                description = "Download/Nova_Backup/profile-save/$backupName/$profile"
            }
        }

        /**
         * Abre [relativePath] para escrita; devolve o fluxo, como reler o
         * arquivo e como descartá-lo se algo falhar.
         */
        fun open(relativePath: String): Triple<OutputStream, () -> InputStream, () -> Unit> {
            val parts = relativePath.split('/')
            val fileName = parts.last()
            val dirs = parts.dropLast(1)
            val root = treeRoot
            if (root != null) {
                var dir: DocumentFile = root
                for (part in dirs) {
                    dir = dir.findFile(part)?.takeIf { it.isDirectory }
                        ?: dir.createDirectory(part)
                        ?: throw Exception("Could not create backup folder $part")
                }
                dir.findFile(fileName)?.delete()
                val doc = dir.createFile("application/octet-stream", fileName)
                    ?: throw Exception("Could not create $fileName in the backup")
                val out = resolver.openOutputStream(doc.uri)
                    ?: throw Exception("Could not open $fileName for writing")
                return Triple(out, {
                    resolver.openInputStream(doc.uri)
                        ?: throw Exception("Could not read $fileName back")
                }, { doc.delete() })
            }
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
                throw Exception(context.getString(com.novamonitor.R.string.error_choose_folder))
            }
            val relativeDir = (listOf(mediaBase) + dirs).joinToString("/")
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                put(MediaStore.Downloads.MIME_TYPE, "application/octet-stream")
                put(MediaStore.Downloads.RELATIVE_PATH, relativeDir)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw Exception("Could not create $fileName in the backup")
            val rawOut = resolver.openOutputStream(uri)
                ?: throw Exception("Could not open $fileName for writing")
            val out = object : FilterOutputStream(rawOut) {
                override fun close() {
                    super.close()
                    resolver.update(uri, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null)
                }
            }
            return Triple(out, {
                resolver.openInputStream(uri)
                    ?: throw Exception("Could not read $fileName back")
            }, { resolver.delete(uri, null, null) })
        }
    }

    // ---- registro --------------------------------------------------------

    fun saveLog(text: String): String {
        val stamp = java.text.SimpleDateFormat("yyyyMMdd-HHmmss", java.util.Locale.US).format(java.util.Date())
        val name = "NovaMonitor-registro-$stamp.txt"
        val folderUri = savedFolderUri()
        if (folderUri != null) {
            val tree = DocumentFile.fromTreeUri(context, folderUri)
                ?: throw Exception(context.getString(com.novamonitor.R.string.error_folder_access))
            var logDir: DocumentFile = tree
            for (part in listOf("Nova_Backup", "logs")) {
                logDir = logDir.findFile(part)?.takeIf { it.isDirectory }
                    ?: logDir.createDirectory(part)
                    ?: throw Exception("Could not create the log folder")
            }
            logDir.findFile(name)?.delete()
            val doc = logDir.createFile("text/plain", name)
                ?: throw Exception("Could not create the log file")
            resolver.openOutputStream(doc.uri)?.use { it.write(text.toByteArray(Charsets.UTF_8)) }
                ?: throw Exception("Could not open the log file")
            return "${tree.name}/Nova_Backup/logs/$name"
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, name)
                put(MediaStore.Downloads.MIME_TYPE, "text/plain")
                put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/Nova_Backup/logs")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw Exception("Could not create the log file")
            resolver.openOutputStream(uri)?.use { it.write(text.toByteArray(Charsets.UTF_8)) }
                ?: throw Exception("Could not open the log file")
            resolver.update(uri, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null)
            return "Download/Nova_Backup/logs/$name"
        }
        throw Exception(context.getString(com.novamonitor.R.string.error_choose_folder))
    }

    // ---- MediaStore: leitura dos backups no Download ---------------------

    fun openDownloadFile(baseDir: String, relativePath: String): InputStream? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        val parts = relativePath.split('/')
        val dir = (listOf(baseDir) + parts.dropLast(1)).joinToString("/")
        val projection = arrayOf(MediaStore.Downloads._ID)
        val selection = "${MediaStore.Downloads.DISPLAY_NAME} = ? AND ${MediaStore.Downloads.RELATIVE_PATH} = ?"
        for (candidate in listOf(dir, "$dir/")) {
            resolver.query(
                MediaStore.Downloads.EXTERNAL_CONTENT_URI, projection,
                selection, arrayOf(parts.last(), candidate), null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val uri = android.content.ContentUris.withAppendedId(
                        MediaStore.Downloads.EXTERNAL_CONTENT_URI, cursor.getLong(0)
                    )
                    return resolver.openInputStream(uri)
                }
            }
        }
        return null
    }

    fun downloadFileSize(baseDir: String, relativePath: String): Long? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        val parts = relativePath.split('/')
        val dir = (listOf(baseDir) + parts.dropLast(1)).joinToString("/")
        val projection = arrayOf(MediaStore.Downloads.SIZE)
        val selection = "${MediaStore.Downloads.DISPLAY_NAME} = ? AND ${MediaStore.Downloads.RELATIVE_PATH} = ?"
        for (candidate in listOf(dir, "$dir/")) {
            resolver.query(
                MediaStore.Downloads.EXTERNAL_CONTENT_URI, projection,
                selection, arrayOf(parts.last(), candidate), null
            )?.use { cursor ->
                if (cursor.moveToFirst()) return cursor.getLong(0)
            }
        }
        return null
    }

    fun deleteDownloadBackup(baseDir: String): Int {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return 0
        var deleted = 0
        val projection = arrayOf(MediaStore.Downloads._ID)
        val selection = "${MediaStore.Downloads.RELATIVE_PATH} LIKE ?"
        val ids = mutableListOf<Long>()
        resolver.query(
            MediaStore.Downloads.EXTERNAL_CONTENT_URI, projection,
            selection, arrayOf("$baseDir%"), null
        )?.use { cursor ->
            while (cursor.moveToNext()) ids.add(cursor.getLong(0))
        }
        for (id in ids) {
            val uri = android.content.ContentUris.withAppendedId(MediaStore.Downloads.EXTERNAL_CONTENT_URI, id)
            deleted += resolver.delete(uri, null, null)
        }
        return deleted
    }

    companion object {
        private const val KEY_FOLDER_URI = "save_folder_uri"
    }
}
