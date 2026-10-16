package com.qurangarden.app.feature

/** Debug code only: never include exception messages, filenames, line numbers or nested causes. */
internal fun sanitizedStorageDiagnostic(failure: Throwable): String {
    fun symbol(value: String) = value.filter { it.isLetterOrDigit() || it in "_.$" }.take(180)
    val type = symbol(failure.javaClass.simpleName).ifEmpty { "Exception" }
    val frame = failure.stackTrace.firstOrNull { it.className.startsWith("com.qurangarden.app.") }
        ?: return type
    return "$type @ ${symbol(frame.className)}.${symbol(frame.methodName)}"
}
