#include "keyboard_app.hpp"

#include <cstdlib>
#include <iostream>
#include <string>

int main() {
    kb::AvroEngine avro;
    kb::BanglaFixedLayout fixed;
    kb::KeyboardApp app;

    auto expect = [](const std::string& label, const std::string& actual, const std::string& expected) {
        if (actual != expected) {
            std::cerr << "[FAIL] " << label << "\n  expected: " << expected << "\n  actual:   " << actual << "\n";
            std::exit(1);
        }
        std::cout << "[PASS] " << label << " -> " << actual << "\n";
    };

    // 1. Avro Phonetic tests
    expect("Avro: ami", avro.transliterate("ami"), "আমি");
    expect("Avro: bangla", avro.transliterate("bangla"), "বাংলা");
    expect("Avro: bangladesh", avro.transliterate("bangladesh"), "বাংলাদেশ");
    expect("Avro: gan", avro.transliterate("gan"), "গান");
    expect("Avro: gai", avro.transliterate("gai"), "গাই");
    expect("Avro: sentence", avro.transliterate("ami banglay gan gai."), "আমি বাংলায় গান গাই।");
    expect("Avro: digits", avro.transliterate("2026"), "২০২৬");
    expect("Avro: conjunct kSh", avro.transliterate("kSh"), "ক্ষ");
    expect("Avro: conjunct pr", avro.transliterate("pr"), "প্র");
    expect("Avro: explicit hasanta", avro.transliterate("k`t"), "ক্ত");
    expect("Avro: vowel at start OI", avro.transliterate("OI"), "ঐ");
    expect("Avro: kar after consonant kOI", avro.transliterate("kOI"), "কৈ");

    // 2. Fixed Bangla (Probhat-inspired) tests
    expect("Fixed: k-a-l", fixed.translate("kal"), "কাল");
    expect("Fixed: digits", fixed.translate("12345"), "১২৩৪৫");
    expect("Fixed: q-]-l", fixed.translate("q]l"), "দোল");
    expect("Fixed: d-o-i", fixed.translate("doi"), "ডওি");

    // 3. KeyboardApp mode switching & buffer tests
    app.set_mode(kb::LayoutMode::English);
    expect("Mode EN", app.process_line("Hello World!"), "Hello World!");

    app.set_mode(kb::LayoutMode::BanglaAvro);
    expect("Mode Avro", app.process_line("bangla"), "বাংলা");

    app.set_mode(kb::LayoutMode::BanglaFixed);
    expect("Mode Fixed", app.process_line("kal"), "কাল");

    // Real-time Avro typing + backspace
    app.clear();
    app.set_mode(kb::LayoutMode::BanglaAvro);
    for (char c : std::string("amix")) app.push_char(c);
    app.backspace(); // removes 'x'
    app.flush_pending();
    expect("Live Avro backspace", app.display_text(), "আমি");

    std::cout << "\nAll keyboard tests passed.\n";
    return 0;
}
