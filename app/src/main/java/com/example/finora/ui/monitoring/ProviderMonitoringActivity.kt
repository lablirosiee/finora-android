package com.example.finora.ui.monitoring

import android.content.Intent
import android.graphics.BitmapFactory
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.widget.ArrayAdapter
import android.widget.Toast
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.finora.R
import com.example.finora.databinding.ActivityStudentMonitoringBinding
import com.example.finora.databinding.DialogLinkRequestBinding
import com.example.finora.ui.settings.SettingsActivity
import com.example.finora.utils.NavigationHelper
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanIntentResult
import com.journeyapps.barcodescanner.ScanOptions

class ProviderMonitoringActivity : AppCompatActivity() {

    private lateinit var binding: ActivityStudentMonitoringBinding

    private val viewModel: ProviderMonitoringViewModel by viewModels()

    private lateinit var pendingAdapter: LinkRequestAdapter
    private lateinit var linkedAdapter: LinkedStudentAdapter
    private lateinit var searchAdapter: StudentSearchAdapter


    // =========================================================
    // LIVE QR CAMERA SCANNER
    // =========================================================

    private val qrScannerLauncher: ActivityResultLauncher<ScanOptions> =
        registerForActivityResult(
            ScanContract()
        ) { result: ScanIntentResult ->

            val qrContents =
                result.contents
                    ?.trim()
                    .orEmpty()

            if (qrContents.isNotBlank()) {

                handleScannedStudentId(
                    qrContents
                )

            } else {

                Toast.makeText(
                    this,
                    "Scan cancelled",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }


    // =========================================================
    // QR IMAGE UPLOAD / PHOTO PICKER
    // =========================================================

    private val qrImagePickerLauncher =
        registerForActivityResult(
            ActivityResultContracts.PickVisualMedia()
        ) { uri ->

            if (uri == null) {

                Toast.makeText(
                    this,
                    "No QR image selected.",
                    Toast.LENGTH_SHORT
                ).show()

                return@registerForActivityResult
            }

            decodeQrFromImage(
                uri
            )
        }


    // =========================================================
    // ON CREATE
    // =========================================================

    override fun onCreate(
        savedInstanceState: Bundle?
    ) {

        super.onCreate(savedInstanceState)

        binding =
            ActivityStudentMonitoringBinding.inflate(
                layoutInflater
            )

        setContentView(
            binding.root
        )

        setupRecyclerViews()

        setupListeners()

        setupBottomNavigation()

        observeViewModel()

        viewModel.fetchPendingRequests()

        viewModel.fetchLinkedStudents()
    }


    override fun onResume() {

        super.onResume()

        /*
         * Keep My Students visually under Settings when returning
         * from a Student Monitoring Summary.
         *
         * Directly checking the menu item avoids triggering a
         * navigation action.
         */
        binding.bottomNavigation
            .menu
            .findItem(
                R.id.nav_settings
            )
            ?.isChecked =
            true

        /*
         * IMPORTANT:
         *
         * The linked-student cards contain CURRENT-CYCLE values
         * (remaining allowance + current risk state).
         *
         * A Student's allowance may expire, be replaced, or be
         * configured while the Provider is viewing the Summary screen.
         * Refresh the cards whenever this Activity becomes visible again
         * so an ended cycle cannot keep displaying a stale balance/risk.
         */
        viewModel.fetchLinkedStudents()

        /*
         * ProviderMonitoringViewModel keeps one realtime Firestore
         * allowance listener per linked Student. After this initial
         * refresh, card balances update automatically while this
         * Activity remains open.
         */
    }


    // =========================================================
    // RECYCLER VIEWS
    // =========================================================

    private fun setupRecyclerViews() {

        pendingAdapter =
            LinkRequestAdapter { request ->

                showCancelConfirmationDialog(
                    request.requestId
                )
            }

        linkedAdapter =
            LinkedStudentAdapter { account ->

                val intent =
                    Intent(
                        this,
                        ProviderMonitoringSummaryActivity::class.java
                    )

                intent.putExtra(
                    "STUDENT_ID",
                    account.studentId
                )

                startActivity(
                    intent
                )
            }

        binding.rvPendingRequests.apply {

            layoutManager =
                LinearLayoutManager(
                    this@ProviderMonitoringActivity
                )

            adapter =
                pendingAdapter
        }

        binding.rvLinkedStudents.apply {

            layoutManager =
                LinearLayoutManager(
                    this@ProviderMonitoringActivity
                )

            adapter =
                linkedAdapter
        }

        searchAdapter =
            StudentSearchAdapter { user ->

                showLinkRequestDialog(
                    user
                )
            }

        binding.rvSearchResults.apply {

            layoutManager =
                LinearLayoutManager(
                    this@ProviderMonitoringActivity
                )

            adapter =
                searchAdapter
        }
    }


    // =========================================================
    // LISTENERS
    // =========================================================

    private fun setupListeners() {

        binding.btnSearch
            .setOnClickListener {

                val query =
                    binding.etSearch.text
                        .toString()
                        .trim()

                android.util.Log.d(
                    "SEARCH_DEBUG",
                    "Activity: Search button clicked. Query='$query'"
                )

                if (query.length >= 2) {

                    viewModel.searchStudents(
                        query
                    )

                } else {

                    binding.rvSearchResults.visibility =
                        View.GONE

                    binding.tvNoResults.visibility =
                        View.VISIBLE

                    binding.tvNoResults.text =
                        "Enter at least 2 characters."

                    Toast.makeText(
                        this,
                        "Please enter at least 2 characters",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }


        /*
         * Expert-evaluation improvement:
         *
         * The Provider may either:
         * 1. scan the Student's QR code using the camera, or
         * 2. upload a saved/screenshot QR image from the device.
         *
         * Both paths reuse the SAME handleScannedStudentId()
         * linking flow.
         */
        binding.btnScanQR
            .setOnClickListener {

                showQrSourceOptions()
            }
    }


    // =========================================================
    // QR SOURCE OPTIONS
    // =========================================================

    private fun showQrSourceOptions() {

        val options =
            arrayOf(
                "Scan with Camera",
                "Upload QR Image"
            )

        AlertDialog.Builder(this)
            .setTitle(
                "Student QR Code"
            )
            .setItems(
                options
            ) { _, which ->

                when (which) {

                    0 -> {
                        launchQrCameraScanner()
                    }

                    1 -> {
                        qrImagePickerLauncher.launch(
                            PickVisualMediaRequest(
                                ActivityResultContracts
                                    .PickVisualMedia
                                    .ImageOnly
                            )
                        )
                    }
                }
            }
            .show()
    }


    // =========================================================
    // CAMERA QR SCANNER
    // =========================================================

    private fun launchQrCameraScanner() {

        val options =
            ScanOptions()
                .apply {

                    setDesiredBarcodeFormats(
                        ScanOptions.QR_CODE
                    )

                    setPrompt(
                        "Scan Student QR Code"
                    )

                    setBeepEnabled(
                        true
                    )

                    setOrientationLocked(
                        false
                    )
                }

        qrScannerLauncher.launch(
            options
        )
    }


    // =========================================================
    // DECODE QR FROM UPLOADED IMAGE
    // =========================================================

    private fun decodeQrFromImage(
        uri: android.net.Uri
    ) {

        try {

            val inputStream =
                contentResolver.openInputStream(
                    uri
                )

            if (inputStream == null) {

                Toast.makeText(
                    this,
                    "Unable to open the selected image.",
                    Toast.LENGTH_SHORT
                ).show()

                return
            }

            val bitmap =
                inputStream.use {
                    BitmapFactory.decodeStream(
                        it
                    )
                }

            if (bitmap == null) {

                Toast.makeText(
                    this,
                    "Unable to read the selected image.",
                    Toast.LENGTH_SHORT
                ).show()

                return
            }

            val width =
                bitmap.width

            val height =
                bitmap.height

            val pixels =
                IntArray(
                    width * height
                )

            bitmap.getPixels(
                pixels,
                0,
                width,
                0,
                0,
                width,
                height
            )

            val luminanceSource =
                RGBLuminanceSource(
                    width,
                    height,
                    pixels
                )

            val binaryBitmap =
                BinaryBitmap(
                    HybridBinarizer(
                        luminanceSource
                    )
                )

            val hints =
                mapOf(
                    DecodeHintType.POSSIBLE_FORMATS to
                            listOf(
                                BarcodeFormat.QR_CODE
                            ),
                    DecodeHintType.TRY_HARDER to
                            true
                )

            val result =
                MultiFormatReader()
                    .decode(
                        binaryBitmap,
                        hints
                    )

            val qrContents =
                result.text
                    ?.trim()
                    .orEmpty()

            if (qrContents.isBlank()) {

                Toast.makeText(
                    this,
                    "No valid QR code was found in the image.",
                    Toast.LENGTH_LONG
                ).show()

                return
            }

            android.util.Log.d(
                "QR_UPLOAD_DEBUG",
                "QR image decoded successfully."
            )

            handleScannedStudentId(
                qrContents
            )

        } catch (
            exception: com.google.zxing.NotFoundException
        ) {

            android.util.Log.w(
                "QR_UPLOAD_DEBUG",
                "No QR code found in uploaded image.",
                exception
            )

            Toast.makeText(
                this,
                "No QR code was detected. Please choose a clearer Student QR image.",
                Toast.LENGTH_LONG
            ).show()

        } catch (
            exception: Exception
        ) {

            android.util.Log.e(
                "QR_UPLOAD_DEBUG",
                "Unable to decode uploaded QR image.",
                exception
            )

            Toast.makeText(
                this,
                "Unable to read the QR image. Please try another image.",
                Toast.LENGTH_LONG
            ).show()
        }
    }


    // =========================================================
    // SHARED QR RESULT HANDLER
    // =========================================================

    private fun handleScannedStudentId(
        studentId: String
    ) {

        val cleanStudentId =
            studentId.trim()

        if (cleanStudentId.isBlank()) {

            Toast.makeText(
                this,
                "Invalid Student QR code.",
                Toast.LENGTH_SHORT
            ).show()

            return
        }

        viewModel.fetchUserById(
            cleanStudentId
        ) { user ->

            if (user != null) {

                showLinkRequestDialog(
                    user
                )

            } else {

                Toast.makeText(
                    this,
                    "Student not found",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }


    // =========================================================
    // LINK REQUEST DIALOG
    // =========================================================

    private fun showLinkRequestDialog(
        student: com.example.finora.data.model.User
    ) {

        val dialogBinding =
            DialogLinkRequestBinding.inflate(
                LayoutInflater.from(
                    this
                )
            )

        dialogBinding.tvStudentName.text =
            "Link with ${student.name}"

        val relationships =
            arrayOf(
                "Parent",
                "Guardian",
                "Educator",
                "Other"
            )

        val adapter =
            ArrayAdapter(
                this,
                android.R.layout.simple_spinner_item,
                relationships
            )

        adapter.setDropDownViewResource(
            android.R.layout.simple_spinner_dropdown_item
        )

        dialogBinding.spinnerRelationship.adapter =
            adapter

        val dialog =
            AlertDialog.Builder(this)
                .setView(
                    dialogBinding.root
                )
                .create()

        dialogBinding.btnSend
            .setOnClickListener {

                val relationship =
                    dialogBinding.spinnerRelationship
                        .selectedItem
                        .toString()

                viewModel.sendLinkRequest(
                    student,
                    relationship
                )

                dialog.dismiss()
            }

        dialogBinding.btnCancel
            .setOnClickListener {

                dialog.dismiss()
            }

        dialog.show()
    }


    // =========================================================
    // CANCEL REQUEST
    // =========================================================

    private fun showCancelConfirmationDialog(
        requestId: String
    ) {

        AlertDialog.Builder(this)
            .setTitle(
                "Cancel Request"
            )
            .setMessage(
                "Are you sure you want to cancel this link request?"
            )
            .setPositiveButton(
                "Yes"
            ) { _, _ ->

                viewModel.cancelLinkRequest(
                    requestId
                )
            }
            .setNegativeButton(
                "No",
                null
            )
            .show()
    }


    // =========================================================
    // BOTTOM NAVIGATION
    // =========================================================

    private fun setupBottomNavigation() {

        NavigationHelper
            .setupProviderNavigation(
                this,
                binding.bottomNavigation
            )

        /*
         * ProviderMonitoringActivity is opened from:
         *
         * Settings -> My Students
         *
         * NavigationHelper treats unknown/non-main Activities as Home
         * by default. That caused Home to be marked as already selected
         * on this screen, so tapping Home was interpreted as a reselection
         * and did nothing.
         *
         * Mark Settings as the parent tab WITHOUT firing the navigation
         * listener. Home will then work normally on the first tap.
         */
        binding.bottomNavigation
            .menu
            .findItem(
                R.id.nav_settings
            )
            ?.isChecked =
            true

        /*
         * This screen is a child of Settings, so Settings is shown as the
         * selected parent tab. Because NavigationHelper intentionally does
         * nothing when a selected tab is tapped again, provide a specific
         * reselection action here so tapping Settings returns to the actual
         * SettingsActivity.
         */
        binding.bottomNavigation
            .setOnItemReselectedListener { item ->

                if (
                    item.itemId ==
                    R.id.nav_settings
                ) {

                    val intent =
                        Intent(
                            this,
                            SettingsActivity::class.java
                        ).apply {

                            putExtra(
                                NavigationHelper.EXTRA_NAVIGATION_ROLE,
                                "Provider"
                            )

                            addFlags(
                                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                                        Intent.FLAG_ACTIVITY_SINGLE_TOP or
                                        Intent.FLAG_ACTIVITY_NO_ANIMATION
                            )
                        }

                    startActivity(
                        intent
                    )

                    @Suppress("DEPRECATION")
                    overridePendingTransition(
                        0,
                        0
                    )
                }
            }
    }


    // =========================================================
    // OBSERVERS
    // =========================================================

    private fun observeViewModel() {

        viewModel.loading
            .observe(this) { isLoading ->

                binding.btnSearch.isEnabled =
                    !isLoading

                binding.btnScanQR.isEnabled =
                    !isLoading
            }


        viewModel.searchResults
            .observe(this) { users ->

                android.util.Log.d(
                    "SEARCH_DEBUG",
                    "Activity: Search observer triggered. users=${users?.size}"
                )

                if (users == null) {

                    searchAdapter.submitList(
                        emptyList()
                    )

                    binding.rvSearchResults.visibility =
                        View.GONE

                    binding.tvNoResults.visibility =
                        View.GONE

                    return@observe
                }

                searchAdapter.submitList(
                    users
                )

                if (users.isEmpty()) {

                    binding.rvSearchResults.visibility =
                        View.GONE

                    binding.tvNoResults.visibility =
                        View.VISIBLE

                    binding.tvNoResults.text =
                        "No students found."

                } else {

                    binding.rvSearchResults.visibility =
                        View.VISIBLE

                    binding.tvNoResults.visibility =
                        View.GONE
                }
            }


        viewModel.pendingRequests
            .observe(this) { requests ->

                pendingAdapter.submitList(
                    requests.orEmpty()
                )

                binding.tvPendingHeader.visibility =
                    if (
                        requests.isNullOrEmpty()
                    ) {
                        View.GONE
                    } else {
                        View.VISIBLE
                    }
            }


        viewModel.linkedStudentsUI
            .observe(this) { students ->

                linkedAdapter.submitList(
                    students.orEmpty()
                )

                binding.tvLinkedHeader.visibility =
                    if (
                        students.isNullOrEmpty()
                    ) {
                        View.GONE
                    } else {
                        View.VISIBLE
                    }
            }


        viewModel.toastMessage
            .observe(this) { message ->

                message?.let {

                    Toast.makeText(
                        this,
                        it,
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }


        viewModel.error
            .observe(this) { error ->

                error?.let {

                    android.util.Log.e(
                        "SEARCH_DEBUG",
                        "Error: $it"
                    )

                    Toast.makeText(
                        this,
                        it,
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
    }
}
