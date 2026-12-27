#pragma once

#include <cstdint>
#include <optional>

namespace crossdesk {

class PrivacyDisconnectHold {
 public:
  explicit PrivacyDisconnectHold(uint64_t now) : deadline_(now + 3000) {}

  bool ShouldRestore(uint64_t now, std::optional<bool> locked,
                     std::optional<uint32_t> last_input) {
    if (initial_input_) {
      return locked == false || (last_input && last_input != initial_input_);
    }
    // Establish the baseline after lock to ignore input cleanup from the
    // just-closed remote session.
    if (locked == true && last_input) {
      initial_input_ = last_input;
      return false;
    }
    return now >= deadline_;
  }

 private:
  uint64_t deadline_;
  std::optional<uint32_t> initial_input_;
};

}  // namespace crossdesk
