package com.qurangarden.app.feature

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class StorageFailureDiagnosticTest {
    @Test fun diagnosticShowsTheApplicationOperationWithoutFamilyDataOrSourceLocations() {
        val failure = IllegalStateException("PIN=7391; child=Private child; account=parent@example.com",
            IllegalArgumentException("Nested token=private-token"))
        failure.stackTrace = arrayOf(
            StackTraceElement("android.database.SQLiteDatabase", "open", "private-family.db", 7391),
            StackTraceElement("com.qurangarden.app.data.ChildAudioReaderRepository", "save", "private-child.kt", 142),
            StackTraceElement("com.qurangarden.app.feature.AppViewModel", "chooseAudioReader", "private-parent.kt", 502),
        )

        assertEquals("IllegalStateException @ com.qurangarden.app.data.ChildAudioReaderRepository.save",
            sanitizedStorageDiagnostic(failure))
    }

    @Test fun noApplicationFrameMeansOnlyTheExceptionTypeAndNeverItsNestedCause() {
        val nested = IllegalArgumentException("Password=secret")
        nested.stackTrace = arrayOf(StackTraceElement("com.qurangarden.app.privateFamily", "privatePin", "secret.kt", 42))
        val failure = IllegalStateException("private account", nested)
        failure.stackTrace = arrayOf(StackTraceElement("android.database.SQLiteDatabase", "open", "family.db", 10))

        assertEquals("IllegalStateException", sanitizedStorageDiagnostic(failure))
    }

    @Test fun diagnosticSymbolsCannotInjectMultilineOrPathContentIntoTheDebugScreen() {
        val failure = IllegalStateException("sensitive message")
        failure.stackTrace = arrayOf(StackTraceElement("com.qurangarden.app.data.Repository\n/unsafe", "load\r\n/unsafe", "secret.txt", 24))

        val code = sanitizedStorageDiagnostic(failure)
        assertEquals("IllegalStateException @ com.qurangarden.app.data.Repositoryunsafe.loadunsafe", code)
        assertFalse(code.contains("\n") || code.contains("\r") || code.contains("/") || code.contains("secret"))
    }
}
