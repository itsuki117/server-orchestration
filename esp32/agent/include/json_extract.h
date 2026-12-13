// 依存ライブラリなしで、フラットな JSON から文字列値を 1 つ取り出す（{"command":"wake",...} 用）
// Arduino に依存しないのでホストでもテストできる（test/test_json_extract.cpp）
#pragma once
#include <stddef.h>
#include <string.h>

// key の文字列値を out にコピーする。見つからない / 文字列でない / 入りきらない場合は false。
inline bool jsonExtractString(const char *json, const char *key, char *out, size_t outSize) {
  if (!json || !key || !out || outSize == 0) return false;
  const size_t keyLen = strlen(key);
  const char *p = json;
  while ((p = strchr(p, '"')) != nullptr) {
    const char *k = p + 1;
    if (strncmp(k, key, keyLen) == 0 && k[keyLen] == '"') {
      const char *q = k + keyLen + 1;
      while (*q == ' ' || *q == '\t' || *q == '\r' || *q == '\n') q++;
      if (*q != ':') { p = k + keyLen + 1; continue; }  // 値として出てきた同名文字列
      q++;
      while (*q == ' ' || *q == '\t' || *q == '\r' || *q == '\n') q++;
      if (*q != '"') return false;
      q++;
      size_t n = 0;
      while (*q && *q != '"') {
        if (*q == '\\') return false;  // エスケープを含む値は想定外
        if (n + 1 >= outSize) return false;
        out[n++] = *q++;
      }
      if (*q != '"') return false;
      out[n] = '\0';
      return true;
    }
    // この文字列リテラルを読み飛ばす
    const char *end = strchr(k, '"');
    if (!end) return false;
    p = end + 1;
  }
  return false;
}
