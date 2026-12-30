#include "keyboard_app.hpp"

#include <iostream>
#include <string>

#ifndef _WIN32
#include <unistd.h>
#endif

namespace {

void print_banner() {
    std::cout
        << "========================================\n"
        << "  Bangla & English Keyboard App (C++17)\n"
        << "========================================\n"
        << "Modes:  English  |  Bangla (Probhat)  |  Bangla (Avro)\n"
        << "Commands:\n"
        << "  :en          Switch to English\n"
        << "  :bn          Switch to Bangla (Fixed / Probhat)\n"
        << "  :avro        Switch to Bangla (Avro Phonetic)\n"
        << "  :next        Cycle to next keyboard layout\n"
        << "  :map         Show keymap for the current layout\n"
        << "  :show        Display everything typed so far\n"
        << "  :clear       Clear the buffer\n"
        << "  :save <file> Save buffer as UTF-8 text file\n"
        << "  :help        Show commands\n"
        << "  :quit        Exit\n\n";
}

} // namespace

int main() {
    kb::KeyboardApp app;
    print_banner();

    std::string line;
    while (true) {
        std::cout << "[" << kb::mode_label(app.mode()) << "]> " << std::flush;
        if (!std::getline(std::cin, line)) {
            break;
        }

        if (line == ":quit" || line == ":q" || line == ":exit") {
            break;
        } else if (line == ":en") {
            app.set_mode(kb::LayoutMode::English);
            std::cout << "Switched to English.\n";
        } else if (line == ":bn") {
            app.set_mode(kb::LayoutMode::BanglaFixed);
            std::cout << "Switched to Bangla (Fixed / Probhat).\n";
        } else if (line == ":avro") {
            app.set_mode(kb::LayoutMode::BanglaAvro);
            std::cout << "Switched to Bangla (Avro Phonetic).\n";
        } else if (line == ":next") {
            auto m = app.cycle_mode();
            std::cout << "Switched to " << kb::mode_label(m) << ".\n";
        } else if (line == ":map") {
            std::cout << "\n" << app.active_keymap_help() << "\n";
        } else if (line == ":show") {
            std::cout << "\n--- Buffer ---\n" << app.display_text() << "\n--------------\n";
        } else if (line == ":clear") {
            app.clear();
            std::cout << "Buffer cleared.\n";
        } else if (line.rfind(":save ", 0) == 0) {
            std::string path = line.substr(6);
            if (path.empty()) {
                std::cout << "Usage: :save <filename>\n";
            } else if (app.save_to_file(path)) {
                std::cout << "Saved UTF-8 output to: " << path << "\n";
            } else {
                std::cout << "Failed to save to: " << path << "\n";
            }
        } else if (line == ":help") {
            print_banner();
        } else {
            std::string out = app.process_line(line);
            std::cout << "  => " << out << "\n";
        }
    }

    if (!app.display_text().empty()) {
        std::cout << "\nFinal Output:\n" << app.display_text() << "\n";
    }
    return 0;
}
