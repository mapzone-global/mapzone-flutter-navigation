import 'dart:convert';

/// Decodes an event payload sent as a JSON object (Android) or as a JSON
/// string inside the event (iOS). Internal: not exported by the package.
Map decodeEventData(String data) {
  dynamic decoded = jsonDecode(data);
  if (decoded is String) decoded = jsonDecode(decoded);
  return decoded as Map;
}
