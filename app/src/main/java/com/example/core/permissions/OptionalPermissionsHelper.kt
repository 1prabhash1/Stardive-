package com.example.core.permissions

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.ContactsContract
import android.provider.DocumentsContract
import android.telephony.SmsManager
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class ContactMatch(
    val name: String,
    val phoneNumber: String,
)

data class MediaMatch(
    val name: String,
    val mimeType: String,
    val uriString: String,
)

data class OptionalPermissionsState(
    val directSmsEnabled: Boolean = false,
    val directSmsGranted: Boolean = false,
    val contactLookupEnabled: Boolean = false,
    val contactLookupGranted: Boolean = false,
    val mediaShareEnabled: Boolean = false,
    val mediaFolderUri: String? = null,
    val mediaFolderLabel: String? = null,
)

/**
 * Play-Policy-Compliant Optional Permissions & Helpers:
 * - Direct SMS (`SEND_SMS`): strictly opt-in, checks runtime grant before sending via SmsManager.
 * - Contact Lookup (`READ_CONTACTS`): strictly opt-in, queries phone numbers on-device only.
 * - Find & Share Media: ZERO broad storage permissions (`READ_MEDIA_*` / `READ_EXTERNAL_STORAGE`
 *   never requested); uses Android Photo Picker and persistable SAF folder access (`OpenDocumentTree`).
 */
object OptionalPermissionsHelper {

    private const val PREFS_NAME = "stardive_optional_perms"
    private const val KEY_DIRECT_SMS_ENABLED = "opt_direct_sms_enabled"
    private const val KEY_CONTACT_LOOKUP_ENABLED = "opt_contact_lookup_enabled"
    private const val KEY_MEDIA_SHARE_ENABLED = "opt_media_share_enabled"
    private const val KEY_MEDIA_FOLDER_URI = "opt_media_folder_uri"

    private val _state = MutableStateFlow(OptionalPermissionsState())
    val state: StateFlow<OptionalPermissionsState> = _state.asStateFlow()

    fun refresh(context: Context): OptionalPermissionsState {
        val ctx = context.applicationContext
        val sp = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val smsGranted = hasSendSmsPermission(ctx)
        val contactsGranted = hasReadContactsPermission(ctx)
        val savedTree = sp.getString(KEY_MEDIA_FOLDER_URI, null)?.takeIf { uriStr ->
            ctx.contentResolver.persistedUriPermissions.any {
                it.uri.toString() == uriStr && it.isReadPermission
            }
        }
        val next = OptionalPermissionsState(
            directSmsEnabled = sp.getBoolean(KEY_DIRECT_SMS_ENABLED, false),
            directSmsGranted = smsGranted,
            contactLookupEnabled = sp.getBoolean(KEY_CONTACT_LOOKUP_ENABLED, false),
            contactLookupGranted = contactsGranted,
            mediaShareEnabled = sp.getBoolean(KEY_MEDIA_SHARE_ENABLED, false) || savedTree != null,
            mediaFolderUri = savedTree,
            mediaFolderLabel = savedTree?.let { Uri.parse(it).lastPathSegment?.substringAfterLast(':') ?: "Selected folder" },
        )
        _state.value = next
        return next
    }

    fun hasSendSmsPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.SEND_SMS) == PackageManager.PERMISSION_GRANTED

    fun hasReadContactsPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED

    fun setDirectSmsEnabled(context: Context, enabled: Boolean) {
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_DIRECT_SMS_ENABLED, enabled).apply()
        refresh(context)
    }

    fun setContactLookupEnabled(context: Context, enabled: Boolean) {
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_CONTACT_LOOKUP_ENABLED, enabled).apply()
        refresh(context)
    }

    fun setMediaShareEnabled(context: Context, enabled: Boolean) {
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_MEDIA_SHARE_ENABLED, enabled).apply()
        refresh(context)
    }

    fun saveMediaFolderTree(context: Context, treeUri: Uri) {
        val ctx = context.applicationContext
        runCatching {
            ctx.contentResolver.takePersistableUriPermission(
                treeUri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION,
            )
        }
        ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_MEDIA_FOLDER_URI, treeUri.toString())
            .putBoolean(KEY_MEDIA_SHARE_ENABLED, true)
            .apply()
        refresh(ctx)
    }

    fun clearMediaFolderTree(context: Context) {
        val ctx = context.applicationContext
        val sp = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        sp.getString(KEY_MEDIA_FOLDER_URI, null)?.let { uriStr ->
            runCatching {
                ctx.contentResolver.releasePersistableUriPermission(
                    Uri.parse(uriStr),
                    Intent.FLAG_GRANT_READ_URI_PERMISSION,
                )
            }
        }
        sp.edit()
            .remove(KEY_MEDIA_FOLDER_URI)
            .putBoolean(KEY_MEDIA_SHARE_ENABLED, false)
            .apply()
        refresh(ctx)
    }

    fun sendDirectSms(context: Context, phoneNumber: String, message: String): Result<Unit> {
        val ctx = context.applicationContext
        val st = refresh(ctx)
        if (!st.directSmsEnabled || !st.directSmsGranted) {
            return Result.failure(SecurityException("Direct SMS permission is not enabled/granted."))
        }
        val cleanNum = phoneNumber.trim()
        val cleanBody = message.trim()
        if (cleanNum.isEmpty() || cleanBody.isEmpty()) {
            return Result.failure(IllegalArgumentException("Phone number and message are required."))
        }
        return runCatching {
            val manager: SmsManager = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                ctx.getSystemService(SmsManager::class.java)
            } else {
                @Suppress("DEPRECATION")
                SmsManager.getDefault()
            }
            val parts = manager.divideMessage(cleanBody)
            if (parts.size > 1) {
                manager.sendMultipartTextMessage(cleanNum, null, parts, null, null)
            } else {
                manager.sendTextMessage(cleanNum, null, cleanBody, null, null)
            }
        }
    }

    fun lookupContacts(context: Context, query: String, limit: Int = 8): Result<List<ContactMatch>> {
        val ctx = context.applicationContext
        val st = refresh(ctx)
        if (!st.contactLookupEnabled || !st.contactLookupGranted) {
            return Result.failure(SecurityException("Contact lookup permission is not enabled/granted."))
        }
        val q = query.trim().lowercase()
        val results = mutableListOf<ContactMatch>()
        return runCatching {
            val projection = arrayOf(
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                ContactsContract.CommonDataKinds.Phone.NUMBER,
            )
            val selection = if (q.isNotEmpty()) {
                "LOWER(${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME}) LIKE ?"
            } else null
            val selectionArgs = if (q.isNotEmpty()) arrayOf("%$q%") else null
            ctx.contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                projection,
                selection,
                selectionArgs,
                "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} ASC",
            )?.use { cursor ->
                val nameIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                val numIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                val seen = HashSet<String>()
                while (cursor.moveToNext() && results.size < limit) {
                    val name = if (nameIdx >= 0) cursor.getString(nameIdx).orEmpty() else ""
                    val num = if (numIdx >= 0) cursor.getString(numIdx).orEmpty() else ""
                    val key = "$name|$num"
                    if (name.isNotBlank() && num.isNotBlank() && seen.add(key)) {
                        results.add(ContactMatch(name = name, phoneNumber = num))
                    }
                }
            }
            results.toList()
        }
    }

    fun findMediaInGrantedFolder(context: Context, query: String, limit: Int = 10): List<MediaMatch> {
        val ctx = context.applicationContext
        val st = refresh(ctx)
        val treeStr = st.mediaFolderUri ?: return emptyList()
        if (!st.mediaShareEnabled) return emptyList()
        val treeUri = Uri.parse(treeStr)
        val q = query.trim().lowercase()
        val matches = mutableListOf<MediaMatch>()
        runCatching {
            val docId = DocumentsContract.getTreeDocumentId(treeUri)
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, docId)
            val projection = arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
            )
            ctx.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val mimeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                while (cursor.moveToNext() && matches.size < limit) {
                    val childId = if (idIdx >= 0) cursor.getString(idIdx).orEmpty() else continue
                    val name = if (nameIdx >= 0) cursor.getString(nameIdx).orEmpty() else continue
                    val mime = if (mimeIdx >= 0) cursor.getString(mimeIdx).orEmpty() else "*/*"
                    if (mime == DocumentsContract.Document.MIME_TYPE_DIR) continue
                    val isMedia = mime.startsWith("image/") || mime.startsWith("video/") || mime.startsWith("audio/") || mime == "application/pdf"
                    if (isMedia && (q.isEmpty() || name.lowercase().contains(q))) {
                        val fileUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, childId)
                        matches.add(MediaMatch(name = name, mimeType = mime, uriString = fileUri.toString()))
                    }
                }
            }
        }
        return matches
    }

    fun shareMediaUri(context: Context, uri: Uri, mimeType: String = "*/*"): Boolean {
        return runCatching {
            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = mimeType.ifBlank { "*/*" }
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = Intent.createChooser(shareIntent, "Share media").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
            true
        }.getOrDefault(false)
    }
}
