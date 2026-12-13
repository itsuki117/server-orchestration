// ホストで実行: g++ -std=c++17 -Wall -Wextra -Werror -I../include test_json_extract.cpp -o /tmp/t && /tmp/t
#include <cassert>
#include <cstdio>
#include <cstring>
#include "json_extract.h"

int main() {
  char v[16];
  assert(jsonExtractString(R"({"command":"wake","state":"waking"})", "command", v, sizeof v));
  assert(strcmp(v, "wake") == 0);
  assert(jsonExtractString(R"({"state":"waking","command":"none"})", "command", v, sizeof v));
  assert(strcmp(v, "none") == 0);
  assert(jsonExtractString("{ \"command\" : \"wake\" }", "command", v, sizeof v));
  assert(strcmp(v, "wake") == 0);
  // 値として "command" が出てきてもキーと誤認しない
  assert(jsonExtractString(R"({"state":"command","command":"none"})", "command", v, sizeof v));
  assert(strcmp(v, "none") == 0);
  // 前方一致のキーを誤認しない
  assert(!jsonExtractString(R"({"commandX":"wake"})", "command", v, sizeof v));
  assert(!jsonExtractString(R"({"error":"unauthorized"})", "command", v, sizeof v));
  assert(!jsonExtractString(R"({"command":123})", "command", v, sizeof v));
  assert(!jsonExtractString(R"({"command":"wak)", "command", v, sizeof v));
  char tiny[4];
  assert(!jsonExtractString(R"({"command":"wake"})", "command", tiny, sizeof tiny));
  assert(!jsonExtractString("", "command", v, sizeof v));
  assert(!jsonExtractString(nullptr, "command", v, sizeof v));
  puts("json_extract: all tests passed");
  return 0;
}
