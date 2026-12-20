package dev.shino.nasflow

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

private val Context.servers by preferencesDataStore("connections")

/** Encrypt the whole list, including usernames, hostnames and directory names. */
internal class ServerStore(private val context: Context) {
    private val field = stringPreferencesKey("profiles_v1")
    private val alias = "nasflow.profiles.v1"
    private val columnKey = intPreferencesKey("waterfall_columns")
    private val sortKey = stringPreferencesKey("photo_sort_field")
    private val descendingKey = booleanPreferencesKey("photo_sort_descending")

    suspend fun loadOrder(): PhotoOrder {
        val prefs = context.servers.data.first()
        val field = SortField.entries.firstOrNull { it.name == prefs[sortKey] } ?: SortField.MODIFIED
        return PhotoOrder(field, prefs[descendingKey] ?: true)
    }

    suspend fun saveOrder(order: PhotoOrder) {
        context.servers.edit {
            it[sortKey] = order.field.name
            it[descendingKey] = order.descending
        }
    }

    suspend fun loadColumns() = (context.servers.data.first()[columnKey] ?: defaultColumns).coerceIn(columnRange)

    suspend fun saveColumns(count: Int) {
        require(count in columnRange)
        context.servers.edit { it[columnKey] = count }
    }

    private fun key(create: Boolean): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(alias, null) as? SecretKey)?.let { return it }
        check(create) { "Missing connection key" }
        val spec = KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .build()
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
            .apply { init(spec) }.generateKey()
    }

    suspend fun load(): List<Server> = withContext(Dispatchers.IO) {
        val encoded = context.servers.data.first()[field] ?: return@withContext emptyList()
        val raw = Base64.decode(encoded, Base64.NO_WRAP)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(false), GCMParameterSpec(128, raw, 0, 12))
        val array = JSONArray(String(cipher.doFinal(raw, 12, raw.size - 12), Charsets.UTF_8))
        List(array.length()) { index ->
            val obj = array.getJSONObject(index)
            Server(
                id = obj.getString("id"), name = obj.getString("name"), host = obj.getString("host"),
                port = obj.getInt("port"), share = obj.getString("share"), root = obj.getString("root"),
                user = obj.getString("user"), password = obj.getString("password"), domain = obj.getString("domain"),
            )
        }
    }

    suspend fun save(servers: List<Server>) = withContext(Dispatchers.IO) {
        val array = JSONArray()
        servers.forEach { s ->
            array.put(JSONObject().put("id", s.id).put("name", s.name).put("host", s.host)
                .put("port", s.port).put("share", s.share).put("root", s.root)
                .put("user", s.user).put("password", s.password).put("domain", s.domain))
        }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key(true))
        check(cipher.iv.size == 12)
        val payload = cipher.iv + cipher.doFinal(array.toString().toByteArray(Charsets.UTF_8))
        context.servers.edit { it[field] = Base64.encodeToString(payload, Base64.NO_WRAP) }
        Unit
    }
}
