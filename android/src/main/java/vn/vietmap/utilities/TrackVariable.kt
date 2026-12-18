package vn.vietmap.utilities

class TrackVariable<T>(initialValue: T? = null, private val onChange: ((T?) -> Unit)? = null) {

    var value: T? = initialValue
        get() = field
        set(value) {
            field = value
            lastModified = System.currentTimeMillis()
            onChange?.invoke(value)
        }

    var lastModified: Long = System.currentTimeMillis()
        private set
}