package io.github.tomiwu.callfilter.app

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.database.Cursor
import java.io.File
import java.lang.reflect.Proxy

/** A [Context] for unit tests. It knows the granted permissions, the files directory and one preferences store. */
internal class FakeContext(
    private val granted: Set<String> = emptySet(),
    private val dir: File = File("."),
    private val preferences: SharedPreferences = FakePreferences(),
) : ContextWrapper(null) {
    override fun checkSelfPermission(permission: String): Int =
        if (permission in granted) PackageManager.PERMISSION_GRANTED else PackageManager.PERMISSION_DENIED

    override fun getFilesDir(): File = dir

    override fun getApplicationContext(): Context = this

    override fun getSharedPreferences(
        name: String,
        mode: Int,
    ): SharedPreferences = preferences
}

/** An in-memory [SharedPreferences]. */
internal class FakePreferences : SharedPreferences {
    private val values = mutableMapOf<String, Any?>()

    override fun getAll(): MutableMap<String, *> = values

    override fun getString(
        key: String,
        defValue: String?,
    ): String? = values[key] as String? ?: defValue

    override fun getStringSet(
        key: String,
        defValues: MutableSet<String>?,
    ): MutableSet<String>? = defValues

    override fun getInt(
        key: String,
        defValue: Int,
    ): Int = values[key] as Int? ?: defValue

    override fun getLong(
        key: String,
        defValue: Long,
    ): Long = defValue

    override fun getFloat(
        key: String,
        defValue: Float,
    ): Float = defValue

    override fun getBoolean(
        key: String,
        defValue: Boolean,
    ): Boolean = values[key] as Boolean? ?: defValue

    override fun contains(key: String): Boolean = key in values

    override fun edit(): SharedPreferences.Editor = FakeEditor(values)

    override fun registerOnSharedPreferenceChangeListener(
        listener: SharedPreferences.OnSharedPreferenceChangeListener,
    ) = Unit

    override fun unregisterOnSharedPreferenceChangeListener(
        listener: SharedPreferences.OnSharedPreferenceChangeListener,
    ) = Unit
}

private class FakeEditor(
    private val target: MutableMap<String, Any?>,
) : SharedPreferences.Editor {
    private val pending = mutableMapOf<String, Any?>()

    override fun putString(
        key: String,
        value: String?,
    ): SharedPreferences.Editor = also { pending[key] = value }

    override fun putStringSet(
        key: String,
        values: MutableSet<String>?,
    ): SharedPreferences.Editor = this

    override fun putInt(
        key: String,
        value: Int,
    ): SharedPreferences.Editor = also { pending[key] = value }

    override fun putLong(
        key: String,
        value: Long,
    ): SharedPreferences.Editor = this

    override fun putFloat(
        key: String,
        value: Float,
    ): SharedPreferences.Editor = this

    override fun putBoolean(
        key: String,
        value: Boolean,
    ): SharedPreferences.Editor = also { pending[key] = value }

    override fun remove(key: String): SharedPreferences.Editor = this

    override fun clear(): SharedPreferences.Editor = this

    override fun commit(): Boolean = true.also { apply() }

    override fun apply() {
        target.putAll(pending)
    }
}

/** A [Cursor] with the given text in column 0 of each row. It counts the closes. */
internal class FakeCursor(
    private val rows: List<String>,
) {
    var closes = 0
        private set

    private var position = -1

    val cursor: Cursor =
        Proxy.newProxyInstance(Cursor::class.java.classLoader, arrayOf(Cursor::class.java)) { _, method, args ->
            when (method.name) {
                "getCount" -> rows.size
                "moveToFirst" -> rows.isNotEmpty().also { position = 0 }
                "getString" -> rows[position]
                "close" -> closes += 1
                else -> null
            }
        } as Cursor
}
