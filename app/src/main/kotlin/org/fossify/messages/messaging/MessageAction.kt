package org.fossify.messages.messaging

import android.content.Context
import org.fossify.commons.extensions.showErrorToast
import java.util.concurrent.CancellationException

/** UI boundary for background sends and exports. Cancellation and fatal errors belong to the caller. */
internal inline fun Context.reportMessageFailure(action: () -> Unit) {
    runCatching(action).onFailure { failure ->
        if (failure !is Exception || failure is CancellationException) throw failure
        showErrorToast(failure)
    }
}
