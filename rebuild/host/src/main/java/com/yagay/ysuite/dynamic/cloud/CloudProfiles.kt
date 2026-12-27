package com.yagay.ysuite.dynamic.cloud

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import org.json.JSONArray
import org.json.JSONObject

enum class YFilesCloudKind {
    GoogleDrive,
    Dropbox,
    OneDrive,
}

data class YFilesCloudProfile(
    val id: String =
        UUID.randomUUID().toString(),
    val name: String,
    val kind: YFilesCloudKind,
    val accessToken: String,
) { override fun toString() = "CloudProfile(id=$id, kind=$kind)" }

class CloudProfiles(
    context: Context,
    private val storageScope: String,
) {
    private val prefs =
        context.applicationContext
            .getSharedPreferences(
                storageScope,
                Context.MODE_PRIVATE,
            )

    @Synchronized fun profiles():
        List<YFilesCloudProfile> =
        runCatching {
            val array =
                JSONArray(
                    prefs.getString(
                        KEY_PROFILES,
                        "[]",
                    ),
                )
            buildList {
                for (
                    index in 0 until
                        array.length()
                ) {
                    val item =
                        array.getJSONObject(
                            index,
                        )
                    add(
                        YFilesCloudProfile(
                            id =
                                item.getString(
                                    "id",
                                ),
                            name =
                                item.getString(
                                    "name",
                                ),
                            kind =
                                YFilesCloudKind
                                    .valueOf(
                                        item.getString(
                                            "kind",
                                        ),
                                    ),
                            accessToken =
                                decrypt(
                                    item.getString(
                                        "token",
                                    ),
                                ),
                        ),
                    )
                }
            }
        }.getOrThrow()

    @Synchronized fun profile(id: String):
        YFilesCloudProfile? =
        profiles().firstOrNull {
            it.id == id
        }

    @Synchronized fun save(profile: YFilesCloudProfile) {
        val existing = profiles()
        require(existing.size < 8 || existing.any { it.id == profile.id })
        val next =
            existing
                .filterNot {
                    it.id == profile.id
                } + profile
        persist(next)
    }

    @Synchronized fun delete(id: String) {
        persist(
            profiles().filterNot {
                it.id == id
            },
        )
    }

    private fun persist(
        profiles: List<YFilesCloudProfile>,
    ) {
        val array = JSONArray()
        profiles.sortedBy {
            it.name.lowercase()
        }.forEach { profile ->
            array.put(
                JSONObject()
                    .put("id", profile.id)
                    .put(
                        "name",
                        profile.name,
                    )
                    .put(
                        "kind",
                        profile.kind.name,
                    )
                    .put(
                        "token",
                        encrypt(
                            profile.accessToken,
                        ),
                    ),
            )
        }
        check(prefs.edit()
            .putString(
                KEY_PROFILES,
                array.toString(),
            )
            .commit())
    }

    private fun encrypt(
        value: String,
    ): String {
        if (value.isBlank()) return ""
        val cipher =
            Cipher.getInstance(
                "AES/GCM/NoPadding",
            )
        cipher.init(
            Cipher.ENCRYPT_MODE,
            key(),
        )
        val encrypted =
            cipher.doFinal(
                value.toByteArray(
                    Charsets.UTF_8,
                ),
            )
        return Base64.encodeToString(
            cipher.iv + encrypted,
            Base64.NO_WRAP,
        )
    }

    private fun decrypt(
        value: String,
    ): String {
        if (value.isBlank()) return ""
        return runCatching {
            val raw =
                Base64.decode(
                    value,
                    Base64.NO_WRAP,
                )
            require(raw.size > IV_SIZE)
            val iv =
                raw.copyOfRange(
                    0,
                    IV_SIZE,
                )
            val cipher =
                Cipher.getInstance(
                    "AES/GCM/NoPadding",
                )
            cipher.init(
                Cipher.DECRYPT_MODE,
                key(),
                GCMParameterSpec(
                    128,
                    iv,
                ),
            )
            String(
                cipher.doFinal(
                    raw.copyOfRange(
                        IV_SIZE,
                        raw.size,
                    ),
                ),
                Charsets.UTF_8,
            )
        }.getOrThrow()
    }

    private fun key(): SecretKey {
        val store =
            KeyStore.getInstance(
                "AndroidKeyStore",
            ).apply { load(null) }
        val existing =
            store.getKey(
                storageScope,
                null,
            ) as? SecretKey
        if (existing != null) {
            return existing
        }
        val generator =
            KeyGenerator.getInstance(
                KeyProperties.KEY_ALGORITHM_AES,
                "AndroidKeyStore",
            )
        generator.init(
            KeyGenParameterSpec.Builder(
                storageScope,
                KeyProperties
                    .PURPOSE_ENCRYPT or
                    KeyProperties
                        .PURPOSE_DECRYPT,
            )
                .setBlockModes(
                    KeyProperties.BLOCK_MODE_GCM,
                )
                .setEncryptionPaddings(
                    KeyProperties
                        .ENCRYPTION_PADDING_NONE,
                )
                .setKeySize(256)
                .build(),
        )
        return generator.generateKey()
    }

    companion object {
        private const val KEY_PROFILES =
            "profiles"
        private const val IV_SIZE = 12
    }
}

class CloudFailure(val code:String): java.io.IOException(code)
