package com.example.finora.ui.legal

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import com.example.finora.databinding.ActivityTermsAndConditionsBinding

class TermsAndConditionsActivity : AppCompatActivity() {

    private lateinit var binding: ActivityTermsAndConditionsBinding

    private var acceptMode: Boolean =
        false


    // =========================================================
    // ON CREATE
    // =========================================================

    override fun onCreate(
        savedInstanceState: Bundle?
    ) {

        super.onCreate(savedInstanceState)

        binding =
            ActivityTermsAndConditionsBinding.inflate(
                layoutInflater
            )

        setContentView(
            binding.root
        )

        acceptMode =
            intent.getBooleanExtra(
                EXTRA_ACCEPT_MODE,
                false
            )

        setupToolbar()

        setupAcceptanceMode()

        loadTermsContent()
    }


    // =========================================================
    // TOOLBAR
    // =========================================================

    private fun setupToolbar() {

        binding.toolbar
            .setNavigationOnClickListener {

                /*
                 * If opened from Sign Up and the user presses Back
                 * without accepting, return RESULT_CANCELED.
                 *
                 * If opened from Settings/Privacy, this behaves
                 * like a normal Terms page.
                 */
                if (acceptMode) {

                    setResult(
                        Activity.RESULT_CANCELED
                    )
                }

                finish()
            }
    }


    // =========================================================
    // ACCEPTANCE MODE
    // =========================================================

    private fun setupAcceptanceMode() {

        if (acceptMode) {

            binding.btnAcceptTerms.visibility =
                View.VISIBLE

            binding.tvAcceptanceHint.visibility =
                View.VISIBLE

            binding.btnAcceptTerms
                .setOnClickListener {

                    val resultIntent =
                        Intent().apply {

                            putExtra(
                                EXTRA_TERMS_ACCEPTED,
                                true
                            )
                        }

                    setResult(
                        Activity.RESULT_OK,
                        resultIntent
                    )

                    finish()
                }

        } else {

            /*
             * When Terms & Conditions is opened from Settings,
             * users are only viewing the document.
             */
            binding.btnAcceptTerms.visibility =
                View.GONE

            binding.tvAcceptanceHint.visibility =
                View.GONE
        }
    }


    // =========================================================
    // TERMS CONTENT
    // =========================================================

    private fun loadTermsContent() {

        val terms =
            """
            Welcome to Finora. By creating an account and using the Finora application, you agree to comply with and be bound by the following Terms and Conditions. Please read them carefully before using the application.

            1. Acceptance of Terms
            By accessing, registering, or using Finora, you acknowledge that you have read, understood, and agreed to these Terms and Conditions. If you do not agree with any part of these terms, you should not use the application.

            2. Purpose of the Application
            Finora is a personal finance management application designed to help users:
            • Track income, allowances, and expenses.
            • Monitor spending habits.
            • Generate financial reports and insights.
            • Receive budgeting recommendations and notifications.
            • Manage financial records for educational and personal purposes.

            Finora supports two user roles:
            • Student – manages and monitors personal allowance and expenses.
            • Provider – manages personal finances and may monitor linked student accounts upon approval from the student.

            The application is intended to assist users in financial monitoring and does not provide professional financial, legal, or investment advice.

            3. User Responsibilities
            Users agree to:
            • Provide accurate and complete information during registration.
            • Maintain the confidentiality of their account credentials.
            • Use the application only for lawful purposes.
            • Ensure that all financial records entered into the application are truthful and accurate.
            • Immediately notify Finora of any unauthorized access to their account.

            Users are solely responsible for activities conducted under their accounts.

            4. Privacy and Data Collection
            Finora collects and stores information necessary for the functionality of the application, including:
            • User profile information
            • Expense and allowance records
            • Financial analytics data
            • Linked account information

            All collected information is handled in accordance with the application's Privacy Policy.

            5. Account Security
            Users are responsible for:
            • Keeping their passwords secure.
            • Not sharing account credentials with others.
            • Logging out from shared or public devices.

            Finora shall not be liable for losses resulting from unauthorized account access caused by user negligence.

            6. Financial Information Disclaimer
            Finora provides spending analysis, budget recommendations, forecasts, and financial insights based on user-provided data and system-generated calculations.

            Users acknowledge that:
            • Recommendations are estimates only.
            • Forecasts may not always be accurate.
            • Financial decisions should not rely solely on the application's suggestions.

            7. Linked Account Features
            For users utilizing the Provider Monitoring Feature:
            • Student users must provide consent before linking their accounts with a Provider.
            • Providers may only access financial information that the student has authorized for viewing.
            • Providers are granted read-only access and cannot modify student financial records.
            • Providers are prohibited from sharing, distributing, or misusing any student financial information obtained through the application.

            Finora reserves the right to revoke access or terminate accounts found violating these provisions.

            8. Prohibited Activities
            Users shall not:
            • Attempt to hack, reverse engineer, or disrupt the application.
            • Upload malicious software or harmful content.
            • Impersonate another person or organization.
            • Use the application for fraudulent or illegal activities.
            • Access data belonging to other users without authorization.

            Violation of these rules may result in account suspension or termination.

            9. Intellectual Property
            All application content, including but not limited to Logos, Designs, Source code, Features, Graphics, and Documentation, remain the property of Finora and its developers. Unauthorized copying, distribution, or modification is prohibited.

            10. Service Availability
            While Finora strives to provide reliable service, we do not guarantee uninterrupted availability. Temporary interruptions may occur due to system maintenance, software updates, internet connectivity issues, or technical problems beyond our control.

            11. Limitation of Liability
            Finora and its developers shall not be liable for financial losses resulting from user decisions, data loss caused by device failure or user actions, service interruptions, or unauthorized access resulting from user negligence. Users assume full responsibility for the use of the application.

            12. Termination
            Finora reserves the right to suspend or terminate user accounts that violate these Terms and Conditions without prior notice.

            13. Changes to Terms
            Finora may update these Terms and Conditions at any time. Continued use of the application after updates constitutes acceptance of the revised terms.

            14. Contact Information
            For questions, concerns, or feedback regarding these Terms and Conditions, users may contact the Finora development team through the contact information provided within the application.

            15. Agreement
            By tapping "Accept & Continue" during account registration, you confirm that you have read, understood, and agree to these Terms and Conditions.
            """.trimIndent()

        binding.tvTermsContent.text =
            terms
    }


    companion object {

        const val EXTRA_ACCEPT_MODE =
            "extra_accept_mode"

        const val EXTRA_TERMS_ACCEPTED =
            "extra_terms_accepted"
    }
}
