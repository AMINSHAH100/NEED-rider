package com.example.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.util.Base64
import android.util.Log
import com.google.android.gms.tasks.Task
import com.google.firebase.storage.FirebaseStorage
import com.google.firebase.storage.StorageMetadata
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

object RiderDocumentStorageService {
    private const val TAG = "RiderDocStorage"

    private val storage: FirebaseStorage
        get() = FirebaseStorage.getInstance()

    private suspend fun <T> Task<T>.awaitResult(): T = suspendCancellableCoroutine { cont ->
        addOnSuccessListener { result ->
            if (cont.isActive) cont.resume(result)
        }.addOnFailureListener { e ->
            if (cont.isActive) cont.resumeWithException(e)
        }
    }

    suspend fun uploadAllRegistrationDocuments(
        context: Context,
        uid: String,
        rider: RiderRegistrationData,
        settings: RiderOnboardingSettings = RiderOnboardingSettings(),
        onProgress: (completed: Int, total: Int, currentLabel: String) -> Unit
    ): UploadedRiderDocuments = withContext(Dispatchers.IO) {
        val isBicycle = rider.vehicleType.equals("Bicycle", ignoreCase = true)
        val isEuCitizen = rider.isEuCitizen
        val needSelfie = settings.requireLiveSelfieVerification
        val needCarta = settings.requireCartaIdentita
        val needPermesso = settings.requirePermesso && !isEuCitizen
        val needSim = settings.requireSimProof
        val needPatente = settings.requirePatente && !isBicycle

        data class UploadSpec(
            val key: String,
            val label: String,
            val uriString: String
        )

        val specs = mutableListOf<UploadSpec>()
        if (needSelfie && rider.selfieUri.isNotBlank()) {
            specs.add(UploadSpec("selfie", "লাইভ সেলফি", rider.selfieUri))
        }
        if (needCarta) {
            if (rider.cartaIdentitaFrontUri.isNotBlank()) {
                specs.add(UploadSpec("carta_identita_front", "Carta d'Identità (সামনে)", rider.cartaIdentitaFrontUri))
            }
            if (rider.cartaIdentitaBackUri.isNotBlank()) {
                specs.add(UploadSpec("carta_identita_back", "Carta d'Identità (পিছনে)", rider.cartaIdentitaBackUri))
            }
        }
        if (needPermesso) {
            if (rider.permessoFrontUri.isNotBlank()) {
                specs.add(UploadSpec("permesso_front", "Permesso di Soggiorno (সামনে)", rider.permessoFrontUri))
            }
            if (rider.permessoBackUri.isNotBlank()) {
                specs.add(UploadSpec("permesso_back", "Permesso di Soggiorno (পিছনে)", rider.permessoBackUri))
            }
        }
        if (needSim && rider.simOwnershipUri.isNotBlank()) {
            specs.add(UploadSpec("sim_ownership", "SIM Ownership / Contratto SIM", rider.simOwnershipUri))
        }
        if (needPatente) {
            if (rider.patenteFrontUri.isNotBlank()) {
                specs.add(UploadSpec("patente_front", "Patente (সামনে)", rider.patenteFrontUri))
            }
            if (rider.patenteBackUri.isNotBlank()) {
                specs.add(UploadSpec("patente_back", "Patente (পিছনে)", rider.patenteBackUri))
            }
        }
        if (!rider.isPlatformRider) {
            if (rider.workContractUri.isNotBlank()) {
                specs.add(UploadSpec("work_contract", "কাজের কন্ট্রাক্ট পেপার", rider.workContractUri))
            }
            if (rider.insuranceUri.isNotBlank()) {
                specs.add(UploadSpec("insurance", "বিমা ডকুমেন্ট", rider.insuranceUri))
            }
        }

        val total = specs.size
        val urls = mutableMapOf<String, String>()

        specs.forEachIndexed { index, spec ->
            onProgress(index, total, spec.label)
            val downloadUrl = uploadSingleFile(
                context = context,
                uid = uid,
                fileKey = spec.key,
                uri = Uri.parse(spec.uriString)
            )
            urls[spec.key] = downloadUrl
            onProgress(index + 1, total, spec.label)
        }

        UploadedRiderDocuments(
            isEuCitizen = isEuCitizen,
            selfieUrl = if (needSelfie) urls["selfie"].orEmpty() else "",
            cartaIdentitaFrontUrl = if (needCarta) urls["carta_identita_front"].orEmpty() else "",
            cartaIdentitaBackUrl = if (needCarta) urls["carta_identita_back"].orEmpty() else "",
            permessoFrontUrl = if (needPermesso) urls["permesso_front"].orEmpty() else "",
            permessoBackUrl = if (needPermesso) urls["permesso_back"].orEmpty() else "",
            simOwnershipUrl = if (needSim) urls["sim_ownership"].orEmpty() else "",
            patenteFrontUrl = if (needPatente) urls["patente_front"].orEmpty() else "",
            patenteBackUrl = if (needPatente) urls["patente_back"].orEmpty() else "",
            workContractUrl = if (!rider.isPlatformRider) urls["work_contract"].orEmpty() else "",
            insuranceUrl = if (!rider.isPlatformRider) urls["insurance"].orEmpty() else ""
        )
    }

    private suspend fun uploadSingleFile(
        context: Context,
        uid: String,
        fileKey: String,
        uri: Uri
    ): String {
        val resolver = context.contentResolver
        val detectedMime = resolver.getType(uri)
        val isPdf = detectedMime?.contains("pdf", ignoreCase = true) == true ||
            uri.toString().endsWith(".pdf", ignoreCase = true)

        val (bytes, contentType, extension) = if (isPdf) {
            val pdfBytes = resolver.openInputStream(uri)?.use { it.readBytes() }
                ?: throw IllegalStateException("PDF ফাইল পড়া সম্ভব হয়নি: $fileKey")
            Triple(pdfBytes, "application/pdf", "pdf")
        } else {
            val imageBytes = compressImageUri(context, uri)
                ?: resolver.openInputStream(uri)?.use { it.readBytes() }
                ?: throw IllegalStateException("ছবি পড়া সম্ভব হয়নি: $fileKey")
            Triple(imageBytes, "image/jpeg", "jpg")
        }

        val fileName = "${fileKey}_${System.currentTimeMillis()}.$extension"
        val ref = storage.reference
            .child("rider_documents")
            .child(uid)
            .child(fileName)

        val metadata = StorageMetadata.Builder()
            .setContentType(contentType)
            .build()

        Log.i(TAG, "[FirebaseStorage] Uploading $fileName (${bytes.size} bytes) to rider_documents/$uid/")
        ref.putBytes(bytes, metadata).awaitResult()
        val downloadUrl = ref.downloadUrl.awaitResult().toString()
        Log.i(TAG, "[FirebaseStorage SUCCESS] Uploaded $fileKey -> $downloadUrl")
        return downloadUrl
    }

    suspend fun uploadDeliveryProofPhoto(
        context: Context,
        orderId: String,
        uri: Uri
    ): String = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val imageBytes = compressImageUri(context, uri)
            ?: resolver.openInputStream(uri)?.use { it.readBytes() }
            ?: throw IllegalStateException("ডেলিভারি প্রুফ ছবি পড়া সম্ভব হয়নি")

        val safeOrderId = orderId.trim().replace(Regex("[^a-zA-Z0-9_-]"), "_").ifBlank { "order" }
        val fileName = "pod_${System.currentTimeMillis()}.jpg"
        val ref = storage.reference
            .child("delivery_proofs")
            .child(safeOrderId)
            .child(fileName)

        val metadata = StorageMetadata.Builder()
            .setContentType("image/jpeg")
            .build()

        Log.i(TAG, "[FirebaseStorage] Uploading POD $fileName (${imageBytes.size} bytes) to delivery_proofs/$safeOrderId/")
        ref.putBytes(imageBytes, metadata).awaitResult()
        val downloadUrl = ref.downloadUrl.awaitResult().toString()
        Log.i(TAG, "[FirebaseStorage POD SUCCESS] -> $downloadUrl")
        downloadUrl
    }

    /**
     * Uploads a payment slip image for a Cash Deposit Request.
     * Returns a pair of (slipUrl, slipAttachment). Prefers Firebase Storage URL,
     * falling back to a compact JPEG data URI if Storage rules reject the upload.
     */
    suspend fun uploadCashDepositSlip(
        context: Context,
        riderId: String,
        uri: Uri
    ): Pair<String, String> = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val imageBytes = compressImageUri(context, uri)
            ?: resolver.openInputStream(uri)?.use { it.readBytes() }
            ?: throw IllegalStateException("পেমেন্ট স্লিপ ছবি পড়া সম্ভব হয়নি")

        val safeRiderId = riderId.trim().replace(Regex("[^a-zA-Z0-9_-]"), "_").ifBlank { "rider" }
        val fileName = "slip_${System.currentTimeMillis()}.jpg"
        val ref = storage.reference
            .child("cash_deposit_slips")
            .child(safeRiderId)
            .child(fileName)

        val metadata = StorageMetadata.Builder()
            .setContentType("image/jpeg")
            .build()

        try {
            Log.i(TAG, "[FirebaseStorage] Uploading Cash Slip $fileName (${imageBytes.size} bytes) to cash_deposit_slips/$safeRiderId/")
            ref.putBytes(imageBytes, metadata).awaitResult()
            val downloadUrl = ref.downloadUrl.awaitResult().toString()
            Log.i(TAG, "[FirebaseStorage Cash Slip SUCCESS] -> $downloadUrl")
            downloadUrl to downloadUrl
        } catch (storageError: Exception) {
            Log.w(TAG, "Cash slip Firebase Storage upload failed, creating compact base64 attachment fallback: ${storageError.message}")
            val compactBytes = compressImageUri(context, uri, maxDim = 720, quality = 65) ?: imageBytes
            if (compactBytes.size > 450_000) {
                throw IllegalStateException("স্লিপ ছবি অনেক বড় ও Storage আপলোড ব্যর্থ হয়েছে: ${storageError.localizedMessage ?: storageError.message}")
            }
            val dataUri = "data:image/jpeg;base64," + Base64.encodeToString(compactBytes, Base64.NO_WRAP)
            "" to dataUri
        }
    }

    suspend fun uploadSupportChatAttachment(
        context: Context,
        riderId: String,
        uri: Uri
    ): String = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val imageBytes = compressImageUri(context, uri)
            ?: resolver.openInputStream(uri)?.use { it.readBytes() }
            ?: throw IllegalStateException("ছবি পড়া সম্ভব হয়নি")

        val safeRiderId = riderId.trim().replace(Regex("[^a-zA-Z0-9_-]"), "_").ifBlank { "rider" }
        val fileName = "support_${System.currentTimeMillis()}.jpg"
        val ref = storage.reference
            .child("support_attachments")
            .child(safeRiderId)
            .child(fileName)

        val metadata = StorageMetadata.Builder()
            .setContentType("image/jpeg")
            .build()

        try {
            Log.i(TAG, "[FirebaseStorage] Uploading Support Attachment $fileName (${imageBytes.size} bytes)")
            ref.putBytes(imageBytes, metadata).awaitResult()
            val downloadUrl = ref.downloadUrl.awaitResult().toString()
            Log.i(TAG, "[FirebaseStorage Support Attachment SUCCESS] -> $downloadUrl")
            downloadUrl
        } catch (storageError: Exception) {
            Log.w(TAG, "Support attachment Storage upload failed, using compact base64 fallback: ${storageError.message}")
            val compactBytes = compressImageUri(context, uri, maxDim = 720, quality = 65) ?: imageBytes
            if (compactBytes.size > 450_000) {
                throw IllegalStateException("ছবিটি অনেক বড় এবং আপলোড ব্যর্থ হয়েছে: ${storageError.localizedMessage ?: storageError.message}")
            }
            "data:image/jpeg;base64," + Base64.encodeToString(compactBytes, Base64.NO_WRAP)
        }
    }

    private fun compressImageUri(
        context: Context,
        uri: Uri,
        maxDim: Int = 1280,
        quality: Int = 82
    ): ByteArray? {
        return try {
            val resolver = context.contentResolver
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

            var sampleSize = 1
            while (bounds.outWidth / sampleSize > maxDim * 2 || bounds.outHeight / sampleSize > maxDim * 2) {
                sampleSize *= 2
            }

            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            val decoded = resolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, decodeOpts)
            } ?: return null

            val orientation = try {
                resolver.openInputStream(uri)?.use { input ->
                    ExifInterface(input).getAttributeInt(
                        ExifInterface.TAG_ORIENTATION,
                        ExifInterface.ORIENTATION_NORMAL
                    )
                } ?: ExifInterface.ORIENTATION_NORMAL
            } catch (_: Exception) {
                ExifInterface.ORIENTATION_NORMAL
            }

            val rotated = rotateBitmapIfNeeded(decoded, orientation)
            val scaled = if (rotated.width > maxDim || rotated.height > maxDim) {
                val ratio = minOf(maxDim.toFloat() / rotated.width, maxDim.toFloat() / rotated.height)
                Bitmap.createScaledBitmap(
                    rotated,
                    (rotated.width * ratio).toInt().coerceAtLeast(1),
                    (rotated.height * ratio).toInt().coerceAtLeast(1),
                    true
                )
            } else {
                rotated
            }

            val out = ByteArrayOutputStream()
            scaled.compress(Bitmap.CompressFormat.JPEG, quality, out)
            if (scaled != rotated) scaled.recycle()
            if (rotated != decoded) rotated.recycle()
            decoded.recycle()
            out.toByteArray()
        } catch (e: Exception) {
            Log.w(TAG, "Image compression fallback: ${e.message}")
            null
        }
    }

    private fun rotateBitmapIfNeeded(bitmap: Bitmap, orientation: Int): Bitmap {
        val degrees = when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90f
            ExifInterface.ORIENTATION_ROTATE_180 -> 180f
            ExifInterface.ORIENTATION_ROTATE_270 -> 270f
            else -> 0f
        }
        if (degrees == 0f) return bitmap
        val matrix = Matrix().apply { postRotate(degrees) }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }
}
