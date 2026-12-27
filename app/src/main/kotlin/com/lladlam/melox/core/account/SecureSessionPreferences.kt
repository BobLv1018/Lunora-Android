package com.lladlam.melox.core.account

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import java.io.IOException
import javax.crypto.AEADBadTagException

/**
 * A keystore outage must not log the user out of every service. Existing stores use
 * the original name and alias. Only a confirmed permanent failure gets a fresh,
 * independently keyed store. The old encrypted file and the shared alias stay put.
 */
internal fun openSessionGeneration(
    fileName: String,
    directory: SharedPreferences,
    openStore: (name: String, isolated: Boolean) -> SharedPreferences,
): SharedPreferences {
    val generation = directory.getLong(fileName, 0L)
    fun name(index: Long) = if (index == 0L) fileName else "${fileName}_recovered_$index"
    try {
        return openStore(name(generation), generation != 0L)
    } catch (failure: Exception) {
        val permanent = generateSequence<Throwable>(failure) { it.cause }.take(12).any {
            it is AEADBadTagException || it is android.security.keystore.KeyPermanentlyInvalidatedException
        }
        if (!permanent) throw failure
    }
    // Do not reuse a stale pre-migration login when recovering a damaged store.
    val next = generation + 1
    val replacement = openStore(name(next), true)
    if (!replacement.edit().putBoolean("_migration_complete", true).commit() ||
        !directory.edit().putLong(fileName, next).commit()
    ) throw IOException("无法保存音乐账号存储位置")
    return replacement
}

internal object SecureSessionPreferences {
    private const val Tag = "MeloXSecurePrefs"
    private val instances = mutableMapOf<String, SharedPreferences>()
    private val migratedStores = mutableSetOf<String>()

    @Synchronized
    fun open(context: Context, legacyName: String): SharedPreferences {
        val app = context.applicationContext
        val fileName = "${legacyName}_encrypted_v1"
        val encrypted = openEncrypted(app, fileName)
        if (encrypted is InMemorySharedPreferences || fileName in migratedStores) return encrypted
        val migrated = runCatching {
            migrateSessionPreferences(
                legacy = app.getSharedPreferences(legacyName, Context.MODE_PRIVATE),
                encrypted = encrypted,
                durableDestination = true,
            )
        }.onFailure { Log.w(Tag, "Session migration for '$legacyName' deferred; preserving existing data", it) }
            .getOrDefault(false)
        if (migrated) migratedStores += fileName
        return encrypted
    }

    /** Opens an encrypted store by its exact file name, with the same recovery path. */
    @Synchronized
    fun openEncrypted(context: Context, fileName: String): SharedPreferences {
        val app = context.applicationContext
        instances[fileName]?.let { return it }
        // A request during direct boot cannot open credential-protected storage.
        // Never retain that failure after the first unlock.
        val unlocked = try {
            app.getSystemService(android.os.UserManager::class.java)?.isUserUnlocked
        } catch (_: RuntimeException) {
            false
        }
        if (unlocked == false) {
            return InMemorySharedPreferences()
        }
        val preferences = try {
            openSessionGeneration(
                fileName, app.getSharedPreferences("lunora_session_generations", Context.MODE_PRIVATE),
            ) { name, isolated -> createVerified(app, name, isolated) }
        } catch (failure: Exception) {
            // The next process can reopen the original after a transient system failure.
            Log.w(Tag, "Account store temporarily unavailable (${failure.javaClass.simpleName})")
            InMemorySharedPreferences()
        }
        instances[fileName] = preferences
        return preferences
    }

    private fun createVerified(app: Context, fileName: String, isolated: Boolean): SharedPreferences {
        val key = if (isolated) MasterKey.Builder(app, "lunora.session.$fileName") else MasterKey.Builder(app)
        val preferences = EncryptedSharedPreferences.create(
            app,
            fileName,
            key.setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build(),
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
        // Force every entry through the cipher so a corrupt value is detected now
        // rather than on the first read from the UI.
        preferences.all
        return preferences
    }

}

/**
 * Process-local [SharedPreferences] used only when the encrypted store cannot be
 * created at all. Sessions live until the process ends instead of crashing.
 */
internal class InMemorySharedPreferences : SharedPreferences {
    private val values = mutableMapOf<String, Any?>()

    override fun getAll(): MutableMap<String, *> = synchronized(values) { LinkedHashMap(values) }

    override fun getString(key: String, defValue: String?): String? =
        synchronized(values) { values[key] as? String ?: defValue }

    override fun getStringSet(key: String, defValues: MutableSet<String>?): MutableSet<String>? =
        synchronized(values) {
            @Suppress("UNCHECKED_CAST")
            (values[key] as? Set<String>)?.toMutableSet() ?: defValues
        }

    override fun getInt(key: String, defValue: Int): Int =
        synchronized(values) { values[key] as? Int ?: defValue }

    override fun getLong(key: String, defValue: Long): Long =
        synchronized(values) { values[key] as? Long ?: defValue }

    override fun getFloat(key: String, defValue: Float): Float =
        synchronized(values) { values[key] as? Float ?: defValue }

    override fun getBoolean(key: String, defValue: Boolean): Boolean =
        synchronized(values) { values[key] as? Boolean ?: defValue }

    override fun contains(key: String): Boolean = synchronized(values) { values.containsKey(key) }

    override fun edit(): SharedPreferences.Editor = Editor()

    override fun registerOnSharedPreferenceChangeListener(
        listener: SharedPreferences.OnSharedPreferenceChangeListener?,
    ) = Unit

    override fun unregisterOnSharedPreferenceChangeListener(
        listener: SharedPreferences.OnSharedPreferenceChangeListener?,
    ) = Unit

    private inner class Editor : SharedPreferences.Editor {
        private val pending = mutableMapOf<String, Any?>()
        private val removals = mutableSetOf<String>()
        private var clearRequested = false

        override fun putString(key: String, value: String?): SharedPreferences.Editor =
            apply { pending[key] = value }

        override fun putStringSet(key: String, values: MutableSet<String>?): SharedPreferences.Editor =
            apply { pending[key] = values }

        override fun putInt(key: String, value: Int): SharedPreferences.Editor = apply { pending[key] = value }

        override fun putLong(key: String, value: Long): SharedPreferences.Editor = apply { pending[key] = value }

        override fun putFloat(key: String, value: Float): SharedPreferences.Editor = apply { pending[key] = value }

        override fun putBoolean(key: String, value: Boolean): SharedPreferences.Editor =
            apply { pending[key] = value }

        override fun remove(key: String): SharedPreferences.Editor = apply { removals += key }

        override fun clear(): SharedPreferences.Editor = apply { clearRequested = true }

        override fun commit(): Boolean {
            applyChanges()
            return true
        }

        override fun apply() = applyChanges()

        private fun applyChanges() {
            synchronized(values) {
                if (clearRequested) values.clear()
                removals.forEach(values::remove)
                pending.forEach { (key, value) -> if (value == null) values.remove(key) else values[key] = value }
            }
        }
    }
}
