package org.fossify.messages.activities

import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import org.fossify.commons.extensions.baseConfig
import org.fossify.commons.extensions.isAutoTheme
import org.fossify.commons.extensions.isSystemInDarkMode
import org.fossify.commons.extensions.syncGlobalConfig

class SplashActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Clear any persisted sideloading marker before initializing theme and main screen.
        baseConfig.appSideloadingStatus = 2
        syncGlobalConfig {
            if (isAutoTheme()) {
                val dark = isSystemInDarkMode()
                baseConfig.textColor = getColor(
                    if (dark) org.fossify.commons.R.color.theme_dark_text_color
                    else org.fossify.commons.R.color.theme_light_text_color,
                )
                baseConfig.backgroundColor = getColor(
                    if (dark) org.fossify.commons.R.color.theme_dark_background_color
                    else org.fossify.commons.R.color.theme_light_background_color,
                )
            }
            initActivity()
        }
    }

    private fun initActivity() {
        startActivity(Intent(this, MainActivity::class.java))
        finish()
    }
}
