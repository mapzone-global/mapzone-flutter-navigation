package vn.vietmap.navigation.core

import java.util.Locale

/**
 * Câu hướng dẫn tiếng Việt dựng từ cặp (loại thao tác, hướng) mà máy chủ trả về.
 * Bảng dịch lấy nguyên từ bản cũ trong plugin để câu đọc lên giống hệt bản cũ.
 *
 * Có hai bảng vì hai chỗ dùng đọc khác nhau:
 * - [instruction] cho giọng nói, câu bỏ lửng ở "…vào " rồi mới nối tên đường.
 * - [banner] cho dòng thứ hai của biển hướng dẫn, câu tự đứng một mình
 *   ("Còn 300 mét, rẽ trái") nên không có đuôi "vào".
 */
object VietnameseGuide {

    /**
     * Ghép câu hướng dẫn để đọc. [distanceMeters] khác null thì thêm tiền tố
     * khoảng cách ("300 mét nữa, "), null thì chỉ trả về phần hành động.
     *
     * [exit] là số lối ra ở vòng xuyến/vòng xoay. Có số thì đọc theo lối ra thay cho
     * hướng rẽ — vòng xuyến nhiều nhánh cùng phía thì "rẽ phải" không chỉ ra được nhánh nào.
     */
    fun instruction(type: String?, modifier: String?, distanceMeters: Double?, exit: Int? = null): String {
        val key = ManeuverKey.of(type, modifier)
        if (key.isEmpty()) return ""

        val guide = roundaboutExit(type, exit)
            ?: TABLE[key]
            ?: TABLE[ManeuverKey.normalize(type)].orEmpty()
        return if (distanceMeters == null) guide else distancePrefix(distanceMeters) + guide
    }

    /** "Tại vòng xuyến, đi theo lối ra thứ 2 vào " — null khi không phải vòng xuyến hoặc thiếu số lối ra. */
    private fun roundaboutExit(type: String?, exit: Int?): String? {
        if (exit == null || exit <= 0) return null
        val place = ROUNDABOUT_PLACE[ManeuverKey.normalize(type)] ?: return null
        val ordinal = when (exit) {
            1 -> "nhất"
            4 -> "tư"
            else -> exit.toString()
        }
        return "Tại $place, đi theo lối ra thứ $ordinal vào "
    }

    /**
     * Mô tả hướng rẽ cho biển hướng dẫn — bảng `translationGuide` của plugin.
     * Không khớp cặp thì lùi về mô tả chung theo loại thao tác; không có nốt thì
     * trả chuỗi rỗng để phần gọi tự bỏ dấu phẩy đi.
     */
    fun banner(type: String?, modifier: String?): String {
        val key = ManeuverKey.of(type, modifier)
        if (key.isEmpty()) return ""

        return BANNER[key] ?: BANNER_BY_TYPE[ManeuverKey.normalize(type)].orEmpty()
    }

    /** "300 mét nữa, " hoặc "1.2 ki lô mét nữa, " — dùng cho câu đọc. */
    fun distancePrefix(distanceMeters: Double): String = if (distanceMeters < 1000) {
        "${distanceMeters.toInt()} mét nữa, "
    } else {
        "%.1f ki lô mét nữa, ".format(Locale.US, distanceMeters / 1000.0)
    }

    private val TABLE: Map<String, String> = mapOf(
        // Đến nơi
        "arrive" to "Bạn đã đến nơi",
        "arrive_left" to "Điểm đến nằm bên trái",
        "arrive_right" to "Điểm đến nằm bên phải",
        "arrive_straight" to "Điểm đến nằm phía trước",

        // Tiếp tục
        "continue" to "Tiếp tục đi vào ",
        "continue_left" to "Đi theo hướng bên trái vào ",
        "continue_right" to "Đi theo hướng bên phải vào ",
        "continue_straight" to "Đi thẳng vào ",
        "continue_uturn" to "Quay đầu lại vào ",
        "continue_sharp_left" to "Rẽ ngoặt sang trái vào ",
        "continue_sharp_right" to "Rẽ ngoặt sang phải vào ",
        "continue_slight_left" to "Đi chếch sang trái vào ",
        "continue_slight_right" to "Đi chếch sang phải vào ",

        // Rẽ
        "turn_left" to "Rẽ trái vào ",
        "turn_right" to "Rẽ phải vào ",
        "turn_sharp_left" to "Rẽ ngoặt sang trái vào ",
        "turn_sharp_right" to "Rẽ ngoặt sang phải vào ",
        "turn_slight_right" to "Rẽ chếch sang phải vào ",
        "turn_slight_left" to "Rẽ chếch sang trái vào ",
        "turn_straight" to "Tiếp tục đi thẳng vào ",
        "turn_uturn" to "Quay đầu vào ",

        // Quay đầu
        "uturn" to "Quay đầu vào ",
        "uturn_left" to "Quay đầu sang trái vào ",
        "uturn_right" to "Quay đầu sang phải vào ",

        // Xuất phát
        "depart" to "Xuất phát vào ",
        "depart_left" to "Xuất phát về hướng trái vào ",
        "depart_right" to "Xuất phát về hướng phải vào ",
        "depart_straight" to "Xuất phát đi thẳng vào ",

        // Cuối đường
        "end_of_road" to "Tại cuối đường ",
        "end_of_road_left" to "Tại cuối đường rẽ trái vào ",
        "end_of_road_right" to "Tại cuối đường rẽ phải vào ",
        "end_of_road_sharp_left" to "Tại cuối đường rẽ ngoặt trái vào ",
        "end_of_road_sharp_right" to "Tại cuối đường rẽ ngoặt phải vào ",
        "end_of_road_slight_left" to "Tại cuối đường rẽ chếch trái vào ",
        "end_of_road_slight_right" to "Tại cuối đường rẽ chếch phải vào ",
        "end_of_road_straight" to "Tại cuối đường đi thẳng vào ",
        "end_of_road_uturn" to "Tại cuối đường quay đầu vào ",

        // Ngã rẽ
        "fork_left" to "Đi theo nhánh trái vào ",
        "fork_right" to "Đi theo nhánh phải vào ",
        "fork_slight_left" to "Đi theo nhánh chếch trái vào ",
        "fork_slight_right" to "Đi theo nhánh chếch phải vào ",
        "fork_straight" to "Đi thẳng qua ngã rẽ vào ",

        // Nhập làn
        "merge_left" to "Nhập làn trái vào ",
        "merge_right" to "Nhập làn phải vào ",
        "merge_slight_left" to "Nhập làn chếch trái vào ",
        "merge_slight_right" to "Nhập làn chếch phải vào ",
        "merge_straight" to "Nhập làn đi thẳng vào ",

        // Lên cao tốc
        "on_ramp_left" to "Lên cao tốc bên trái vào ",
        "on_ramp_right" to "Lên cao tốc bên phải vào ",
        "on_ramp_sharp_left" to "Lên cao tốc ngoặt trái vào ",
        "on_ramp_sharp_right" to "Lên cao tốc ngoặt phải vào ",
        "on_ramp_slight_left" to "Lên cao tốc chếch trái vào ",
        "on_ramp_slight_right" to "Lên cao tốc chếch phải vào ",
        "on_ramp_straight" to "Lên cao tốc đi thẳng vào ",

        // Rời cao tốc
        "off_ramp_left" to "Rời cao tốc sang bên trái vào ",
        "off_ramp_right" to "Rời cao tốc sang bên phải vào ",
        "off_ramp_slight_left" to "Rời cao tốc chếch trái vào ",
        "off_ramp_slight_right" to "Rời cao tốc chếch phải vào ",

        // Lối ra
        "exit_left" to "Đi theo lối ra bên trái vào ",
        "exit_right" to "Đi theo lối ra bên phải vào ",
        "exit_slight_left" to "Đi theo lối ra chếch trái vào ",
        "exit_slight_right" to "Đi theo lối ra chếch phải vào ",

        // Giữ làn
        "keep_left" to "Đi bên trái vào ",
        "keep_right" to "Đi bên phải vào ",
        "keep_straight" to "Tiếp tục đi thẳng vào ",

        // Vòng xuyến
        "roundabout" to "Tại vòng xuyến ",
        "roundabout_left" to "Tại vòng xuyến rẽ trái vào ",
        "roundabout_right" to "Tại vòng xuyến rẽ phải vào ",
        "roundabout_sharp_left" to "Tại vòng xuyến rẽ ngoặt trái vào ",
        "roundabout_sharp_right" to "Tại vòng xuyến rẽ ngoặt phải vào ",
        "roundabout_slight_left" to "Tại vòng xuyến rẽ chếch trái vào ",
        "roundabout_slight_right" to "Tại vòng xuyến rẽ chếch phải vào ",
        "roundabout_straight" to "Tại vòng xuyến đi thẳng vào ",

        // Vòng xoay lớn
        "rotary" to "Tại vòng xoay ",
        "rotary_left" to "Tại vòng xoay rẽ trái vào ",
        "rotary_right" to "Tại vòng xoay rẽ phải vào ",
        "rotary_sharp_left" to "Tại vòng xoay rẽ ngoặt trái vào ",
        "rotary_sharp_right" to "Tại vòng xoay rẽ ngoặt phải vào ",
        "rotary_slight_left" to "Tại vòng xoay rẽ chếch trái vào ",
        "rotary_slight_right" to "Tại vòng xoay rẽ chếch phải vào ",
        "rotary_straight" to "Tại vòng xoay đi thẳng vào ",

        // Đường đổi tên
        "new_name" to "Tiếp tục vào ",
        "new_name_left" to "Tiếp tục sang trái vào ",
        "new_name_right" to "Tiếp tục sang phải vào ",
        "new_name_sharp_left" to "Tiếp tục ngoặt trái vào ",
        "new_name_sharp_right" to "Tiếp tục ngoặt phải vào ",
        "new_name_slight_left" to "Tiếp tục chếch trái vào ",
        "new_name_slight_right" to "Tiếp tục chếch phải vào ",
        "new_name_straight" to "Tiếp tục đi thẳng vào ",

        // Thông báo
        "notification_left" to "Chú ý bên trái ",
        "notification_right" to "Chú ý bên phải ",
        "notification_sharp_left" to "Chú ý ngoặt trái ",
        "notification_sharp_right" to "Chú ý ngoặt phải ",
        "notification_slight_left" to "Chú ý chếch trái ",
        "notification_slight_right" to "Chú ý chếch phải ",
        "notification_straight" to "Chú ý phía trước ",

        // Không hợp lệ
        "invalid_left" to "Không rẽ trái",
        "invalid_right" to "Không rẽ phải",
        "invalid_slight_left" to "Không rẽ chếch trái",
        "invalid_slight_right" to "Không rẽ chếch phải",
        "invalid_straight" to "Không đi thẳng",
        "invalid_uturn" to "Không quay đầu",
    )

    /**
     * Bảng cho biển hướng dẫn, chép nguyên `translationGuide` trong
     * `vietmap-flutter-navigation/lib/models/constant.dart` để chữ trên biển của hai
     * bản giống hệt nhau. Khác [TABLE] ở chỗ câu đứng trọn vẹn, không có đuôi "vào".
     */
    private val BANNER: Map<String, String> = mapOf(
        // Đến nơi
        "arrive_left" to "Đích đến bên trái",
        "arrive_right" to "Đích đến bên phải",
        "arrive_straight" to "Đích đến phía trước",

        // Tiếp tục
        "continue_left" to "Đi tiếp hướng về bên trái",
        "continue_right" to "Đi tiếp hướng về bên phải",
        "continue_straight" to "Đi thẳng",
        "continue_uturn" to "Quay đầu lại",
        "continue_sharp_left" to "Đi tiếp rẽ ngoặt trái",
        "continue_sharp_right" to "Đi tiếp rẽ ngoặt phải",
        "continue_slight_left" to "Đi tiếp chếch trái",
        "continue_slight_right" to "Đi tiếp chếch phải",

        // Rẽ
        "turn_left" to "Rẽ trái",
        "turn_right" to "Rẽ phải",
        "turn_sharp_left" to "Rẽ ngoặt sang trái",
        "turn_sharp_right" to "Rẽ ngoặt sang phải",
        "turn_slight_right" to "Rẽ chếch sang phải",
        "turn_slight_left" to "Rẽ chếch sang trái",
        "turn_straight" to "Tiếp tục đi thẳng",

        // Quay đầu
        "uturn" to "Quay đầu",
        "uturn_left" to "Quay đầu về trái",
        "uturn_right" to "Quay đầu về phải",

        // Xuất phát
        "depart_left" to "Xuất phát về trái",
        "depart_right" to "Xuất phát về phải",
        "depart_straight" to "Xuất phát đi thẳng",

        // Cuối đường
        "end_of_road_left" to "Rẽ trái ở cuối đường",
        "end_of_road_right" to "Rẽ phải ở cuối đường",
        "end_of_road_straight" to "Đi thẳng ở cuối đường",
        "end_of_road_uturn" to "Quay đầu ở cuối đường",

        // Ngã rẽ
        "fork_left" to "Đi nhánh trái",
        "fork_right" to "Đi nhánh phải",
        "fork_slight_left" to "Đi nhánh chếch trái",
        "fork_slight_right" to "Đi nhánh chếch phải",
        "fork_straight" to "Đi thẳng qua ngã rẽ",

        // Nhập làn
        "merge_left" to "Nhập làn trái",
        "merge_right" to "Nhập làn phải",
        "merge_slight_left" to "Nhập làn chếch trái",
        "merge_slight_right" to "Nhập làn chếch phải",
        "merge_straight" to "Nhập làn đi thẳng",

        // Lên cao tốc
        "on_ramp_left" to "Lên cao tốc bên trái",
        "on_ramp_right" to "Lên cao tốc bên phải",
        "on_ramp_sharp_left" to "Lên cao tốc ngoặt trái",
        "on_ramp_sharp_right" to "Lên cao tốc ngoặt phải",
        "on_ramp_slight_left" to "Lên cao tốc chếch trái",
        "on_ramp_slight_right" to "Lên cao tốc chếch phải",
        "on_ramp_straight" to "Lên cao tốc đi thẳng",

        // Rời cao tốc
        "off_ramp_left" to "Rời cao tốc bên trái",
        "off_ramp_right" to "Rời cao tốc bên phải",
        "off_ramp_slight_left" to "Rời cao tốc chếch trái",
        "off_ramp_slight_right" to "Rời cao tốc chếch phải",

        // Lối ra
        "exit_left" to "Đi lối ra bên trái",
        "exit_right" to "Đi lối ra bên phải",
        "exit_slight_left" to "Đi lối ra chếch trái",
        "exit_slight_right" to "Đi lối ra chếch phải",

        // Giữ làn
        "keep_left" to "Đi bên trái",
        "keep_right" to "Đi bên phải",

        // Vòng xuyến
        "roundabout_left" to "Rẽ trái tại vòng xuyến",
        "roundabout_right" to "Rẽ phải tại vòng xuyến",
        "roundabout_sharp_left" to "Rẽ ngoặt trái tại vòng xuyến",
        "roundabout_sharp_right" to "Rẽ ngoặt phải tại vòng xuyến",
        "roundabout_slight_left" to "Rẽ chếch trái tại vòng xuyến",
        "roundabout_slight_right" to "Rẽ chếch phải tại vòng xuyến",
        "roundabout_straight" to "Đi thẳng qua vòng xuyến",

        // Vòng xoay lớn
        "rotary_left" to "Rẽ trái tại vòng xoay",
        "rotary_right" to "Rẽ phải tại vòng xoay",
        "rotary_sharp_left" to "Rẽ ngoặt trái tại vòng xoay",
        "rotary_sharp_right" to "Rẽ ngoặt phải tại vòng xoay",
        "rotary_slight_left" to "Rẽ chếch trái tại vòng xoay",
        "rotary_slight_right" to "Rẽ chếch phải tại vòng xoay",
        "rotary_straight" to "Đi thẳng qua vòng xoay",

        // Đường đổi tên
        "new_name_left" to "Tiếp tục sang trái",
        "new_name_right" to "Tiếp tục sang phải",
        "new_name_sharp_left" to "Tiếp tục ngoặt trái",
        "new_name_sharp_right" to "Tiếp tục ngoặt phải",
        "new_name_slight_left" to "Tiếp tục chếch trái",
        "new_name_slight_right" to "Tiếp tục chếch phải",
        "new_name_straight" to "Tiếp tục đi thẳng",

        // Thông báo
        "notification_left" to "Chú ý bên trái",
        "notification_right" to "Chú ý bên phải",
        "notification_sharp_left" to "Chú ý ngoặt trái",
        "notification_sharp_right" to "Chú ý ngoặt phải",
        "notification_slight_left" to "Chú ý chếch trái",
        "notification_slight_right" to "Chú ý chếch phải",
        "notification_straight" to "Chú ý phía trước",

        // Không hợp lệ
        "invalid_left" to "Không rẽ trái",
        "invalid_right" to "Không rẽ phải",
        "invalid_slight_left" to "Không rẽ chếch trái",
        "invalid_slight_right" to "Không rẽ chếch phải",
        "invalid_straight" to "Không đi thẳng",
        "invalid_uturn" to "Không quay đầu",
    )

    /**
     * Máy chủ có lúc trả `type` mà không kèm `modifier` — hay gặp nhất là bước
     * `arrive` cuối tuyến. Bản cũ trong plugin để dòng thứ hai trống trong trường hợp đó;
     * ở đây lùi về một câu chung để biển hướng dẫn không bị cụt.
     */
    private val BANNER_BY_TYPE: Map<String, String> = mapOf(
        "arrive" to "Bạn đã đến nơi",
        "depart" to "Bắt đầu hành trình",
        "continue" to "Đi thẳng",
        "new_name" to "Tiếp tục đi thẳng",
        "turn" to "Rẽ",
        "fork" to "Đi vào ngã rẽ",
        "merge" to "Nhập làn",
        "on_ramp" to "Lên cao tốc",
        "off_ramp" to "Rời cao tốc",
        "exit" to "Đi theo lối ra",
        "roundabout" to "Đi vào vòng xuyến",
        "rotary" to "Đi vào vòng xoay",
        "end_of_road" to "Đi tới cuối đường",
        "notification" to "Chú ý phía trước",
    )

    /** Loại thao tác có đánh số lối ra → tên gọi khi đọc lên. */
    private val ROUNDABOUT_PLACE: Map<String, String> = mapOf(
        "roundabout" to "vòng xuyến",
        "rotary" to "vòng xoay",
    )
}
