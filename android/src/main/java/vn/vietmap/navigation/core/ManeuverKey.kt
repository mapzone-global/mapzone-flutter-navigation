package vn.vietmap.navigation.core

/**
 * Khoá tra cứu chung cho biểu tượng rẽ và câu hướng dẫn: ghép cặp (loại thao tác,
 * hướng) thành một chuỗi kiểu `turn_slight_right`.
 *
 * Máy chủ trả `type`/`modifier` viết cách ("sharp right", "on ramp", "new name"),
 * còn tên tệp biểu tượng lẫn khoá bảng dịch đều dùng gạch dưới. Chuẩn hoá đúng một
 * chỗ để hai bảng không bao giờ lệch nhau.
 */
object ManeuverKey {

    /** `("on ramp", "slight left")` → `"on_ramp_slight_left"`. */
    fun of(type: String?, modifier: String?): String =
        listOfNotNull(normalize(type), normalize(modifier)).joinToString("_")

    /** Trả về null cho chuỗi rỗng để `listOfNotNull` tự loại bỏ. */
    fun normalize(value: String?): String? = value
        ?.trim()
        ?.lowercase()
        ?.replace(' ', '_')
        ?.takeIf { it.isNotEmpty() }
}
