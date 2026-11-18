package com.zycomic.app.apk

import android.app.Application
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.network.NetworkPreferences
import exh.pref.DelegateSourcePreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import tachiyomi.core.common.preference.Preference
import tachiyomi.core.common.preference.PreferenceStore
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.addSingleton
import uy.kohesive.injekt.api.get

/**
 * 扩展运行时：把扩展会依赖的全局对象注册进 Injekt。
 *
 * 关键点是 `HttpSource.network` 会 `Injekt.get<NetworkHelper>()`——真实扩展一旦发请求就会走到，
 * 不注册就直接 `InjektionException`。同理 `ConfigurableSource` 需要 `Application`。
 *
 * 注册的都是 JVM 版实现：`Application` 是垫片，`NetworkHelper` 用我们的 OkHttp 客户端，
 * 偏好设置落在内存里（桌面端不需要持久化每个扩展的开关）。
 */
object ApkRuntime {

    private var initialized = false

    @Synchronized
    fun ensureReady() {
        if (initialized) return

        val store = MemoryPreferenceStore()
        val application = Application()

        fun register(name: String, block: () -> Unit) {
            runCatching(block).onFailure { e ->
                System.err.println("[ApkRuntime] 注册 $name 失败: ${e::class.simpleName}: ${e.message}")
            }
        }

        register("Application") { Injekt.addSingleton(application) }
        // 不少扩展在静态初始化里 Injekt.get<Json>()
        register("Json") {
            Injekt.addSingleton(
                kotlinx.serialization.json.Json {
                    ignoreUnknownKeys = true
                    isLenient = true
                },
            )
        }
        register("NetworkPreferences") { Injekt.addSingleton(NetworkPreferences(store)) }
        register("DelegateSourcePreferences") { Injekt.addSingleton(DelegateSourcePreferences(store)) }
        register("NetworkHelper") {
            Injekt.addSingleton(
                NetworkHelper(
                    context = application,
                    preferences = NetworkPreferences(store),
                    delegateSourcePreferences = DelegateSourcePreferences(store),
                ),
            )
        }

        initialized = true
    }
}

/** 内存版偏好存储：够扩展读写开关用。 */
class MemoryPreferenceStore : PreferenceStore {

    private val values = mutableMapOf<String, MutableStateFlow<Any?>>()

    @Suppress("UNCHECKED_CAST")
    private fun <T> holder(key: String, defaultValue: T): MutableStateFlow<T> =
        values.getOrPut(key) { MutableStateFlow(defaultValue) } as MutableStateFlow<T>

    override fun getString(key: String, defaultValue: String): Preference<String> =
        MemoryPreference(key, defaultValue, holder(key, defaultValue))

    override fun getLong(key: String, defaultValue: Long): Preference<Long> =
        MemoryPreference(key, defaultValue, holder(key, defaultValue))

    override fun getInt(key: String, defaultValue: Int): Preference<Int> =
        MemoryPreference(key, defaultValue, holder(key, defaultValue))

    override fun getFloat(key: String, defaultValue: Float): Preference<Float> =
        MemoryPreference(key, defaultValue, holder(key, defaultValue))

    override fun getBoolean(key: String, defaultValue: Boolean): Preference<Boolean> =
        MemoryPreference(key, defaultValue, holder(key, defaultValue))

    override fun getStringSet(key: String, defaultValue: Set<String>): Preference<Set<String>> =
        MemoryPreference(key, defaultValue, holder(key, defaultValue))

    override fun <T> getObjectFromString(
        key: String,
        defaultValue: T,
        serializer: (T) -> String,
        deserializer: (String) -> T,
    ): Preference<T> = MemoryPreference(key, defaultValue, holder(key, defaultValue))

    override fun <T> getObjectFromInt(
        key: String,
        defaultValue: T,
        serializer: (T) -> Int,
        deserializer: (Int) -> T,
    ): Preference<T> = MemoryPreference(key, defaultValue, holder(key, defaultValue))

    override fun getAll(): Map<String, *> = values.mapValues { it.value.value }
}

/** 内存实现的单值偏好。 */
private class MemoryPreference<T>(
    private val keyName: String,
    private val fallback: T,
    private val state: MutableStateFlow<T>,
) : Preference<T> {
    override fun key(): String = keyName
    override fun get(): T = state.value
    override fun set(value: T) { state.value = value }
    override fun isSet(): Boolean = state.value != fallback
    override fun delete() { state.value = fallback }
    override fun defaultValue(): T = fallback
    override fun changes(): Flow<T> = state
    override fun stateIn(scope: CoroutineScope): StateFlow<T> = state
}
