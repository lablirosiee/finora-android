package com.example.finora.ui.legal

import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import com.example.finora.R
import com.example.finora.databinding.ActivityPrivacyPolicyBinding

class PrivacyPolicyActivity : AppCompatActivity() {

    private lateinit var binding: ActivityPrivacyPolicyBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityPrivacyPolicyBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.toolbar.setNavigationOnClickListener { finish() }

        val policy = """
            Last Updated: January 2026

            At Finora, accessible from our mobile application, one of our main priorities is the privacy of our users. This Privacy Policy document contains types of information that is collected and recorded by Finora and how we use it.

            1. Information We Collect
            When you register for an account, we may ask for your contact information, including items such as:
            • Name
            • Email address
            • Profile picture
            • User Role (Student or Provider)

            Financial Data:
            The application stores your allowance and expense records, including amounts, categories, dates, and receipt images (if uploaded).

            2. How We Use Your Information
            We use the information we collect in various ways, including to:
            • Provide, operate, and maintain our application.
            • Improve, personalize, and expand our application.
            • Understand and analyze how you use our application.
            • Develop new products, services, features, and functionality.
            • Send you notifications and reminders.
            • Process your transactions and manage your financial records.
            • Detect and prevent fraud.

            3. Storage and Security
            Your data is securely stored using Firebase (Cloud Firestore, Authentication, and Storage). We prioritize your data security and use industry-standard measures to protect your personal and financial information. However, no method of transmission over the internet or electronic storage is 100% secure.

            4. Sharing of Data
            Finora does not sell, trade, or rent your personal identification information to others. 
            
            Monitoring Feature: If you are a student and choose to link your account with a Provider, that Provider will have read-only access to your financial data (allowances and expenses). This link is only established with your explicit consent.

            5. Your Data Protection Rights
            You have the right to:
            • Access – You can see your data within the app.
            • Rectification – You can edit your profile and financial records.
            • Erasure – You can delete your account and all associated data through the Privacy & Security settings.

            6. Third-Party Services
            Our app uses Google ML Kit for OCR and TensorFlow Lite for financial forecasting. These services process data locally on your device or in accordance with Google's privacy policies.

            7. Changes to This Privacy Policy
            We may update our Privacy Policy from time to time. We will notify you of any changes by posting the new Privacy Policy on this page.

            8. Contact Us
            If you have any questions or suggestions about our Privacy Policy, do not hesitate to contact us at ${getString(R.string.developer_email)}.
        """.trimIndent()

        binding.tvPolicyContent.text = policy
    }
}
