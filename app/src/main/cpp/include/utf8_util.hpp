#pragma once

#include <cstdint>
#include <string>

namespace kb {

// Checks whether a UTF-8 sequence starting at the end of `s` is a Bengali consonant
// or special character that accepts dependent vowel signs (kars).
inline bool is_bengali_consonant(char32_t cp) {
    return (cp >= U'\u0995' && cp <= U'\u09B9') ||
           cp == U'\u09DC' || cp == U'\u09DD' || cp == U'\u09DF' ||
           cp == U'\u09F0' || cp == U'\u09F1';
}

inline bool is_bengali_hasanta(char32_t cp) {
    return cp == U'\u09CD';
}

inline bool is_bengali_kar(char32_t cp) {
    return (cp >= U'\u09BE' && cp <= U'\u09CC');
}

inline bool is_bengali_vowel(char32_t cp) {
    return (cp >= U'\u0985' && cp <= U'\u0994');
}

// Decodes the last UTF-8 codepoint in `s`. Returns 0 if `s` is empty or invalid.
inline char32_t last_codepoint(const std::string& s) {
    if (s.empty()) return 0;
    size_t i = s.size() - 1;
    while (i > 0 && (static_cast<unsigned char>(s[i]) & 0xC0) == 0x80) {
        --i;
    }
    const unsigned char* p = reinterpret_cast<const unsigned char*>(s.data() + i);
    size_t avail = s.size() - i;
    if (p[0] < 0x80) return p[0];
    if ((p[0] & 0xE0) == 0xC0 && avail >= 2) {
        return ((p[0] & 0x1F) << 6) | (p[1] & 0x3F);
    }
    if ((p[0] & 0xF0) == 0xE0 && avail >= 3) {
        return ((p[0] & 0x0F) << 12) | ((p[1] & 0x3F) << 6) | (p[2] & 0x3F);
    }
    if ((p[0] & 0xF8) == 0xF0 && avail >= 4) {
        return ((p[0] & 0x07) << 18) | ((p[1] & 0x3F) << 12) |
               ((p[2] & 0x3F) << 6) | (p[3] & 0x3F);
    }
    return 0;
}

// Removes the last UTF-8 codepoint from `s`. Returns true if removed.
inline bool pop_last_codepoint(std::string& s) {
    if (s.empty()) return false;
    size_t i = s.size() - 1;
    while (i > 0 && (static_cast<unsigned char>(s[i]) & 0xC0) == 0x80) {
        --i;
    }
    s.erase(i);
    return true;
}

} // namespace kb
