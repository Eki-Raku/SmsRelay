package org.fossify.messages.helpers

import android.content.ContextWrapper
import android.content.SharedPreferences
import java.lang.reflect.Proxy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class BlockedKeywordsTest {
    @get:Rule
    val files = TemporaryFolder()

    @Test
    fun olderBlankKeywordsDoNotMatchOrdinarySms() {
        val prefs = KeywordPreferences(setOf("", " \t", "Promotional"))
        val context = prefs.context

        assertEquals(setOf("Promotional"), Config(context).blockedKeywords)
        assertFalse(ReceiverUtils.isMessageFilteredOut(context, "Your order is ready for pickup"))
        assertTrue(ReceiverUtils.isMessageFilteredOut(context, "An example PROMOTIONAL message"))
    }

    @Test
    fun blankImportsFailWithoutChangingExistingKeywords() {
        val prefs = KeywordPreferences(setOf("existing"))
        val importer = BlockedKeywordsImporter(Config(prefs.context)) { throw AssertionError(it) }

        listOf("", " \t\n", " ,\n, ").forEach { content ->
            val file = files.newFile().apply { writeText(content) }
            assertEquals(BlockedKeywordsImporter.ImportResult.IMPORT_FAIL, importer.importBlockedKeywords(file.path))
            assertEquals(setOf("existing"), prefs.stored)
        }
    }

    @Test
    fun importWithTrailingCommaStoresOnlyValidKeywords() {
        val prefs = KeywordPreferences(setOf("", "   ", "existing"))
        val importer = BlockedKeywordsImporter(Config(prefs.context)) { throw AssertionError(it) }
        val file = files.newFile().apply { writeText(" spam , ,\nPromotion, spam,\n") }

        assertEquals(BlockedKeywordsImporter.ImportResult.IMPORT_OK, importer.importBlockedKeywords(file.path))
        assertEquals(setOf("existing", "spam", "Promotion"), prefs.stored)
        assertFalse(ReceiverUtils.isMessageFilteredOut(prefs.context, "Your appointment is confirmed"))
        assertTrue(ReceiverUtils.isMessageFilteredOut(prefs.context, "Example promotion today"))
    }

    private class KeywordPreferences(var stored: Set<String>) {
        private val editor = Proxy.newProxyInstance(
            SharedPreferences.Editor::class.java.classLoader,
            arrayOf(SharedPreferences.Editor::class.java),
        ) { proxy, method, arguments ->
            when (method.name) {
                "putStringSet" -> {
                    check(arguments[0] == BLOCKED_KEYWORDS)
                    stored = (arguments[1] as Set<*>).filterIsInstance<String>().toSet()
                    proxy
                }
                "apply" -> null
                else -> error("Unexpected editor method ${method.name}")
            }
        } as SharedPreferences.Editor

        private val preferences = Proxy.newProxyInstance(
            SharedPreferences::class.java.classLoader,
            arrayOf(SharedPreferences::class.java),
        ) { _, method, arguments ->
            when (method.name) {
                "getStringSet" -> {
                    check(arguments[0] == BLOCKED_KEYWORDS)
                    stored
                }
                "edit" -> editor
                else -> error("Unexpected preference method ${method.name}")
            }
        } as SharedPreferences

        val context = object : ContextWrapper(null) {
            override fun getApplicationContext() = this
            override fun getSharedPreferences(name: String?, mode: Int) = preferences
        }
    }
}
