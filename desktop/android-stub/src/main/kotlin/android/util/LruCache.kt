package android.util

/** JVM 垫片：`LruCache`，简化版（不做真正的淘汰）。 */
open class LruCache<K, V>(maxSize: Int = 16) {
    private val map = LinkedHashMap<K, V>()

    open fun get(key: K): V? = map[key]
    open fun put(key: K, value: V): V? = map.put(key, value)
    open fun remove(key: K): V? = map.remove(key)
    open fun evictAll() = map.clear()
    open fun size(): Int = map.size
}