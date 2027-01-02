#ifndef CROSSDESK_TEST_CHECK_H_
#define CROSSDESK_TEST_CHECK_H_

#include <cstdlib>
#include <iostream>

#define CROSSDESK_TEST_CHECK(expr)                                          \
  do {                                                                      \
    if (!(expr)) {                                                          \
      std::cerr << "CHECK failed: " #expr " (" << __FILE__ << ":"           \
                << __LINE__ << ")\n";                                       \
      std::exit(1);                                                         \
    }                                                                       \
  } while (0)

#endif  // CROSSDESK_TEST_CHECK_H_
