package com.example.pulsetrack.sync

import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.util.UUID

class SessionVaultTest {
    @Test fun encryptedRoundTripAndInvalidation() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val alias = "vault-test-${UUID.randomUUID()}"
        val storage = SessionVault(context, alias)
        val file = File(context.noBackupFilesDir, alias)
        val token = UUID.randomUUID().toString()
        val session = Session(token, UUID.randomUUID().toString(), "test")
        val keys = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        try {
            storage.save(session)
            assertTrue(keys.containsAlias(alias))
            assertFalse(file.readText().contains(token))
            assertTrue(SessionVault(context, alias).read()?.accessToken == token)
            file.writeBytes(byteArrayOf(1))
            assertThrows(GeneralSecurityException::class.java) { storage.read() }
            assertNull(storage.read())
            storage.save(session)
            storage.clear()
            assertFalse(file.exists())
            assertFalse(keys.containsAlias(alias))
        } finally {
            storage.clear()
        }
    }
}
