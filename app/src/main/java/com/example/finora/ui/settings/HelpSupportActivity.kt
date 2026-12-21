package com.example.finora.ui.settings

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.example.finora.R
import com.example.finora.databinding.ActivityHelpSupportBinding
import com.google.android.material.dialog.MaterialAlertDialogBuilder

class HelpSupportActivity : AppCompatActivity() {

    private lateinit var binding: ActivityHelpSupportBinding
    private val devEmail by lazy { getString(R.string.developer_email) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityHelpSupportBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setupToolbar()
        setupListeners()
    }

    private fun setupToolbar() {
        binding.toolbar.setNavigationOnClickListener {
            finish()
        }
    }

    private fun setupListeners() {
        binding.btnFaq.setOnClickListener {
            val faqContent = """
                1. How do I add an expense?
                Tap the '+' button on the Home screen or go to the Expenses section.
                
                2. How does allowance tracking work?
                Finora tracks your balance by subtracting your expenses from your set allowance.
                
                3. How do I link with a Provider?
                Go to 'Link Account' in Settings and share your unique ID with your provider.
                
                4. Can I use Finora offline?
                Yes, your data is saved locally and will sync when you're back online.
                
                5. How do I contact support?
                Use the 'Contact Developer' button below or email us directly.
            """.trimIndent()

            MaterialAlertDialogBuilder(this)
                .setTitle("Frequently Asked Questions")
                .setMessage(faqContent)
                .setPositiveButton("Close", null)
                .show()
        }

        binding.btnContactDeveloper.setOnClickListener {
            sendEmail("General Inquiry - Finora")
        }

        binding.btnReportBug.setOnClickListener {
            sendEmail("Bug Report - Finora")
        }

        binding.btnFeedback.setOnClickListener {
            sendEmail("Feedback - Finora")
        }
    }

    private fun sendEmail(subject: String) {
        val intent = Intent(Intent.ACTION_SENDTO).apply {
            data = Uri.parse("mailto:")
            putExtra(Intent.EXTRA_EMAIL, arrayOf(devEmail))
            putExtra(Intent.EXTRA_SUBJECT, subject)
        }
        
        try {
            startActivity(Intent.createChooser(intent, "Send email..."))
        } catch (e: Exception) {
            Toast.makeText(this, "No email client found.", Toast.LENGTH_SHORT).show()
        }
    }
}
