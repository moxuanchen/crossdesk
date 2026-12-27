/*
 * @Author: DI JUNKUN
 * @Date: 2026-10-26
 * Copyright (c) 2026 by DI JUNKUN, All Rights Reserved.
 */

#ifndef _SECURE_TEXT_INPUT_H_
#define _SECURE_TEXT_INPUT_H_

#include <nlohmann/json.hpp>
#include <optional>
#include <string>

#include "remote_action.h"

namespace crossdesk {

inline constexpr char kSecureTextInputCommandPrefix[] = "text:";
inline constexpr char kCredentialFillCommandPrefix[] = "credential-fill:";
// JSON can escape each text byte as six ASCII bytes. Leave room for metadata.
inline constexpr size_t kSecureInputCommandBufferBytes =
    6 * kMaxTextInputBytes + 1024;

struct SecureTextInputRequest {
  std::string text;
  std::string stage;
  std::string desktop;
  std::optional<bool> credential_submit;
};

inline bool IsSecureTextInputCommand(const std::string& command) {
  return command.rfind(kSecureTextInputCommandPrefix, 0) == 0 ||
         command.rfind(kCredentialFillCommandPrefix, 0) == 0;
}

inline std::string BuildSecureTextInputCommand(
    const std::string& text, const std::string& stage = {},
    const std::string& desktop = {},
    std::optional<bool> credential_submit = std::nullopt) {
  nlohmann::json payload{{"text", text}, {"stage", stage}, {"desktop", desktop}};
  if (credential_submit) payload["submit"] = *credential_submit;
  return (credential_submit ? kCredentialFillCommandPrefix : kSecureTextInputCommandPrefix) +
         payload.dump();
}

inline bool ParseSecureTextInputCommand(const std::string& command,
                                        SecureTextInputRequest& request) {
  request = {};
  if (command.size() > kSecureInputCommandBufferBytes || !IsSecureTextInputCommand(command)) return false;
  const bool credential_fill = command.rfind(kCredentialFillCommandPrefix, 0) == 0;
  const auto json = nlohmann::json::parse(
      command.substr(credential_fill ? sizeof(kCredentialFillCommandPrefix) - 1
                                     : sizeof(kSecureTextInputCommandPrefix) - 1), nullptr, false);
  if (!json.is_object() || !json.contains("text") ||
      !json["text"].is_string() || !json.contains("stage") ||
      !json["stage"].is_string() || !json.contains("desktop") ||
      !json["desktop"].is_string()) return false;
  const auto& text = json["text"].get_ref<const std::string&>();
  const auto& stage = json["stage"].get_ref<const std::string&>();
  const auto& desktop = json["desktop"].get_ref<const std::string&>();
  if (text.empty() || text.size() > kMaxTextInputBytes ||
      text.find('\0') != std::string::npos || stage.size() > 64 ||
      desktop.size() > 256 || stage.find('\0') != std::string::npos ||
      desktop.find('\0') != std::string::npos) return false;
  std::optional<bool> credential_submit;
  if (credential_fill) {
    if (!json.contains("submit") || !json["submit"].is_boolean() ||
        text.size() > 1024 || text.find_first_of("\r\n\t") != std::string::npos) return false;
    credential_submit = json["submit"].get<bool>();
  }
  request = {text, stage, desktop, credential_submit};
  return true;
}

}  // namespace crossdesk

#endif
