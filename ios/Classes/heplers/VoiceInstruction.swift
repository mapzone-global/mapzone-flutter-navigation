import Foundation

/// Vietnamese guidance text built from the server's (type, modifier) pair.
/// Same tables and rules as the Android plugin (`VietnameseGuide.kt`) so both
/// platforms read and display the same sentences.
enum VietnameseGuide {

    /// Sentence to speak. A non-nil `distanceMeters` adds a "300 mét nữa, " prefix.
    /// With a roundabout/rotary exit number the exit is read instead of the turn
    /// direction — "turn right" can't tell apart several exits on the same side.
    static func instruction(type: String?, modifier: String?, distanceMeters: Double?, exit: Int? = nil) -> String {
        let key = maneuverKey(type, modifier)
        if key.isEmpty { return "" }
        let guide = roundaboutExit(type: type, exit: exit)
            ?? instructionTable[key]
            ?? normalize(type).flatMap { instructionTable[$0] }
            ?? ""
        guard let distance = distanceMeters else { return guide }
        return distancePrefix(distance) + guide
    }

    /// Standalone banner description (no trailing "vào"); falls back to a generic
    /// description of the maneuver type.
    static func banner(type: String?, modifier: String?) -> String {
        let key = maneuverKey(type, modifier)
        if key.isEmpty { return "" }
        return bannerTable[key] ?? normalize(type).flatMap { bannerByType[$0] } ?? ""
    }

    /// "300 mét nữa, " or "1.2 ki lô mét nữa, ".
    static func distancePrefix(_ meters: Double) -> String {
        if meters < 1000 {
            return "\(Int(meters)) mét nữa, "
        }
        return String(format: "%.1f ki lô mét nữa, ", locale: Locale(identifier: "en_US_POSIX"), meters / 1000.0)
    }

    /// "Tại vòng xuyến, đi theo lối ra thứ 2 vào " — nil when not a roundabout or no exit number.
    private static func roundaboutExit(type: String?, exit: Int?) -> String? {
        guard let exit = exit, exit > 0,
              let normalized = normalize(type),
              let place = roundaboutPlace[normalized] else { return nil }
        let ordinal: String
        switch exit {
        case 1: ordinal = "nhất"
        case 4: ordinal = "tư"
        default: ordinal = String(exit)
        }
        return "Tại \(place), đi theo lối ra thứ \(ordinal) vào "
    }

    /// `("on ramp", "slight left")` → `"on_ramp_slight_left"`.
    static func maneuverKey(_ type: String?, _ modifier: String?) -> String {
        [normalize(type), normalize(modifier)].compactMap { $0 }.joined(separator: "_")
    }

    /// Lowercased, trimmed, spaces → underscores; nil for an empty value.
    static func normalize(_ value: String?) -> String? {
        guard let trimmed = value?.trimmingCharacters(in: .whitespaces).lowercased(), !trimmed.isEmpty else {
            return nil
        }
        return trimmed.replacingOccurrences(of: " ", with: "_")
    }

    private static let instructionTable: [String: String] = [
        "arrive": "Bạn đã đến nơi",
        "arrive_left": "Điểm đến nằm bên trái",
        "arrive_right": "Điểm đến nằm bên phải",
        "arrive_straight": "Điểm đến nằm phía trước",
        "continue": "Tiếp tục đi vào ",
        "continue_left": "Đi theo hướng bên trái vào ",
        "continue_right": "Đi theo hướng bên phải vào ",
        "continue_straight": "Đi thẳng vào ",
        "continue_uturn": "Quay đầu lại vào ",
        "continue_sharp_left": "Rẽ ngoặt sang trái vào ",
        "continue_sharp_right": "Rẽ ngoặt sang phải vào ",
        "continue_slight_left": "Đi chếch sang trái vào ",
        "continue_slight_right": "Đi chếch sang phải vào ",
        "turn_left": "Rẽ trái vào ",
        "turn_right": "Rẽ phải vào ",
        "turn_sharp_left": "Rẽ ngoặt sang trái vào ",
        "turn_sharp_right": "Rẽ ngoặt sang phải vào ",
        "turn_slight_right": "Rẽ chếch sang phải vào ",
        "turn_slight_left": "Rẽ chếch sang trái vào ",
        "turn_straight": "Tiếp tục đi thẳng vào ",
        "turn_uturn": "Quay đầu vào ",
        "uturn": "Quay đầu vào ",
        "uturn_left": "Quay đầu sang trái vào ",
        "uturn_right": "Quay đầu sang phải vào ",
        "depart": "Xuất phát vào ",
        "depart_left": "Xuất phát về hướng trái vào ",
        "depart_right": "Xuất phát về hướng phải vào ",
        "depart_straight": "Xuất phát đi thẳng vào ",
        "end_of_road": "Tại cuối đường ",
        "end_of_road_left": "Tại cuối đường rẽ trái vào ",
        "end_of_road_right": "Tại cuối đường rẽ phải vào ",
        "end_of_road_sharp_left": "Tại cuối đường rẽ ngoặt trái vào ",
        "end_of_road_sharp_right": "Tại cuối đường rẽ ngoặt phải vào ",
        "end_of_road_slight_left": "Tại cuối đường rẽ chếch trái vào ",
        "end_of_road_slight_right": "Tại cuối đường rẽ chếch phải vào ",
        "end_of_road_straight": "Tại cuối đường đi thẳng vào ",
        "end_of_road_uturn": "Tại cuối đường quay đầu vào ",
        "fork_left": "Đi theo nhánh trái vào ",
        "fork_right": "Đi theo nhánh phải vào ",
        "fork_slight_left": "Đi theo nhánh chếch trái vào ",
        "fork_slight_right": "Đi theo nhánh chếch phải vào ",
        "fork_straight": "Đi thẳng qua ngã rẽ vào ",
        "merge_left": "Nhập làn trái vào ",
        "merge_right": "Nhập làn phải vào ",
        "merge_slight_left": "Nhập làn chếch trái vào ",
        "merge_slight_right": "Nhập làn chếch phải vào ",
        "merge_straight": "Nhập làn đi thẳng vào ",
        "on_ramp_left": "Lên cao tốc bên trái vào ",
        "on_ramp_right": "Lên cao tốc bên phải vào ",
        "on_ramp_sharp_left": "Lên cao tốc ngoặt trái vào ",
        "on_ramp_sharp_right": "Lên cao tốc ngoặt phải vào ",
        "on_ramp_slight_left": "Lên cao tốc chếch trái vào ",
        "on_ramp_slight_right": "Lên cao tốc chếch phải vào ",
        "on_ramp_straight": "Lên cao tốc đi thẳng vào ",
        "off_ramp_left": "Rời cao tốc sang bên trái vào ",
        "off_ramp_right": "Rời cao tốc sang bên phải vào ",
        "off_ramp_slight_left": "Rời cao tốc chếch trái vào ",
        "off_ramp_slight_right": "Rời cao tốc chếch phải vào ",
        "exit_left": "Đi theo lối ra bên trái vào ",
        "exit_right": "Đi theo lối ra bên phải vào ",
        "exit_slight_left": "Đi theo lối ra chếch trái vào ",
        "exit_slight_right": "Đi theo lối ra chếch phải vào ",
        "keep_left": "Đi bên trái vào ",
        "keep_right": "Đi bên phải vào ",
        "keep_straight": "Tiếp tục đi thẳng vào ",
        "roundabout": "Tại vòng xuyến ",
        "roundabout_left": "Tại vòng xuyến rẽ trái vào ",
        "roundabout_right": "Tại vòng xuyến rẽ phải vào ",
        "roundabout_sharp_left": "Tại vòng xuyến rẽ ngoặt trái vào ",
        "roundabout_sharp_right": "Tại vòng xuyến rẽ ngoặt phải vào ",
        "roundabout_slight_left": "Tại vòng xuyến rẽ chếch trái vào ",
        "roundabout_slight_right": "Tại vòng xuyến rẽ chếch phải vào ",
        "roundabout_straight": "Tại vòng xuyến đi thẳng vào ",
        "rotary": "Tại vòng xoay ",
        "rotary_left": "Tại vòng xoay rẽ trái vào ",
        "rotary_right": "Tại vòng xoay rẽ phải vào ",
        "rotary_sharp_left": "Tại vòng xoay rẽ ngoặt trái vào ",
        "rotary_sharp_right": "Tại vòng xoay rẽ ngoặt phải vào ",
        "rotary_slight_left": "Tại vòng xoay rẽ chếch trái vào ",
        "rotary_slight_right": "Tại vòng xoay rẽ chếch phải vào ",
        "rotary_straight": "Tại vòng xoay đi thẳng vào ",
        "new_name": "Tiếp tục vào ",
        "new_name_left": "Tiếp tục sang trái vào ",
        "new_name_right": "Tiếp tục sang phải vào ",
        "new_name_sharp_left": "Tiếp tục ngoặt trái vào ",
        "new_name_sharp_right": "Tiếp tục ngoặt phải vào ",
        "new_name_slight_left": "Tiếp tục chếch trái vào ",
        "new_name_slight_right": "Tiếp tục chếch phải vào ",
        "new_name_straight": "Tiếp tục đi thẳng vào ",
        "notification_left": "Chú ý bên trái ",
        "notification_right": "Chú ý bên phải ",
        "notification_sharp_left": "Chú ý ngoặt trái ",
        "notification_sharp_right": "Chú ý ngoặt phải ",
        "notification_slight_left": "Chú ý chếch trái ",
        "notification_slight_right": "Chú ý chếch phải ",
        "notification_straight": "Chú ý phía trước ",
        "invalid_left": "Không rẽ trái",
        "invalid_right": "Không rẽ phải",
        "invalid_slight_left": "Không rẽ chếch trái",
        "invalid_slight_right": "Không rẽ chếch phải",
        "invalid_straight": "Không đi thẳng",
        "invalid_uturn": "Không quay đầu",
    ]

    private static let bannerTable: [String: String] = [
        "arrive_left": "Đích đến bên trái",
        "arrive_right": "Đích đến bên phải",
        "arrive_straight": "Đích đến phía trước",
        "continue_left": "Đi tiếp hướng về bên trái",
        "continue_right": "Đi tiếp hướng về bên phải",
        "continue_straight": "Đi thẳng",
        "continue_uturn": "Quay đầu lại",
        "continue_sharp_left": "Đi tiếp rẽ ngoặt trái",
        "continue_sharp_right": "Đi tiếp rẽ ngoặt phải",
        "continue_slight_left": "Đi tiếp chếch trái",
        "continue_slight_right": "Đi tiếp chếch phải",
        "turn_left": "Rẽ trái",
        "turn_right": "Rẽ phải",
        "turn_sharp_left": "Rẽ ngoặt sang trái",
        "turn_sharp_right": "Rẽ ngoặt sang phải",
        "turn_slight_right": "Rẽ chếch sang phải",
        "turn_slight_left": "Rẽ chếch sang trái",
        "turn_straight": "Tiếp tục đi thẳng",
        "uturn": "Quay đầu",
        "uturn_left": "Quay đầu về trái",
        "uturn_right": "Quay đầu về phải",
        "depart_left": "Xuất phát về trái",
        "depart_right": "Xuất phát về phải",
        "depart_straight": "Xuất phát đi thẳng",
        "end_of_road_left": "Rẽ trái ở cuối đường",
        "end_of_road_right": "Rẽ phải ở cuối đường",
        "end_of_road_straight": "Đi thẳng ở cuối đường",
        "end_of_road_uturn": "Quay đầu ở cuối đường",
        "fork_left": "Đi nhánh trái",
        "fork_right": "Đi nhánh phải",
        "fork_slight_left": "Đi nhánh chếch trái",
        "fork_slight_right": "Đi nhánh chếch phải",
        "fork_straight": "Đi thẳng qua ngã rẽ",
        "merge_left": "Nhập làn trái",
        "merge_right": "Nhập làn phải",
        "merge_slight_left": "Nhập làn chếch trái",
        "merge_slight_right": "Nhập làn chếch phải",
        "merge_straight": "Nhập làn đi thẳng",
        "on_ramp_left": "Lên cao tốc bên trái",
        "on_ramp_right": "Lên cao tốc bên phải",
        "on_ramp_sharp_left": "Lên cao tốc ngoặt trái",
        "on_ramp_sharp_right": "Lên cao tốc ngoặt phải",
        "on_ramp_slight_left": "Lên cao tốc chếch trái",
        "on_ramp_slight_right": "Lên cao tốc chếch phải",
        "on_ramp_straight": "Lên cao tốc đi thẳng",
        "off_ramp_left": "Rời cao tốc bên trái",
        "off_ramp_right": "Rời cao tốc bên phải",
        "off_ramp_slight_left": "Rời cao tốc chếch trái",
        "off_ramp_slight_right": "Rời cao tốc chếch phải",
        "exit_left": "Đi lối ra bên trái",
        "exit_right": "Đi lối ra bên phải",
        "exit_slight_left": "Đi lối ra chếch trái",
        "exit_slight_right": "Đi lối ra chếch phải",
        "keep_left": "Đi bên trái",
        "keep_right": "Đi bên phải",
        "roundabout_left": "Rẽ trái tại vòng xuyến",
        "roundabout_right": "Rẽ phải tại vòng xuyến",
        "roundabout_sharp_left": "Rẽ ngoặt trái tại vòng xuyến",
        "roundabout_sharp_right": "Rẽ ngoặt phải tại vòng xuyến",
        "roundabout_slight_left": "Rẽ chếch trái tại vòng xuyến",
        "roundabout_slight_right": "Rẽ chếch phải tại vòng xuyến",
        "roundabout_straight": "Đi thẳng qua vòng xuyến",
        "rotary_left": "Rẽ trái tại vòng xoay",
        "rotary_right": "Rẽ phải tại vòng xoay",
        "rotary_sharp_left": "Rẽ ngoặt trái tại vòng xoay",
        "rotary_sharp_right": "Rẽ ngoặt phải tại vòng xoay",
        "rotary_slight_left": "Rẽ chếch trái tại vòng xoay",
        "rotary_slight_right": "Rẽ chếch phải tại vòng xoay",
        "rotary_straight": "Đi thẳng qua vòng xoay",
        "new_name_left": "Tiếp tục sang trái",
        "new_name_right": "Tiếp tục sang phải",
        "new_name_sharp_left": "Tiếp tục ngoặt trái",
        "new_name_sharp_right": "Tiếp tục ngoặt phải",
        "new_name_slight_left": "Tiếp tục chếch trái",
        "new_name_slight_right": "Tiếp tục chếch phải",
        "new_name_straight": "Tiếp tục đi thẳng",
        "notification_left": "Chú ý bên trái",
        "notification_right": "Chú ý bên phải",
        "notification_sharp_left": "Chú ý ngoặt trái",
        "notification_sharp_right": "Chú ý ngoặt phải",
        "notification_slight_left": "Chú ý chếch trái",
        "notification_slight_right": "Chú ý chếch phải",
        "notification_straight": "Chú ý phía trước",
        "invalid_left": "Không rẽ trái",
        "invalid_right": "Không rẽ phải",
        "invalid_slight_left": "Không rẽ chếch trái",
        "invalid_slight_right": "Không rẽ chếch phải",
        "invalid_straight": "Không đi thẳng",
        "invalid_uturn": "Không quay đầu",
    ]

    private static let bannerByType: [String: String] = [
        "arrive": "Bạn đã đến nơi",
        "depart": "Bắt đầu hành trình",
        "continue": "Đi thẳng",
        "new_name": "Tiếp tục đi thẳng",
        "turn": "Rẽ",
        "fork": "Đi vào ngã rẽ",
        "merge": "Nhập làn",
        "on_ramp": "Lên cao tốc",
        "off_ramp": "Rời cao tốc",
        "exit": "Đi theo lối ra",
        "roundabout": "Đi vào vòng xuyến",
        "rotary": "Đi vào vòng xoay",
        "end_of_road": "Đi tới cuối đường",
        "notification": "Chú ý phía trước",
    ]

    private static let roundaboutPlace: [String: String] = [
        "roundabout": "vòng xuyến",
        "rotary": "vòng xoay",
    ]
}

/// The spoken guidance sentence: action from (type, modifier) + street name.
/// The server's own announcement is not used, so the sentence matches the banner.
enum SpokenInstruction {

    /// "300 mét nữa, Rẽ phải vào Nguyễn Thị Minh Khai". Without a street the trailing
    /// "vào" is dropped; arrival never appends a street. Empty when nothing can be said.
    static func build(type: String?, modifier: String?, street: String?, exit: Int?, distanceMeters: Double?) -> String {
        var action = VietnameseGuide.instruction(type: type, modifier: modifier, distanceMeters: nil, exit: exit)
        if action.trimmingCharacters(in: .whitespaces).isEmpty {
            // Maneuvers missing from the table (often a bare "turn"/"merge") borrow the banner text.
            let banner = VietnameseGuide.banner(type: type, modifier: modifier)
            action = banner.isEmpty ? "" : banner + " vào "
        }
        let isArrival = VietnameseGuide.normalize(type) == "arrive"
        let name = isArrival ? "" : (street ?? "").trimmingCharacters(in: .whitespaces)
        var sentence: String
        if name.isEmpty {
            sentence = action.trimmingCharacters(in: .whitespaces)
            if sentence.hasSuffix(" vào") { sentence = String(sentence.dropLast(4)) }
        } else {
            sentence = action + name
        }
        sentence = sentence.trimmingCharacters(in: .whitespaces)
        if sentence.isEmpty { return "" }
        return (distanceMeters.map { VietnameseGuide.distancePrefix($0) } ?? "") + sentence
    }
}
