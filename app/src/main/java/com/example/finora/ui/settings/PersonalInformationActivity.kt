package com.example.finora.ui.settings

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.util.Log
import android.util.TypedValue
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import androidx.exifinterface.media.ExifInterface
import androidx.lifecycle.lifecycleScope
import com.bumptech.glide.Glide
import com.bumptech.glide.signature.ObjectKey
import com.example.finora.R
import com.example.finora.data.repository.AuthRepository
import com.example.finora.databinding.ActivityPersonalInformationBinding
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlin.math.max

class PersonalInformationActivity : AppCompatActivity() {

    private lateinit var binding:
            ActivityPersonalInformationBinding

    private val authRepository =
        AuthRepository()

    private val auth =
        FirebaseAuth.getInstance()

    private var tempImageUri: Uri? =
        null

    companion object {

        private const val TAG =
            "PersonalInformation"

        private const val PROFILE_UPLOAD_URL =
            "https://finora-backend-1.onrender.com/profile/upload"

        private const val PROFILE_DELETE_URL =
            "https://finora-backend-1.onrender.com/profile/image"

        private const val CONNECT_TIMEOUT =
            90_000

        private const val READ_TIMEOUT =
            90_000

        private const val MAX_IMAGE_SIZE_BYTES =
            5 * 1024 * 1024

        private const val MAX_PROFILE_IMAGE_DIMENSION =
            1440

        private const val JPEG_QUALITY =
            82
    }

    // ============================================================
    // CAMERA
    // ============================================================

    private val takePhotoLauncher =
        registerForActivityResult(
            ActivityResultContracts.TakePicture()
        ) { success ->

            if (!success) {
                return@registerForActivityResult
            }

            tempImageUri?.let { uri ->

                Glide.with(this)
                    .load(uri)
                    .circleCrop()
                    .into(binding.ivProfilePic)

                uploadProfileImage(uri)
            }
        }

    // ============================================================
    // GALLERY
    // ============================================================

    private val pickImageLauncher =
        registerForActivityResult(
            ActivityResultContracts.GetContent()
        ) { uri ->

            if (uri == null) {
                return@registerForActivityResult
            }

            Glide.with(this)
                .load(uri)
                .circleCrop()
                .into(binding.ivProfilePic)

            uploadProfileImage(uri)
        }

    // ============================================================
    // ACTIVITY
    // ============================================================

    override fun onCreate(
        savedInstanceState: Bundle?
    ) {

        super.onCreate(savedInstanceState)

        binding =
            ActivityPersonalInformationBinding.inflate(
                layoutInflater
            )

        setContentView(binding.root)

        setupToolbar()
        setupListeners()
        loadUserProfile()
    }

    // ============================================================
    // TOOLBAR
    // ============================================================

    private fun setupToolbar() {

        setSupportActionBar(
            binding.toolbar
        )

        supportActionBar
            ?.setDisplayHomeAsUpEnabled(true)

        binding.toolbar
            .setNavigationOnClickListener {
                finish()
            }
    }

    // ============================================================
    // LISTENERS
    // ============================================================

    private fun setupListeners() {

        binding.btnSave
            .setOnClickListener {
                saveProfile()
            }

        binding.ivProfilePic
            .setOnClickListener {
                showProfilePictureOptions()
            }

        binding.btnEditPhoto
            .setOnClickListener {
                showProfilePictureOptions()
            }
    }

    // ============================================================
    // LOADING
    // ============================================================

    private fun showLoading(
        show: Boolean,
        message: String? = null
    ) {

        binding.loadingOverlay.visibility =
            if (show) {
                View.VISIBLE
            } else {
                View.GONE
            }

        if (!message.isNullOrBlank()) {
            binding.tvProgressMessage.text =
                message
        }
    }

    // ============================================================
    // LOAD PROFILE
    // ============================================================

    private fun loadUserProfile() {

        val currentUser =
            auth.currentUser
                ?: run {

                    Toast.makeText(
                        this,
                        "No active user found.",
                        Toast.LENGTH_SHORT
                    ).show()

                    return
                }

        showLoading(
            true,
            "Loading profile..."
        )

        lifecycleScope.launch {

            val result =
                authRepository.getUserData(
                    currentUser.uid
                )

            showLoading(false)

            result.fold(

                onSuccess = { user ->

                    binding.etFullName.setText(
                        user.name
                    )

                    binding.etEmail.setText(
                        user.email
                    )

                    binding.etAge.setText(
                        user.age.toString()
                    )

                    binding.tvRole.text =
                        user.role

                    user.createdAt
                        ?.let { timestamp ->

                            val dateFormat =
                                SimpleDateFormat(
                                    "MMM dd, yyyy",
                                    Locale.getDefault()
                                )

                            binding.tvAccountCreated.text =
                                dateFormat.format(
                                    timestamp.toDate()
                                )
                        }
                        ?: run {

                            binding.tvAccountCreated.text =
                                "N/A"
                        }

                    val profileUrl =
                        user.profileImageUrl

                    if (
                        !profileUrl.isNullOrBlank()
                    ) {

                        loadImageFromUrl(
                            profileUrl
                        )

                    } else {

                        Glide.with(
                            this@PersonalInformationActivity
                        ).clear(
                            binding.ivProfilePic
                        )

                        binding.ivProfilePic
                            .setImageResource(
                                R.drawable.ic_person
                            )
                    }
                },

                onFailure = { error ->

                    Toast.makeText(
                        this@PersonalInformationActivity,
                        error.message
                            ?: "Unable to load profile.",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            )
        }
    }

    // ============================================================
    // SAVE PROFILE INFORMATION
    // ============================================================

    private fun saveProfile() {

        val name =
            binding.etFullName
                .text
                .toString()
                .trim()

        val ageText =
            binding.etAge
                .text
                .toString()
                .trim()

        if (name.isBlank()) {

            binding.etFullName.error =
                "Name is required"

            binding.etFullName.requestFocus()

            return
        }

        val age =
            ageText.toIntOrNull()

        if (
            age == null ||
            age !in 15..100
        ) {

            binding.etAge.error =
                "Age must be between 15 and 100"

            binding.etAge.requestFocus()

            return
        }

        val currentUser =
            auth.currentUser
                ?: run {

                    Toast.makeText(
                        this,
                        "No active user found.",
                        Toast.LENGTH_SHORT
                    ).show()

                    return
                }

        showLoading(
            true,
            "Saving changes..."
        )

        binding.btnSave.isEnabled =
            false

        lifecycleScope.launch {

            try {

                val result =
                    authRepository.updateProfile(
                        uid = currentUser.uid,
                        name = name,
                        age = age
                    )

                result.fold(

                    onSuccess = {

                        Toast.makeText(
                            this@PersonalInformationActivity,
                            "Profile updated successfully",
                            Toast.LENGTH_SHORT
                        ).show()

                        finish()
                    },

                    onFailure = { error ->

                        Toast.makeText(
                            this@PersonalInformationActivity,
                            error.message
                                ?: "Profile update failed.",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                )

            } finally {

                showLoading(false)

                binding.btnSave.isEnabled =
                    true
            }
        }
    }

    // ============================================================
    // PROFILE PICTURE OPTIONS
    // ============================================================

    private fun showProfilePictureOptions() {

        val dialog =
            BottomSheetDialog(this)

        val verticalPadding =
            dpToPx(24)

        val horizontalPadding =
            dpToPx(24)

        val itemVerticalPadding =
            dpToPx(16)

        val layout =
            LinearLayout(this).apply {

                orientation =
                    LinearLayout.VERTICAL

                setPadding(
                    0,
                    verticalPadding,
                    0,
                    verticalPadding
                )
            }

        val options =
            listOf(

                "Take Photo" to {
                    openCamera()
                },

                "Choose from Gallery" to {
                    pickImageLauncher.launch(
                        "image/*"
                    )
                },

                "Remove Photo" to {
                    removeProfileImage()
                },

                "Cancel" to {
                    // Dialog closes below.
                }
            )

        options.forEach { (label, action) ->

            val item =
                TextView(this).apply {

                    text =
                        label

                    textSize =
                        16f

                    minHeight =
                        dpToPx(48)

                    setPadding(
                        horizontalPadding,
                        itemVerticalPadding,
                        horizontalPadding,
                        itemVerticalPadding
                    )

                    isClickable =
                        true

                    isFocusable =
                        true

                    val outValue =
                        TypedValue()

                    theme.resolveAttribute(
                        android.R.attr
                            .selectableItemBackground,
                        outValue,
                        true
                    )

                    if (
                        outValue.resourceId != 0
                    ) {

                        setBackgroundResource(
                            outValue.resourceId
                        )
                    }

                    layoutParams =
                        LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT
                        )

                    setOnClickListener {

                        action()

                        dialog.dismiss()
                    }
                }

            layout.addView(item)
        }

        dialog.setContentView(
            layout
        )

        dialog.show()
    }

    // ============================================================
    // CAMERA
    // ============================================================

    private fun openCamera() {

        try {

            val timeStamp =
                SimpleDateFormat(
                    "yyyyMMdd_HHmmss",
                    Locale.ROOT
                ).format(
                    Date()
                )

            val storageDirectory =
                getExternalFilesDir(
                    Environment.DIRECTORY_PICTURES
                )

            if (
                storageDirectory == null
            ) {

                Toast.makeText(
                    this,
                    "Unable to access picture storage.",
                    Toast.LENGTH_SHORT
                ).show()

                return
            }

            val photoFile =
                File.createTempFile(
                    "PROFILE_${timeStamp}_",
                    ".jpg",
                    storageDirectory
                )

            val uri =
                FileProvider.getUriForFile(
                    this,
                    "${packageName}.fileprovider",
                    photoFile
                )

            tempImageUri =
                uri

            takePhotoLauncher.launch(
                uri
            )

        } catch (
            exception: Exception
        ) {

            Log.e(
                TAG,
                "Unable to open camera.",
                exception
            )

            Toast.makeText(
                this,
                "Unable to open camera.",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    // ============================================================
    // PROFILE IMAGE UPLOAD
    // ============================================================

    private fun uploadProfileImage(
        uri: Uri
    ) {

        val currentUser =
            auth.currentUser
                ?: run {

                    Toast.makeText(
                        this,
                        "No active user found.",
                        Toast.LENGTH_SHORT
                    ).show()

                    return
                }

        showLoading(
            true,
            "Uploading profile picture..."
        )

        lifecycleScope.launch {

            try {

                // ------------------------------------------------
                // Firebase authentication token
                // ------------------------------------------------

                val idToken =
                    getFirebaseIdToken(
                        currentUser
                    )

                // ------------------------------------------------
                // Process image away from main thread
                // ------------------------------------------------

                val imageData =
                    withContext(
                        Dispatchers.IO
                    ) {

                        compressImage(
                            uri
                        )
                    }

                if (
                    imageData == null ||
                    imageData.isEmpty()
                ) {

                    throw Exception(
                        "Failed to process image."
                    )
                }

                if (
                    imageData.size >
                    MAX_IMAGE_SIZE_BYTES
                ) {

                    throw Exception(
                        "Profile image is too large."
                    )
                }

                // ------------------------------------------------
                // Backend owns:
                // 1. Cloudinary upload
                // 2. Firestore profileImageUrl update
                // ------------------------------------------------

                val downloadUrl =
                    withContext(
                        Dispatchers.IO
                    ) {

                        uploadImageToBackend(
                            idToken = idToken,
                            imageData = imageData
                        )
                    }

                showLoading(false)

                // ------------------------------------------------
                // Refresh profile image
                // ------------------------------------------------

                Glide.with(
                    this@PersonalInformationActivity
                )
                    .load(
                        downloadUrl
                    )
                    .signature(
                        ObjectKey(
                            System.currentTimeMillis()
                                .toString()
                        )
                    )
                    .placeholder(
                        R.drawable.ic_person
                    )
                    .error(
                        R.drawable.ic_person
                    )
                    .circleCrop()
                    .into(
                        binding.ivProfilePic
                    )

                Toast.makeText(
                    this@PersonalInformationActivity,
                    "Profile picture updated",
                    Toast.LENGTH_SHORT
                ).show()

            } catch (
                exception: Exception
            ) {

                Log.e(
                    TAG,
                    "Profile image upload failed.",
                    exception
                )

                showLoading(false)

                Toast.makeText(
                    this@PersonalInformationActivity,
                    exception.message
                        ?: "Failed to upload profile picture.",
                    Toast.LENGTH_LONG
                ).show()

                /*
                 * The selected image is shown immediately before
                 * uploading. If the upload fails, restore the
                 * persisted profile state.
                 */

                loadUserProfile()
            }
        }
    }

    // ============================================================
    // FIREBASE ID TOKEN
    // ============================================================

    private suspend fun getFirebaseIdToken(
        user: com.google.firebase.auth.FirebaseUser
    ): String {

        /*
         * false allows Firebase to use the currently valid token
         * and refresh it automatically when needed.
         */

        val tokenResult =
            user
                .getIdToken(false)
                .await()

        val idToken =
            tokenResult.token
                ?.trim()
                .orEmpty()

        if (
            idToken.isBlank()
        ) {

            throw Exception(
                "Unable to authenticate request."
            )
        }

        return idToken
    }

    // ============================================================
    // AUTHENTICATED MULTIPART UPLOAD
    // ============================================================

    private fun uploadImageToBackend(
        idToken: String,
        imageData: ByteArray
    ): String {

        require(
            idToken.isNotBlank()
        ) {
            "Authentication token is required."
        }

        require(
            imageData.isNotEmpty()
        ) {
            "Image data is required."
        }

        val boundary =
            "FinoraBoundary${UUID.randomUUID()}"

        val lineEnd =
            "\r\n"

        val connection =
            URL(
                PROFILE_UPLOAD_URL
            )
                .openConnection()
                    as HttpURLConnection

        try {

            connection.requestMethod =
                "POST"

            connection.connectTimeout =
                CONNECT_TIMEOUT

            connection.readTimeout =
                READ_TIMEOUT

            connection.doInput =
                true

            connection.doOutput =
                true

            connection.useCaches =
                false

            // ----------------------------------------------------
            // Headers
            // ----------------------------------------------------

            connection.setRequestProperty(
                "Accept",
                "application/json"
            )

            connection.setRequestProperty(
                "Authorization",
                "Bearer $idToken"
            )

            connection.setRequestProperty(
                "Content-Type",
                "multipart/form-data; boundary=$boundary"
            )

            // ----------------------------------------------------
            // Image multipart body
            // ----------------------------------------------------

            DataOutputStream(
                connection.outputStream
            ).use { output ->

                output.writeBytes(
                    "--$boundary$lineEnd"
                )

                output.writeBytes(
                    "Content-Disposition: form-data; " +
                            "name=\"image\"; " +
                            "filename=\"profile.jpg\"" +
                            lineEnd
                )

                output.writeBytes(
                    "Content-Type: image/jpeg$lineEnd"
                )

                output.writeBytes(
                    lineEnd
                )

                output.write(
                    imageData
                )

                output.writeBytes(
                    lineEnd
                )

                output.writeBytes(
                    "--$boundary--$lineEnd"
                )

                output.flush()
            }

            val response =
                readBackendResponse(
                    connection
                )

            Log.d(
                TAG,
                "Profile upload response code=${response.code}"
            )

            if (
                response.code !in 200..299
            ) {

                throwBackendException(
                    responseCode =
                        response.code,
                    responseText =
                        response.body,
                    defaultMessage =
                        "Profile image upload failed."
                )
            }

            val json =
                JSONObject(
                    response.body
                )

            if (
                !json.optBoolean(
                    "success",
                    false
                )
            ) {

                throw Exception(
                    "Finora server rejected the image."
                )
            }

            val profileImageUrl =
                json.optString(
                    "profileImageUrl",
                    ""
                ).trim()

            if (
                profileImageUrl.isBlank()
            ) {

                throw Exception(
                    "Server did not return a profile image URL."
                )
            }

            return profileImageUrl

        } finally {

            connection.disconnect()
        }
    }

    // ============================================================
    // REMOVE PROFILE IMAGE
    // ============================================================

    private fun removeProfileImage() {

        val currentUser =
            auth.currentUser
                ?: run {

                    Toast.makeText(
                        this,
                        "No active user found.",
                        Toast.LENGTH_SHORT
                    ).show()

                    return
                }

        showLoading(
            true,
            "Removing profile picture..."
        )

        lifecycleScope.launch {

            try {

                val idToken =
                    getFirebaseIdToken(
                        currentUser
                    )

                // ------------------------------------------------
                // Backend owns:
                // 1. Cloudinary deletion
                // 2. Firestore profileImageUrl cleanup
                // ------------------------------------------------

                withContext(
                    Dispatchers.IO
                ) {

                    deleteProfileImageFromBackend(
                        idToken
                    )
                }

                showLoading(false)

                Glide.with(
                    this@PersonalInformationActivity
                ).clear(
                    binding.ivProfilePic
                )

                binding.ivProfilePic
                    .setImageResource(
                        R.drawable.ic_person
                    )

                Toast.makeText(
                    this@PersonalInformationActivity,
                    "Profile picture removed",
                    Toast.LENGTH_SHORT
                ).show()

            } catch (
                exception: Exception
            ) {

                Log.e(
                    TAG,
                    "Failed to remove profile image.",
                    exception
                )

                showLoading(false)

                Toast.makeText(
                    this@PersonalInformationActivity,
                    exception.message
                        ?: "Failed to remove profile picture.",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    // ============================================================
    // AUTHENTICATED PROFILE DELETE
    // ============================================================

    private fun deleteProfileImageFromBackend(
        idToken: String
    ) {

        require(
            idToken.isNotBlank()
        ) {
            "Authentication token is required."
        }

        val connection =
            URL(
                PROFILE_DELETE_URL
            )
                .openConnection()
                    as HttpURLConnection

        try {

            connection.requestMethod =
                "DELETE"

            connection.connectTimeout =
                CONNECT_TIMEOUT

            connection.readTimeout =
                READ_TIMEOUT

            connection.doInput =
                true

            connection.doOutput =
                false

            connection.useCaches =
                false

            connection.setRequestProperty(
                "Accept",
                "application/json"
            )

            connection.setRequestProperty(
                "Authorization",
                "Bearer $idToken"
            )

            val response =
                readBackendResponse(
                    connection
                )

            Log.d(
                TAG,
                "Profile delete response code=${response.code}"
            )

            if (
                response.code !in 200..299
            ) {

                throwBackendException(
                    responseCode =
                        response.code,
                    responseText =
                        response.body,
                    defaultMessage =
                        "Failed to remove profile picture."
                )
            }

            val json =
                JSONObject(
                    response.body
                )

            if (
                !json.optBoolean(
                    "success",
                    false
                )
            ) {

                throw Exception(
                    "Finora server could not remove the profile picture."
                )
            }

        } finally {

            connection.disconnect()
        }
    }

    // ============================================================
    // BACKEND RESPONSE
    // ============================================================

    private data class BackendResponse(
        val code: Int,
        val body: String
    )

    private fun readBackendResponse(
        connection: HttpURLConnection
    ): BackendResponse {

        val responseCode =
            connection.responseCode

        val stream =
            if (
                responseCode in 200..299
            ) {

                connection.inputStream

            } else {

                connection.errorStream
            }

        val responseText =
            stream
                ?.bufferedReader()
                ?.use {
                    it.readText()
                }
                .orEmpty()

        return BackendResponse(
            code = responseCode,
            body = responseText
        )
    }

    // ============================================================
    // BACKEND ERROR HANDLING
    // ============================================================

    private fun throwBackendException(
        responseCode: Int,
        responseText: String,
        defaultMessage: String
    ): Nothing {

        val detail =
            try {

                JSONObject(
                    responseText
                )
                    .optString(
                        "detail",
                        ""
                    )
                    .trim()

            } catch (
                _: Exception
            ) {

                ""
            }

        val message =
            when (
                responseCode
            ) {

                HttpURLConnection.HTTP_UNAUTHORIZED ->
                    "Your session has expired. Please sign in again."

                HttpURLConnection.HTTP_FORBIDDEN ->
                    "You are not allowed to perform this action."

                HttpURLConnection.HTTP_BAD_REQUEST ->
                    if (
                        detail.isNotBlank()
                    ) {
                        detail
                    } else {
                        "The request was invalid."
                    }

                413 ->
                    "Profile image is too large."

                in 500..599 ->
                    "Finora server is temporarily unable to process this request."

                else ->
                    if (
                        detail.isNotBlank()
                    ) {
                        detail
                    } else {
                        defaultMessage
                    }
            }

        throw Exception(
            message
        )
    }

    // ============================================================
    // IMAGE PROCESSING
    // ============================================================

    private fun compressImage(
        uri: Uri
    ): ByteArray? {

        var decodedBitmap: Bitmap? =
            null

        var rotatedBitmap: Bitmap? =
            null

        var resizedBitmap: Bitmap? =
            null

        return try {

            // ----------------------------------------------------
            // Read image dimensions without loading full bitmap
            // ----------------------------------------------------

            val boundsOptions =
                BitmapFactory.Options().apply {

                    inJustDecodeBounds =
                        true
                }

            contentResolver
                .openInputStream(uri)
                ?.use { inputStream ->

                    BitmapFactory.decodeStream(
                        inputStream,
                        null,
                        boundsOptions
                    )
                }

            if (
                boundsOptions.outWidth <= 0 ||
                boundsOptions.outHeight <= 0
            ) {

                return null
            }

            // ----------------------------------------------------
            // Downsample large images
            // ----------------------------------------------------

            val sampleSize =
                calculateInSampleSize(
                    width =
                        boundsOptions.outWidth,
                    height =
                        boundsOptions.outHeight,
                    maxDimension =
                        MAX_PROFILE_IMAGE_DIMENSION
                )

            val decodeOptions =
                BitmapFactory.Options().apply {

                    inSampleSize =
                        sampleSize

                    inPreferredConfig =
                        Bitmap.Config.ARGB_8888
                }

            decodedBitmap =
                contentResolver
                    .openInputStream(uri)
                    ?.use { inputStream ->

                        BitmapFactory.decodeStream(
                            inputStream,
                            null,
                            decodeOptions
                        )
                    }
                    ?: return null

            // ----------------------------------------------------
            // Correct camera/gallery EXIF orientation
            // ----------------------------------------------------

            rotatedBitmap =
                applyExifRotation(
                    uri =
                        uri,
                    bitmap =
                        decodedBitmap
                )

            // ----------------------------------------------------
            // Cap final dimensions
            // ----------------------------------------------------

            resizedBitmap =
                resizeBitmapIfNeeded(
                    rotatedBitmap
                )

            // ----------------------------------------------------
            // JPEG compression
            // ----------------------------------------------------

            ByteArrayOutputStream()
                .use { outputStream ->

                    val compressed =
                        resizedBitmap.compress(
                            Bitmap.CompressFormat.JPEG,
                            JPEG_QUALITY,
                            outputStream
                        )

                    if (!compressed) {
                        return null
                    }

                    outputStream.toByteArray()
                }

        } catch (
            exception: Exception
        ) {

            Log.e(
                TAG,
                "Image compression failed.",
                exception
            )

            null

        } finally {

            /*
             * Recycle only distinct bitmap instances.
             */

            val resized =
                resizedBitmap

            val rotated =
                rotatedBitmap

            val decoded =
                decodedBitmap

            if (
                resized != null &&
                resized !== rotated &&
                !resized.isRecycled
            ) {

                resized.recycle()
            }

            if (
                rotated != null &&
                rotated !== decoded &&
                !rotated.isRecycled
            ) {

                rotated.recycle()
            }

            if (
                decoded != null &&
                !decoded.isRecycled
            ) {

                decoded.recycle()
            }
        }
    }

    // ============================================================
    // IMAGE DOWNSAMPLING
    // ============================================================

    private fun calculateInSampleSize(
        width: Int,
        height: Int,
        maxDimension: Int
    ): Int {

        var sampleSize =
            1

        var currentWidth =
            width

        var currentHeight =
            height

        while (
            max(
                currentWidth,
                currentHeight
            ) >
            maxDimension * 2
        ) {

            sampleSize *=
                2

            currentWidth /=
                2

            currentHeight /=
                2
        }

        return sampleSize
    }

    // ============================================================
    // EXIF ORIENTATION
    // ============================================================

    private fun applyExifRotation(
        uri: Uri,
        bitmap: Bitmap
    ): Bitmap {

        val orientation =
            try {

                contentResolver
                    .openInputStream(uri)
                    ?.use { inputStream ->

                        ExifInterface(
                            inputStream
                        ).getAttributeInt(
                            ExifInterface.TAG_ORIENTATION,
                            ExifInterface.ORIENTATION_NORMAL
                        )
                    }
                    ?: ExifInterface.ORIENTATION_NORMAL

            } catch (
                exception: Exception
            ) {

                Log.w(
                    TAG,
                    "Unable to read EXIF orientation.",
                    exception
                )

                ExifInterface.ORIENTATION_NORMAL
            }

        val matrix =
            Matrix()

        when (
            orientation
        ) {

            ExifInterface.ORIENTATION_NORMAL ->
                return bitmap

            ExifInterface.ORIENTATION_ROTATE_90 ->
                matrix.postRotate(
                    90f
                )

            ExifInterface.ORIENTATION_ROTATE_180 ->
                matrix.postRotate(
                    180f
                )

            ExifInterface.ORIENTATION_ROTATE_270 ->
                matrix.postRotate(
                    270f
                )

            ExifInterface.ORIENTATION_FLIP_HORIZONTAL ->
                matrix.postScale(
                    -1f,
                    1f
                )

            ExifInterface.ORIENTATION_FLIP_VERTICAL ->
                matrix.postScale(
                    1f,
                    -1f
                )

            ExifInterface.ORIENTATION_TRANSPOSE -> {

                matrix.postRotate(
                    90f
                )

                matrix.postScale(
                    -1f,
                    1f
                )
            }

            ExifInterface.ORIENTATION_TRANSVERSE -> {

                matrix.postRotate(
                    270f
                )

                matrix.postScale(
                    -1f,
                    1f
                )
            }

            else ->
                return bitmap
        }

        return Bitmap.createBitmap(
            bitmap,
            0,
            0,
            bitmap.width,
            bitmap.height,
            matrix,
            true
        )
    }

    // ============================================================
    // FINAL RESIZE
    // ============================================================

    private fun resizeBitmapIfNeeded(
        bitmap: Bitmap
    ): Bitmap {

        val largestDimension =
            max(
                bitmap.width,
                bitmap.height
            )

        if (
            largestDimension <=
            MAX_PROFILE_IMAGE_DIMENSION
        ) {

            return bitmap
        }

        val scale =
            MAX_PROFILE_IMAGE_DIMENSION
                .toFloat() /
                    largestDimension
                        .toFloat()

        val targetWidth =
            (
                    bitmap.width *
                            scale
                    )
                .toInt()
                .coerceAtLeast(1)

        val targetHeight =
            (
                    bitmap.height *
                            scale
                    )
                .toInt()
                .coerceAtLeast(1)

        return Bitmap.createScaledBitmap(
            bitmap,
            targetWidth,
            targetHeight,
            true
        )
    }

    // ============================================================
    // GLIDE
    // ============================================================

    private fun loadImageFromUrl(
        url: String
    ) {

        Glide.with(this)
            .load(url)
            .signature(
                ObjectKey(
                    url
                )
            )
            .placeholder(
                R.drawable.ic_person
            )
            .error(
                R.drawable.ic_person
            )
            .circleCrop()
            .into(
                binding.ivProfilePic
            )
    }

    // ============================================================
    // DP HELPER
    // ============================================================

    private fun dpToPx(
        dp: Int
    ): Int {

        return TypedValue
            .applyDimension(
                TypedValue.COMPLEX_UNIT_DIP,
                dp.toFloat(),
                resources.displayMetrics
            )
            .toInt()
    }
}