package com.example.finora.ui.settings

import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import com.example.finora.R
import com.example.finora.databinding.ActivityAboutFinoraBinding

class AboutFinoraActivity : AppCompatActivity() {

    private lateinit var binding: ActivityAboutFinoraBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityAboutFinoraBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setupToolbar()
        setupVersionInfo()
    }

    private fun setupToolbar() {
        binding.toolbar.setNavigationOnClickListener {
            onBackPressedDispatcher.onBackPressed()
        }
    }

    private fun setupVersionInfo() {
        val versionName = try {
            val packageInfo = packageManager.getPackageInfo(packageName, 0)
            packageInfo.versionName
        } catch (e: Exception) {
            "6.0"
        }
        binding.tvVersion.text = getString(R.string.version_format, versionName)
    }
}
