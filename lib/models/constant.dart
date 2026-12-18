library constant;

const Map<String, String> translationGuide = {
  // === ARRIVE (Đến nơi) ===
  'arrive_left': 'Đích đến bên trái',
  'arrive_right': 'Đích đến bên phải',
  'arrive_straight': 'Đích đến phía trước',

  // === CONTINUE (Tiếp tục) ===
  'continue_left': 'Đi tiếp hướng về bên trái',
  'continue_right': 'Đi tiếp hướng về bên phải',
  'continue_straight': 'Đi thẳng',
  'continue_uturn': 'Quay đầu lại',
  'continue_sharp_left': 'Đi tiếp rẽ ngoặt trái',
  'continue_sharp_right': 'Đi tiếp rẽ ngoặt phải',
  'continue_slight_left': 'Đi tiếp chếch trái',
  'continue_slight_right': 'Đi tiếp chếch phải',

  // === TURN (Rẽ) ===
  'turn_left': 'Rẽ trái',
  'turn_right': 'Rẽ phải',
  'turn_sharp_left': 'Rẽ ngoặt sang trái',
  'turn_sharp_right': 'Rẽ ngoặt sang phải',
  'turn_slight_right': 'Rẽ chếch sang phải',
  'turn_slight_left': 'Rẽ chếch sang trái',
  'turn_straight': 'Tiếp tục đi thẳng',

  // === UTURN (Quay đầu) ===
  'uturn': 'Quay đầu',
  'uturn_left': 'Quay đầu về trái',
  'uturn_right': 'Quay đầu về phải',

  // === DEPART (Xuất phát) ===
  'depart_left': 'Xuất phát về trái',
  'depart_right': 'Xuất phát về phải',
  'depart_straight': 'Xuất phát đi thẳng',

  // === END OF ROAD (Cuối đường) ===
  'end_of_road_left': 'Rẽ trái ở cuối đường',
  'end_of_road_right': 'Rẽ phải ở cuối đường',
  'end_of_road_straight': 'Đi thẳng ở cuối đường',
  'end_of_road_uturn': 'Quay đầu ở cuối đường',

  // === FORK (Ngã rẽ) ===
  'fork_left': 'Đi nhánh trái',
  'fork_right': 'Đi nhánh phải',
  'fork_slight_left': 'Đi nhánh chếch trái',
  'fork_slight_right': 'Đi nhánh chếch phải',
  'fork_straight': 'Đi thẳng qua ngã rẽ',

  // === MERGE (Nhập làn) ===
  'merge_left': 'Nhập làn trái',
  'merge_right': 'Nhập làn phải',
  'merge_slight_left': 'Nhập làn chếch trái',
  'merge_slight_right': 'Nhập làn chếch phải',
  'merge_straight': 'Nhập làn đi thẳng',

  // === ON RAMP (Lên đường cao tốc) ===
  'on_ramp_left': 'Lên cao tốc bên trái',
  'on_ramp_right': 'Lên cao tốc bên phải',
  'on_ramp_sharp_left': 'Lên cao tốc ngoặt trái',
  'on_ramp_sharp_right': 'Lên cao tốc ngoặt phải',
  'on_ramp_slight_left': 'Lên cao tốc chếch trái',
  'on_ramp_slight_right': 'Lên cao tốc chếch phải',
  'on_ramp_straight': 'Lên cao tốc đi thẳng',

  // === OFF RAMP (Rời đường cao tốc) ===
  'off_ramp_left': 'Rời cao tốc bên trái',
  'off_ramp_right': 'Rời cao tốc bên phải',
  'off_ramp_slight_left': 'Rời cao tốc chếch trái',
  'off_ramp_slight_right': 'Rời cao tốc chếch phải',

  // === EXIT (Lối ra) ===
  'exit_left': 'Đi lối ra bên trái',
  'exit_right': 'Đi lối ra bên phải',
  'exit_slight_left': 'Đi lối ra chếch trái',
  'exit_slight_right': 'Đi lối ra chếch phải',

  // === KEEP (Giữ làn) ===
  'keep_left': 'Đi bên trái',
  'keep_right': 'Đi bên phải',

  // === ROUNDABOUT (Vòng xuyến) ===
  'roundabout_left': 'Rẽ trái tại vòng xuyến',
  'roundabout_right': 'Rẽ phải tại vòng xuyến',
  'roundabout_sharp_left': 'Rẽ ngoặt trái tại vòng xuyến',
  'roundabout_sharp_right': 'Rẽ ngoặt phải tại vòng xuyến',
  'roundabout_slight_left': 'Rẽ chếch trái tại vòng xuyến',
  'roundabout_slight_right': 'Rẽ chếch phải tại vòng xuyến',
  'roundabout_straight': 'Đi thẳng qua vòng xuyến',

  // === ROTARY (Vòng xoay lớn) ===
  'rotary_left': 'Rẽ trái tại vòng xoay',
  'rotary_right': 'Rẽ phải tại vòng xoay',
  'rotary_sharp_left': 'Rẽ ngoặt trái tại vòng xoay',
  'rotary_sharp_right': 'Rẽ ngoặt phải tại vòng xoay',
  'rotary_slight_left': 'Rẽ chếch trái tại vòng xoay',
  'rotary_slight_right': 'Rẽ chếch phải tại vòng xoay',
  'rotary_straight': 'Đi thẳng qua vòng xoay',

  // === NEW NAME (Đường đổi tên) ===
  'new_name_left': 'Tiếp tục sang trái',
  'new_name_right': 'Tiếp tục sang phải',
  'new_name_sharp_left': 'Tiếp tục ngoặt trái',
  'new_name_sharp_right': 'Tiếp tục ngoặt phải',
  'new_name_slight_left': 'Tiếp tục chếch trái',
  'new_name_slight_right': 'Tiếp tục chếch phải',
  'new_name_straight': 'Tiếp tục đi thẳng',

  // === NOTIFICATION (Thông báo) ===
  'notification_left': 'Chú ý bên trái',
  'notification_right': 'Chú ý bên phải',
  'notification_sharp_left': 'Chú ý ngoặt trái',
  'notification_sharp_right': 'Chú ý ngoặt phải',
  'notification_slight_left': 'Chú ý chếch trái',
  'notification_slight_right': 'Chú ý chếch phải',
  'notification_straight': 'Chú ý phía trước',

  // === INVALID (Không hợp lệ) ===
  'invalid_left': 'Không rẽ trái',
  'invalid_right': 'Không rẽ phải',
  'invalid_slight_left': 'Không rẽ chếch trái',
  'invalid_slight_right': 'Không rẽ chếch phải',
  'invalid_straight': 'Không đi thẳng',
  'invalid_uturn': 'Không quay đầu',
};
