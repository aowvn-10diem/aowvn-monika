@file:Suppress("PackageDirectoryMismatch")

package android.util

class LruCache<K : Any, V : Any>(private val maxSize: Int) {
    private val map = LinkedHashMap<K, V>(16, 0.75f, true)

    @Synchronized fun get(key: K): V? = map[key]
    @Synchronized fun put(key: K, value: V): V? = map.put(key, value).also { while (map.size > maxSize) map.remove(map.keys.first()) }
    @Synchronized fun evictAll() = map.clear()
}
