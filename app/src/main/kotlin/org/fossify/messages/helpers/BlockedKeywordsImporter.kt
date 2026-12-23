package org.fossify.messages.helpers

import android.app.Activity
import org.fossify.commons.extensions.showErrorToast
import org.fossify.messages.extensions.config
import java.io.File

class BlockedKeywordsImporter internal constructor(
    private val config: Config,
    private val reportError: (Exception) -> Unit,
) {
    constructor(activity: Activity) : this(activity.config, { activity.showErrorToast(it) })

    enum class ImportResult {
        IMPORT_FAIL, IMPORT_OK
    }

    fun importBlockedKeywords(path: String): ImportResult {
        return try {
            val keywords = File(path).readText().splitToSequence(BLOCKED_KEYWORDS_EXPORT_DELIMITER)
                .map(String::trim).filter(String::isNotEmpty).toSet()
            if (keywords.isEmpty()) return ImportResult.IMPORT_FAIL

            config.blockedKeywords = config.blockedKeywords + keywords
            ImportResult.IMPORT_OK
        } catch (e: Exception) {
            reportError(e)
            ImportResult.IMPORT_FAIL
        }
    }
}
