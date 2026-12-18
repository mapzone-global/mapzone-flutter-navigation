package vn.vietmap.navigation.core

/**
 * Câu đọc hướng dẫn tiếng Việt. Thời điểm đọc do bên gọi quyết định; ở đây chỉ dựng câu.
 *
 * Không nối `announcement` máy chủ soạn sẵn: câu dựng từ (type, modifier) + tên đường
 * để khớp với biển hướng dẫn và không đọc lặp hai lần cùng một ý.
 *
 * [distanceMeters] null nghĩa là đã sát chỗ rẽ — bỏ tiền tố khoảng cách.
 */
object SpokenInstruction {

    /**
     * Hướng rẽ dịch từ (type, modifier) rồi nối [street] — "300 mét nữa, Rẽ phải vào
     * Nguyễn Thị Minh Khai". [exit] là số lối ra ở vòng xuyến, xem
     * [VietnameseGuide.instruction].
     *
     * Không có tên đường thì bỏ đuôi "vào" — "300 mét nữa, Rẽ phải" — thay vì để câu
     * treo lửng. Bước đến nơi thì không nối tên đường. Không dựng được câu nào thì trả
     * chuỗi rỗng, không đọc mỗi khoảng cách.
     */
    fun build(
        type: String?,
        modifier: String?,
        street: String?,
        exit: Int?,
        distanceMeters: Double?,
    ): String {
        val action = VietnameseGuide.instruction(type, modifier, null, exit)
            .ifBlank { fallbackAction(type, modifier) }
        val name = if (type == MANEUVER_ARRIVE) "" else street?.trim().orEmpty()
        val sentence = if (name.isEmpty()) {
            action.trim().removeSuffix(TRAILING_INTO)
        } else {
            action + name
        }.trim()
        if (sentence.isEmpty()) return ""
        return distanceMeters?.let(VietnameseGuide::distancePrefix).orEmpty() + sentence
    }

    /**
     * Loại thao tác không có trong bảng câu đọc — hay gặp nhất là thiếu `modifier` ("turn",
     * "merge" trơn) — thì mượn mô tả chung của biển: "Rẽ vào …", "Nhập làn vào …".
     */
    private fun fallbackAction(type: String?, modifier: String?): String =
        VietnameseGuide.banner(type, modifier).takeIf { it.isNotBlank() }?.let { "$it vào " }.orEmpty()

    private const val MANEUVER_ARRIVE = "arrive"

    /** Đuôi của các câu trong bảng dịch, chờ tên đường nối vào. */
    private const val TRAILING_INTO = " vào"
}
