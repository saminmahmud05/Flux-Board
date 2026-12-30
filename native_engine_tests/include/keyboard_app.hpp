#pragma once

#include "avro_engine.hpp"
#include "bangla_fixed_layout.hpp"

#include <fstream>
#include <string>
#include <string_view>

namespace kb {

enum class LayoutMode {
    English,
    BanglaFixed,
    BanglaAvro
};

inline std::string_view mode_label(LayoutMode mode) {
    switch (mode) {
        case LayoutMode::English:     return "EN";
        case LayoutMode::BanglaFixed: return "BN-Probhat";
        case LayoutMode::BanglaAvro:  return "BN-Avro";
    }
    return "EN";
}

class KeyboardApp {
public:
    LayoutMode mode() const { return mode_; }

    void set_mode(LayoutMode mode) {
        // Commit any pending Avro phonetic buffer before switching modes.
        flush_pending();
        mode_ = mode;
    }

    LayoutMode cycle_mode() {
        switch (mode_) {
            case LayoutMode::English:     set_mode(LayoutMode::BanglaFixed); break;
            case LayoutMode::BanglaFixed: set_mode(LayoutMode::BanglaAvro); break;
            case LayoutMode::BanglaAvro:  set_mode(LayoutMode::English); break;
        }
        return mode_;
    }

    // Processes a full line of input in the current mode and appends it to the document.
    std::string process_line(std::string_view line) {
        std::string converted;
        switch (mode_) {
            case LayoutMode::English:
                converted = std::string(line);
                break;
            case LayoutMode::BanglaFixed:
                converted = fixed_layout_.translate(line);
                break;
            case LayoutMode::BanglaAvro:
                converted = avro_engine_.transliterate(line);
                break;
        }
        if (!document_.empty()) {
            document_.push_back('\n');
        }
        document_ += converted;
        return converted;
    }

    // Real-time keystroke handler for interactive raw-terminal mode.
    void push_char(char ch) {
        if (ch == '\r' || ch == '\n') {
            flush_pending();
            document_.push_back('\n');
            return;
        }

        if (mode_ == LayoutMode::English) {
            document_.push_back(ch);
        } else if (mode_ == LayoutMode::BanglaFixed) {
            document_ += fixed_layout_.map_char(ch);
        } else {
            if (ch == ' ' || ch == '\t') {
                flush_pending();
                document_.push_back(ch);
            } else {
                avro_pending_.push_back(ch);
            }
        }
    }

    void backspace() {
        if (!avro_pending_.empty()) {
            avro_pending_.pop_back();
        } else {
            pop_last_codepoint(document_);
        }
    }

    void flush_pending() {
        if (!avro_pending_.empty()) {
            document_ += avro_engine_.transliterate(avro_pending_);
            avro_pending_.clear();
        }
    }

    void clear() {
        avro_pending_.clear();
        document_.clear();
    }

    // Current display text including live Avro preview.
    std::string display_text() const {
        if (avro_pending_.empty()) return document_;
        return document_ + avro_engine_.transliterate(avro_pending_);
    }

    const std::string& raw_avro_pending() const { return avro_pending_; }
    const std::string& committed_text() const { return document_; }

    bool save_to_file(const std::string& path) {
        flush_pending();
        std::ofstream ofs(path, std::ios::binary);
        if (!ofs) return false;
        ofs << document_;
        return true;
    }

    std::string active_keymap_help() const {
        switch (mode_) {
            case LayoutMode::English:
                return "English QWERTY: Standard direct ASCII typing.\n";
            case LayoutMode::BanglaFixed:
                return BanglaFixedLayout::keymap_help();
            case LayoutMode::BanglaAvro:
                return AvroEngine::keymap_help();
        }
        return "";
    }

private:
    LayoutMode mode_ = LayoutMode::English;
    BanglaFixedLayout fixed_layout_;
    AvroEngine avro_engine_;
    std::string document_;
    std::string avro_pending_;
};

} // namespace kb
