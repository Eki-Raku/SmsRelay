package org.fossify.messages.helpers

import java.io.BufferedInputStream

private const val UTF8_BOM_BYTES = 3
private const val UTF8_BOM = 0xEFBBBF
private const val UTF16_LE_BOM = 0xFFFE
private const val UTF16_BE_BOM = 0xFEFF

internal fun BufferedInputStream.hasXmlBackupPrefix(): Boolean {
    mark(UTF8_BOM_BYTES)
    val prefix = (read() shl Byte.SIZE_BITS) or read()
    if (prefix == UTF16_BE_BOM || prefix == UTF16_LE_BOM) return true
    val marker = (prefix shl Byte.SIZE_BITS) or read()
    if (marker != UTF8_BOM) reset()
    var token = read()
    while (token >= 0 && token.toChar().isWhitespace()) token = read()
    return token == '<'.code
}
