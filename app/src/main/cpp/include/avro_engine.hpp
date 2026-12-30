#pragma once

#include "utf8_util.hpp"

#include <cctype>
#include <string>
#include <string_view>
#include <vector>

namespace kb {

// Rule-based Avro Phonetic transliteration engine.
// Converts Romanized Bengali (phonetic English) into Unicode Bangla (UTF-8).
class AvroEngine {
public:
    enum class RuleKind {
        Vowel,      // Uses independent vowel at start/after non-consonant, kar after consonant
        Consonant,  // Literal consonant / conjunct
        Direct      // Always emits exact output (digits, punctuation, modifiers, hasanta)
    };

    struct Rule {
        std::string_view pattern;
        std::string_view independent_or_out;
        std::string_view kar; // Used only when kind == RuleKind::Vowel
        RuleKind kind;
    };

    AvroEngine() { init_rules(); }

    // Transliterates an entire phonetic string into Unicode Bangla (UTF-8).
    std::string transliterate(std::string_view input) const {
        std::string out;
        out.reserve(input.size() * 3);

        size_t pos = 0;
        bool at_word_start = true;
        bool after_consonant = false;

        while (pos < input.size()) {
            const char ch = input[pos];

            // Handle word boundaries / whitespace directly.
            if (std::isspace(static_cast<unsigned char>(ch))) {
                out.push_back(ch);
                at_word_start = true;
                after_consonant = false;
                ++pos;
                continue;
            }

            // Explicit joiner / hasanta shortcut: `` `` or `
            if (ch == '`') {
                if (after_consonant) {
                    out += "্";
                    after_consonant = false;
                }
                at_word_start = false;
                ++pos;
                continue;
            }

            // Match the longest pattern from our sorted rule table.
            const Rule* matched = nullptr;
            for (const auto& rule : rules_) {
                if (pos + rule.pattern.size() <= input.size() &&
                    input.substr(pos, rule.pattern.size()) == rule.pattern) {
                    matched = &rule;
                    break;
                }
            }

            if (matched) {
                if (matched->kind == RuleKind::Vowel) {
                    if (matched->pattern == "o" && after_consonant && !at_word_start) {
                        // Inherent 'o' after a consonant produces no kar unless it starts a vowel.
                        // e.g. "koro" -> কর, "mon" -> মন
                        // Exception: if explicitly followed by another rule, handled naturally.
                        after_consonant = false;
                            } else if (after_consonant && !matched->kar.empty()) {
                        out += matched->kar;
                        after_consonant = false;
                            } else {
                        out += matched->independent_or_out;
                        after_consonant = false;
                            }
                    at_word_start = false;
                } else if (matched->kind == RuleKind::Consonant) {
                    out += matched->independent_or_out;
                    after_consonant = true;
                        at_word_start = false;
                } else {
                    // Direct output (digits, punctuation, modifiers like ং, ঃ, ঁ, ।)
                    out += matched->independent_or_out;
                    if (matched->independent_or_out == "্") {
                            after_consonant = false;
                    } else if (matched->independent_or_out == "।" ||
                               matched->independent_or_out == "," ||
                               matched->independent_or_out == "?" ||
                               matched->independent_or_out == "!") {
                        at_word_start = true;
                        after_consonant = false;
                            } else {
                        after_consonant = false;
                                at_word_start = false;
                    }
                }
                pos += matched->pattern.size();
            } else {
                // Unknown character passes through unchanged.
                out.push_back(ch);
                at_word_start = (ch == '-' || ch == '/' || ch == '(' || ch == '"' || ch == '\'');
                after_consonant = false;
                ++pos;
            }
        }
        return out;
    }

    // Returns a compact human-readable Avro cheat sheet.
    static std::string keymap_help() {
        return
            "Avro Phonetic Quick Reference\n"
            "-----------------------------\n"
            "Vowels (auto-converts to kars after consonants):\n"
            "  o  -> অ (inherent)   a  -> আ / া    i  -> ই / ি    I  -> ঈ / ী\n"
            "  u  -> উ / ু          U  -> ঊ / ূ    rri-> ঋ / ৃ    e  -> এ / ে\n"
            "  OI -> ঐ / ৈ          O  -> ও / ো    OU -> ঔ / ৌ\n"
            "\n"
            "Consonants:\n"
            "  k  -> ক   kh -> খ   g  -> গ   gh -> ঘ   Ng -> ঙ\n"
            "  c  -> চ   ch -> ছ   j  -> জ   jh -> ঝ   NG -> ঞ\n"
            "  T  -> ট   Th -> ঠ   D  -> ড   Dh -> ঢ   N  -> ণ\n"
            "  t  -> ত   th -> থ   d  -> দ   dh -> ধ   n  -> ন\n"
            "  p  -> প   ph/f->ফ   b  -> ব   bh/v->ভ   m  -> ম\n"
            "  z  -> য   r  -> র   l  -> ল   sh/S-> শ   Sh -> ষ   s -> স   h -> হ\n"
            "  R  -> ড়   Rh -> ঢ়   y/Y-> য়   t``-> ৎ\n"
            "\n"
            "Common Conjuncts & Modifiers:\n"
            "  kSh -> ক্ষ   ng -> ং   : -> ঃ   ^ -> ঁ   ` -> ্ (hasanta joiner)\n"
            "  pr  -> প্র   tr -> ত্র  kr -> ক্র  nd -> ন্দ  nt -> ন্ত  st -> স্ত\n"
            "  .   -> ।    .. -> .    0-9 -> ০-৯\n";
    }

private:
    std::vector<Rule> rules_;

    void init_rules() {
        // Ordered longest-pattern-first so multi-character sequences always match before prefixes.
        rules_ = {
            // 4-char sequences
            {"chh", "ছ", "", RuleKind::Consonant},

            // 3-char sequences (vowels, conjuncts, special)
            {"rri", "ঋ", "ৃ", RuleKind::Vowel},
            {"kSh", "ক্ষ", "", RuleKind::Consonant},
            {"Ngk", "ঙ্ক", "", RuleKind::Consonant},
            {"Ngg", "ঙ্গ", "", RuleKind::Consonant},
            {"t``", "ৎ", "", RuleKind::Direct},
            {"shc", "শ্চ", "", RuleKind::Consonant},
            {"ndh", "ন্ধ", "", RuleKind::Consonant},
            {"nth", "ন্থ", "", RuleKind::Consonant},
            {"sth", "স্থ", "", RuleKind::Consonant},
            {"sph", "স্ফ", "", RuleKind::Consonant},
            {"skh", "স্খ", "", RuleKind::Consonant},
            {"str", "স্ত্র", "", RuleKind::Consonant},
            {"bhl", "ভ্ল", "", RuleKind::Consonant},
            {"khl", "খ্ল", "", RuleKind::Consonant},
            {"phl", "ফ্ল", "", RuleKind::Consonant},
            {"tth", "ত্থ", "", RuleKind::Consonant},
            {"ddh", "দ্ধ", "", RuleKind::Consonant},
            {"bhr", "ভ্র", "", RuleKind::Consonant},
            {"dhr", "ধ্র", "", RuleKind::Consonant},
            {"ghr", "ঘ্র", "", RuleKind::Consonant},
            {"phr", "ফ্র", "", RuleKind::Consonant},
            {"shr", "শ্র", "", RuleKind::Consonant},
            {"ShT", "ষ্ট", "", RuleKind::Consonant},
            {"ShN", "ষ্ণ", "", RuleKind::Consonant},
            {"Shp", "ষ্প", "", RuleKind::Consonant},
            {"Shk", "ষ্ক", "", RuleKind::Consonant},
            {"Shm", "ষ্ম", "", RuleKind::Consonant},
            {"...", "...", "", RuleKind::Direct},

            // 2-char vowels & kars
            {"OI", "ঐ", "ৈ", RuleKind::Vowel},
            {"OU", "ঔ", "ৌ", RuleKind::Vowel},
            {"oo", "ও", "ো", RuleKind::Vowel},
            {"ee", "ঈ", "ী", RuleKind::Vowel},
            {"aa", "আ", "া", RuleKind::Vowel},
            {"uu", "ঊ", "ূ", RuleKind::Vowel},

            // 2-char consonants & aspirated letters
            {"kh", "খ", "", RuleKind::Consonant},
            {"gh", "ঘ", "", RuleKind::Consonant},
            {"Ng", "ঙ", "", RuleKind::Consonant},
            {"ng", "ং", "", RuleKind::Direct},
            {"ch", "ছ", "", RuleKind::Consonant},
            {"jh", "ঝ", "", RuleKind::Consonant},
            {"NG", "ঞ", "", RuleKind::Consonant},
            {"Th", "ঠ", "", RuleKind::Consonant},
            {"Dh", "ঢ", "", RuleKind::Consonant},
            {"th", "থ", "", RuleKind::Consonant},
            {"dh", "ধ", "", RuleKind::Consonant},
            {"ph", "ফ", "", RuleKind::Consonant},
            {"bh", "ভ", "", RuleKind::Consonant},
            {"sh", "শ", "", RuleKind::Consonant},
            {"Sh", "ষ", "", RuleKind::Consonant},
            {"Rh", "ঢ়", "", RuleKind::Consonant},

            // 2-char frequent conjuncts
            {"kk", "ক্ক", "", RuleKind::Consonant},
            {"kt", "ক্ত", "", RuleKind::Consonant},
            {"kr", "ক্র", "", RuleKind::Consonant},
            {"kl", "ক্ল", "", RuleKind::Consonant},
            {"gr", "গ্র", "", RuleKind::Consonant},
            {"gl", "গ্ল", "", RuleKind::Consonant},
            {"gg", "জ্ঞ", "", RuleKind::Consonant},
            {"cc", "চ্চ", "", RuleKind::Consonant},
            {"jj", "জ্জ", "", RuleKind::Consonant},
            {"TT", "ট্ট", "", RuleKind::Consonant},
            {"tr", "ত্র", "", RuleKind::Consonant},
            {"tt", "ত্ত", "", RuleKind::Consonant},
            {"dr", "দ্র", "", RuleKind::Consonant},
            {"dd", "দ্দ", "", RuleKind::Consonant},
            {"nd", "ন্দ", "", RuleKind::Consonant},
            {"nt", "ন্ত", "", RuleKind::Consonant},
            {"nn", "ন্ন", "", RuleKind::Consonant},
            {"pr", "প্র", "", RuleKind::Consonant},
            {"pl", "প্ল", "", RuleKind::Consonant},
            {"pp", "প্প", "", RuleKind::Consonant},
            {"pt", "প্ত", "", RuleKind::Consonant},
            {"br", "ব্র", "", RuleKind::Consonant},
            {"bl", "ব্ল", "", RuleKind::Consonant},
            {"bd", "ব্দ", "", RuleKind::Consonant},
            {"mb", "ম্ব", "", RuleKind::Consonant},
            {"mp", "ম্প", "", RuleKind::Consonant},
            {"mm", "ম্ম", "", RuleKind::Consonant},
            {"ll", "ল্ল", "", RuleKind::Consonant},
            {"st", "স্ত", "", RuleKind::Consonant},
            {"sp", "স্প", "", RuleKind::Consonant},
            {"sk", "স্ক", "", RuleKind::Consonant},
            {"sn", "স্ন", "", RuleKind::Consonant},
            {"sm", "স্ম", "", RuleKind::Consonant},
            {"sr", "স্র", "", RuleKind::Consonant},
            {"sw", "স্ব", "", RuleKind::Consonant},
            {"hm", "হ্ম", "", RuleKind::Consonant},
            {"hr", "হ্র", "", RuleKind::Consonant},
            {"..", ".", "", RuleKind::Direct},

            // 1-char vowels
            {"a", "আ", "া", RuleKind::Vowel},
            {"A", "আ", "া", RuleKind::Vowel},
            {"i", "ই", "ি", RuleKind::Vowel},
            {"I", "ঈ", "ী", RuleKind::Vowel},
            {"u", "উ", "ু", RuleKind::Vowel},
            {"U", "ঊ", "ূ", RuleKind::Vowel},
            {"e", "এ", "ে", RuleKind::Vowel},
            {"E", "এ", "ে", RuleKind::Vowel},
            {"o", "অ", "", RuleKind::Vowel},
            {"O", "ও", "ো", RuleKind::Vowel},

            // 1-char consonants
            {"k", "ক", "", RuleKind::Consonant},
            {"K", "ক", "", RuleKind::Consonant},
            {"g", "গ", "", RuleKind::Consonant},
            {"G", "গ", "", RuleKind::Consonant},
            {"c", "চ", "", RuleKind::Consonant},
            {"C", "চ", "", RuleKind::Consonant},
            {"j", "জ", "", RuleKind::Consonant},
            {"J", "জ", "", RuleKind::Consonant},
            {"T", "ট", "", RuleKind::Consonant},
            {"D", "ড", "", RuleKind::Consonant},
            {"N", "ণ", "", RuleKind::Consonant},
            {"t", "ত", "", RuleKind::Consonant},
            {"d", "দ", "", RuleKind::Consonant},
            {"n", "ন", "", RuleKind::Consonant},
            {"p", "প", "", RuleKind::Consonant},
            {"P", "প", "", RuleKind::Consonant},
            {"f", "ফ", "", RuleKind::Consonant},
            {"F", "ফ", "", RuleKind::Consonant},
            {"b", "ব", "", RuleKind::Consonant},
            {"B", "ব", "", RuleKind::Consonant},
            {"v", "ভ", "", RuleKind::Consonant},
            {"V", "ভ", "", RuleKind::Consonant},
            {"m", "ম", "", RuleKind::Consonant},
            {"M", "ম", "", RuleKind::Consonant},
            {"z", "য", "", RuleKind::Consonant},
            {"Z", "্য", "", RuleKind::Direct}, // ya-phala shortcut
            {"r", "র", "", RuleKind::Consonant},
            {"R", "ড়", "", RuleKind::Consonant},
            {"l", "ল", "", RuleKind::Consonant},
            {"L", "ল", "", RuleKind::Consonant},
            {"S", "শ", "", RuleKind::Consonant},
            {"s", "স", "", RuleKind::Consonant},
            {"h", "হ", "", RuleKind::Consonant},
            {"H", "হ", "", RuleKind::Consonant},
            {"y", "য়", "", RuleKind::Consonant},
            {"Y", "য়", "", RuleKind::Consonant},
            {"w", "ব", "", RuleKind::Consonant},
            {"W", "ও", "ো", RuleKind::Vowel},
            {"q", "ক", "", RuleKind::Consonant},
            {"Q", "ক", "", RuleKind::Consonant},
            {"x", "ক্স", "", RuleKind::Consonant},
            {"X", "ক্স", "", RuleKind::Consonant},

            // Modifiers & punctuation
            {":", "ঃ", "", RuleKind::Direct},
            {"^", "ঁ", "", RuleKind::Direct},
            {".", "।", "", RuleKind::Direct},

            // Bengali digits
            {"0", "০", "", RuleKind::Direct},
            {"1", "১", "", RuleKind::Direct},
            {"2", "২", "", RuleKind::Direct},
            {"3", "৩", "", RuleKind::Direct},
            {"4", "৪", "", RuleKind::Direct},
            {"5", "৫", "", RuleKind::Direct},
            {"6", "৬", "", RuleKind::Direct},
            {"7", "৭", "", RuleKind::Direct},
            {"8", "৮", "", RuleKind::Direct},
            {"9", "৯", "", RuleKind::Direct},
        };
    }
};

} // namespace kb
