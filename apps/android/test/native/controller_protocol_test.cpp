#include "controller_protocol.h"
#include <secure_text_input.h>
#include <cmath>
#include <cstdlib>
#include <iostream>
#include <limits>

#define CHECK(expr)                                                            \
  do {                                                                         \
    if (!(expr)) {                                                             \
      std::cerr << "CHECK failed at " << __FILE__ << ":" << __LINE__ << ": "   \
                << #expr << std::endl;                                         \
      std::exit(1);                                                            \
    }                                                                          \
  } while (0)

int main() {
  using namespace crossdesk;
  RemoteAction fill{};
  fill.type = credential_fill;
  fill.credential_request_id = 42;
  fill.credential_submit = true;
  fill.text = " sample PIN ";
  RemoteAction received{};
  CHECK(received.from_json(fill.to_json()));
  CHECK(received.credential_request_id == 42 && received.credential_submit && received.text == fill.text);
  const auto command = BuildSecureTextInputCommand(received.text, "credential-ui", "Winlogon", false);
  SecureTextInputRequest request;
  CHECK(ParseSecureTextInputCommand(command, request));
  CHECK(request.credential_submit == false && request.text == fill.text);
  CHECK(ParseSecureTextInputCommand(BuildSecureTextInputCommand(fill.text), request));
  CHECK(!request.credential_submit.has_value());
  CHECK(!ParseSecureTextInputCommand(BuildSecureTextInputCommand("a\nb", {}, {}, true), request));
  fill.type = credential_fill_result;
  fill.credential_applied = true;
  RemoteAction reply{};
  CHECK(reply.from_json(fill.to_json()) && reply.credential_applied && reply.text.empty());
  fill.type = credential_fill;
  fill.text = "sample\tPIN";
  CHECK(fill.to_json().empty());
  CHECK(!received.from_json(R"({"type":24,"request_id":0,"text":"sample","submit":false})"));
  auto host = MakeHostInformation("test", {}, true);
  host.i.supports_credential_fill = true;
  RemoteAction enabled{};
  CHECK(enabled.from_json(host.to_json()) && enabled.i.supports_credential_fill);
  FreeRemoteAction(enabled);
  FreeRemoteAction(host);
  for (int quality = -1; quality <= 3; ++quality)
    for (int rate : {0, 24, 30, 60, 120, 144, 240})
      for (int preference = -1; preference <= 3; ++preference) {
        const auto message = android_controller::VideoSettingsMessage(quality, rate, preference, UINT32_MAX);
        const bool valid = quality >= 0 && quality <= 2 &&
            (rate == 30 || rate == 60 || rate == 120 || rate == 144) &&
            preference >= 0 && preference <= 2;
        CHECK(message.empty() != valid);
        if (!valid) continue;
        // Decode the actual Android outgoing message with the desktop's wire parser.
        RemoteAction desktop{};
        CHECK(desktop.from_json(message) && desktop.type == video_settings);
        CHECK(desktop.vs.quality == quality && desktop.vs.frame_rate == rate && desktop.vs.preference == preference);
        CHECK(desktop.vs.request_id == UINT32_MAX && !desktop.vs.accepted);
        desktop.type = video_settings_status; desktop.vs.accepted = true;
        RemoteAction reply{}; CHECK(reply.from_json(desktop.to_json()));
        CHECK(reply.type == video_settings_status && reply.vs.accepted && reply.vs.request_id == UINT32_MAX);
      }
  // Malformed/truncated wire payloads must never crash or succeed.
  for (const char* bad : {"", "{", "[]", "null", R"({"type":999})", R"({"type":"invalid"})", R"({"type":24,"request_id":-1})"}) {
    RemoteAction parsed{};
    CHECK(!parsed.from_json(bad));
  }
  MiniRtcNetTrafficStats stats{};
  stats.video_inbound_stats.bitrate = 8'000'000; stats.video_inbound_stats.loss_rate = .02f;
  stats.audio_inbound_stats.bitrate = 64'000; stats.audio_outbound_stats.bitrate = 128'000;
  stats.data_inbound_stats.bitrate = 2000; stats.data_outbound_stats.bitrate = 3000;
  stats.total_inbound_stats.bitrate = UINT32_MAX; stats.total_outbound_stats.bitrate = 131'000;
  stats.total_inbound_stats.loss_rate = 1.2f; stats.rtt_ms = 40; stats.srtp_active = true;
  auto json = android_controller::NetworkReport(stats, MiniRtcTraversalRelay);
  CHECK(json.at("mode") == 1 && json.at("srtp") == true && json.at("rtt") == 40);
  CHECK(json.at("video").at("inbound") == 8'000'000 && json.at("audio").at("outbound") == 128'000);
  CHECK(json.at("data").at("inbound") == 2000 && json.at("data").at("outbound") == 3000);
  CHECK(json.at("total").at("inbound").get<uint32_t>() == UINT32_MAX);
  CHECK(std::abs(json.at("total").at("loss").get<double>() - 1.2) < .001);
  stats.rtt_ms = -1; stats.srtp_active = false;
  json = android_controller::NetworkReport(stats, MiniRtcTraversalUnknown);
  CHECK(json.at("mode") == 2 && json.at("srtp") == false && json.at("rtt") == -1);
}
