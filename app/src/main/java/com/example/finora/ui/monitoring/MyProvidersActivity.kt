package com.example.finora.ui.monitoring

import android.graphics.Bitmap
import android.graphics.Color
import android.os.Bundle
import android.view.LayoutInflater
import android.widget.Toast
import androidx.activity.viewModels
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.finora.databinding.ActivityMyProvidersBinding
import com.example.finora.databinding.DialogQrCodeBinding
import com.google.firebase.auth.FirebaseAuth
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter

class MyProvidersActivity : AppCompatActivity() {
    private lateinit var binding: ActivityMyProvidersBinding
    private val viewModel: StudentMonitoringViewModel by viewModels()

    private lateinit var incomingAdapter: IncomingRequestAdapter
    private lateinit var connectedAdapter: ConnectedProviderAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMyProvidersBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setupRecyclerViews()
        setupListeners()
        observeViewModel()

        viewModel.fetchPendingRequests()
        viewModel.fetchLinkedProviders()
    }

    private fun setupRecyclerViews() {
        incomingAdapter = IncomingRequestAdapter(
            onAccept = { request ->
                if (viewModel.loading.value != true) {
                    viewModel.handleRequest(
                        requestId = request.requestId,
                        status = "Approved"
                    )
                }
            },
            onDecline = { request ->
                if (viewModel.loading.value != true) {
                    viewModel.handleRequest(
                        requestId = request.requestId,
                        status = "Declined"
                    )
                }
            }
        )

        binding.rvIncomingRequests.apply {
            layoutManager = LinearLayoutManager(this@MyProvidersActivity)
            adapter = incomingAdapter
        }

        connectedAdapter = ConnectedProviderAdapter(
            onUnlink = { provider ->
                if (viewModel.loading.value != true) {
                    viewModel.unlinkProvider(provider.providerId)
                }
            }
        )

        binding.rvConnectedProviders.apply {
            layoutManager = LinearLayoutManager(this@MyProvidersActivity)
            adapter = connectedAdapter
        }
    }

    private fun observeViewModel() {
        viewModel.pendingRequests.observe(this) {
            incomingAdapter.submitList(it)
        }
        viewModel.linkedProviders.observe(this) {
            connectedAdapter.submitList(it)
        }
        viewModel.toastMessage.observe(this) {
            if (it != null) Toast.makeText(this, it, Toast.LENGTH_SHORT).show()
        }
        viewModel.error.observe(this) {
            if (it != null) Toast.makeText(this, it, Toast.LENGTH_LONG).show()
        }
    }

    private fun setupListeners() {
        binding.btnGenerateQR.setOnClickListener {
            showQRCodeDialog()
        }
    }

    private fun showQRCodeDialog() {
        val studentId = viewModel.getStudentUid() ?: return
        val bitmap = generateQRCode(studentId)
        
        val dialogBinding = DialogQrCodeBinding.inflate(LayoutInflater.from(this))
        dialogBinding.ivQRCode.setImageBitmap(bitmap)
        
        val dialog = AlertDialog.Builder(this)
            .setView(dialogBinding.root)
            .create()
        
        dialogBinding.btnClose.setOnClickListener { dialog.dismiss() }
        dialog.show()
    }

    private fun generateQRCode(text: String): Bitmap {
        val writer = QRCodeWriter()
        val bitMatrix = writer.encode(text, BarcodeFormat.QR_CODE, 512, 512)
        val width = bitMatrix.width
        val height = bitMatrix.height
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.RGB_565)
        for (x in 0 until width) {
            for (y in 0 until height) {
                bitmap.setPixel(x, y, if (bitMatrix.get(x, y)) Color.BLACK else Color.WHITE)
            }
        }
        return bitmap
    }
}
