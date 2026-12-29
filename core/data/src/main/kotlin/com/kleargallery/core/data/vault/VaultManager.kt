package com.kleargallery.core.data.vault

import android.content.ContentValues
import android.content.Context
import android.content.IntentSender
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Size
import com.kleargallery.core.data.local.VaultDao
import com.kleargallery.core.data.local.VaultItemEntity
import com.kleargallery.core.data.local.toDomain
import com.kleargallery.core.model.MediaItem
import com.kleargallery.core.model.MediaType
import com.kleargallery.core.model.VaultItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.KeyStore
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.CipherInputStream
import javax.crypto.CipherOutputStream
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class VaultHideResult(
    val hiddenCount: Int,
    val deleteOriginalIntentSender: IntentSender?,
    val hiddenOriginalIds: List<Long>,
)

/**
 * Private vault backed by Android Keystore AES-256-GCM.
 * Files stay encrypted in `filesDir/vault/` and are decrypted only in memory when viewed.
 */
class VaultManager(
    private val context: Context,
    private val vaultDao: VaultDao,
) {
    private val vaultDir: File
        get() = File(context.filesDir, "vault").apply { mkdirs() }

    fun observeVaultItems(): Flow<List<VaultItem>> =
        vaultDao.observeAllVaultItems().map { rows -> rows.map { it.toDomain() } }

    suspend fun hideToVault(items: List<MediaItem>): VaultHideResult = withContext(Dispatchers.IO) {
        if (items.isEmpty()) return@withContext VaultHideResult(0, null, emptyList())

        val key = getOrCreateKey()
        val resolver = context.contentResolver
        val entities = mutableListOf<VaultItemEntity>()
        val succeededOriginals = mutableListOf<MediaItem>()
        val now = System.currentTimeMillis()

        for (item in items) {
            val vaultId = UUID.randomUUID().toString()
            val encFile = File(vaultDir, "$vaultId.enc")
            val thumbFile = File(vaultDir, "$vaultId.thumb.enc")
            val uri = Uri.parse(item.contentUri)

            val encryptedOk = runCatching {
                resolver.openInputStream(uri)?.use { input ->
                    encryptStreamToFile(key, input, encFile)
                } != null
            }.getOrDefault(false)

            if (!encryptedOk) {
                runCatching { encFile.delete() }
                continue
            }

            // Generate encrypted 256px thumbnail for fast vault grid scrolling.
            runCatching {
                val bmp = resolver.loadThumbnail(uri, Size(256, 256), null)
                try {
                    val baos = ByteArrayOutputStream()
                    bmp.compress(Bitmap.CompressFormat.JPEG, 82, baos)
                    encryptBytesToFile(key, baos.toByteArray(), thumbFile)
                } finally {
                    bmp.recycle()
                }
            }

            entities.add(
                VaultItemEntity(
                    vaultId = vaultId,
                    displayName = item.displayName,
                    mediaType = item.mediaType.code,
                    mimeType = item.mimeType,
                    sizeBytes = item.sizeBytes,
                    width = item.width,
                    height = item.height,
                    dateTakenMs = item.dateTakenMs,
                    hiddenAtMs = now,
                ),
            )
            succeededOriginals.add(item)
        }

        if (entities.isEmpty()) {
            return@withContext VaultHideResult(0, null, emptyList())
        }

        vaultDao.insertAll(entities)

        val deleteSender = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val uris = succeededOriginals.map { Uri.parse(it.contentUri) }
            MediaStore.createDeleteRequest(resolver, uris).intentSender
        } else {
            for (orig in succeededOriginals) {
                runCatching { resolver.delete(Uri.parse(orig.contentUri), null, null) }
            }
            null
        }

        VaultHideResult(
            hiddenCount = entities.size,
            deleteOriginalIntentSender = deleteSender,
            hiddenOriginalIds = succeededOriginals.map { it.mediaId },
        )
    }

    suspend fun decryptThumbnailBytes(vaultId: String): ByteArray? = withContext(Dispatchers.IO) {
        val thumbFile = File(vaultDir, "$vaultId.thumb.enc")
        val target = if (thumbFile.exists()) thumbFile else File(vaultDir, "$vaultId.enc")
        if (!target.exists()) return@withContext null
        runCatching { decryptFileToBytes(getOrCreateKey(), target) }.getOrNull()
    }

    suspend fun decryptFullBytes(vaultId: String): ByteArray? = withContext(Dispatchers.IO) {
        val encFile = File(vaultDir, "$vaultId.enc")
        if (!encFile.exists()) return@withContext null
        runCatching { decryptFileToBytes(getOrCreateKey(), encFile) }.getOrNull()
    }

    suspend fun decryptToTempFile(vaultId: String, extension: String = "mp4"): File? = withContext(Dispatchers.IO) {
        val encFile = File(vaultDir, "$vaultId.enc")
        if (!encFile.exists()) return@withContext null
        runCatching {
            val playDir = File(context.cacheDir, "vault_play").apply { mkdirs() }
            val temp = File(playDir, "${vaultId}_${System.currentTimeMillis()}.$extension")
            FileOutputStream(temp).use { out ->
                decryptFileToStream(getOrCreateKey(), encFile, out)
            }
            temp
        }.getOrNull()
    }

    suspend fun restoreFromVault(items: List<VaultItem>): Int = withContext(Dispatchers.IO) {
        if (items.isEmpty()) return@withContext 0
        val key = getOrCreateKey()
        val resolver = context.contentResolver
        val restoredIds = mutableListOf<String>()

        for (item in items) {
            val encFile = File(vaultDir, "${item.vaultId}.enc")
            if (!encFile.exists()) {
                restoredIds.add(item.vaultId)
                continue
            }

            val isVideo = item.mediaType == MediaType.VIDEO
            val baseDir = if (isVideo) Environment.DIRECTORY_MOVIES else Environment.DIRECTORY_PICTURES
            val collection = if (isVideo) {
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            } else {
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            }

            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, item.displayName)
                put(MediaStore.MediaColumns.MIME_TYPE, item.mimeType)
                put(MediaStore.MediaColumns.RELATIVE_PATH, "$baseDir/Restored")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
                if (item.dateTakenMs > 0L) {
                    put(MediaStore.MediaColumns.DATE_TAKEN, item.dateTakenMs)
                }
            }

            val insertedUri = runCatching { resolver.insert(collection, values) }.getOrNull() ?: continue
            val ok = runCatching {
                resolver.openOutputStream(insertedUri)?.use { out ->
                    decryptFileToStream(key, encFile, out)
                } != null
            }.getOrDefault(false)

            if (ok) {
                resolver.update(
                    insertedUri,
                    ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) },
                    null,
                    null,
                )
                runCatching { encFile.delete() }
                runCatching { File(vaultDir, "${item.vaultId}.thumb.enc").delete() }
                restoredIds.add(item.vaultId)
            } else {
                runCatching { resolver.delete(insertedUri, null, null) }
            }
        }

        if (restoredIds.isNotEmpty()) {
            vaultDao.deleteByIds(restoredIds)
        }
        restoredIds.size
    }

    suspend fun deletePermanently(vaultIds: List<String>) = withContext(Dispatchers.IO) {
        if (vaultIds.isEmpty()) return@withContext
        for (id in vaultIds) {
            runCatching { File(vaultDir, "$id.enc").delete() }
            runCatching { File(vaultDir, "$id.thumb.enc").delete() }
        }
        vaultDao.deleteByIds(vaultIds)
    }

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        val existing = keyStore.getKey(KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing

        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()

        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER).run {
            init(spec)
            generateKey()
        }
    }

    private fun encryptStreamToFile(key: SecretKey, input: java.io.InputStream, dest: File) {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val iv = cipher.iv
        FileOutputStream(dest).use { fos ->
            fos.write(iv.size)
            fos.write(iv)
            CipherOutputStream(fos, cipher).use { cos ->
                input.copyTo(cos, bufferSize = 64 * 1024)
            }
        }
    }

    private fun encryptBytesToFile(key: SecretKey, plain: ByteArray, dest: File) {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(plain)
        FileOutputStream(dest).use { fos ->
            fos.write(iv.size)
            fos.write(iv)
            fos.write(ciphertext)
        }
    }

    private fun decryptFileToBytes(key: SecretKey, source: File): ByteArray {
        val baos = ByteArrayOutputStream()
        decryptFileToStream(key, source, baos)
        return baos.toByteArray()
    }

    private fun decryptFileToStream(key: SecretKey, source: File, out: java.io.OutputStream) {
        FileInputStream(source).use { fis ->
            val ivLen = fis.read()
            require(ivLen in 12..16) { "Invalid IV length" }
            val iv = ByteArray(ivLen)
            var read = 0
            while (read < ivLen) {
                val n = fis.read(iv, read, ivLen - read)
                if (n < 0) error("Unexpected EOF reading IV")
                read += n
            }
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
            CipherInputStream(fis, cipher).use { cis ->
                cis.copyTo(out, bufferSize = 64 * 1024)
            }
        }
    }

    companion object {
        private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
        private const val KEY_ALIAS = "klear_gallery_vault_aes256"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
    }
}
