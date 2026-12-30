#pragma once

#include <string>
#include <string_view>
#include <unordered_map>

namespace kb {

// Fixed Bangla Unicode keyboard layout (Probhat-inspired).
// Maps physical ASCII keys directly to Bengali Unicode letters, kars, and digits.
class BanglaFixedLayout {
public:
    BanglaFixedLayout() { init_map(); }

    std::string map_char(char ch) const {
        auto it = map_.find(ch);
        if (it != map_.end()) {
            return it->second;
        }
        return std::string(1, ch);
    }

    std::string translate(std::string_view input) const {
        std::string out;
        out.reserve(input.size() * 3);
        for (char ch : input) {
            out += map_char(ch);
        }
        return out;
    }

    static std::string keymap_help() {
        return
            "Bangla Fixed Layout (Probhat-inspired)\n"
            "--------------------------------------\n"
            "Row 1 (digits): 0->০  1->১  2->২  3->৩  4->৪  5->৫  6->৬  7->৭  8->৮  9->৯\n"
            "Row 2 (top):    q->দ Q->ধ  w->ূ W->ঊ  e->ী E->ঈ  r->র R->ড়  t->ট T->ঠ\n"
            "                y->এ Y->ঐ  u->ু U->উ  i->ি I->ই  o->ও O->ঔ  p->প P->ফ\n"
            "                [->ে {->ৈ  ]->ো }->ৌ\n"
            "Row 3 (home):   a->া A->অ  s->স S->ষ  d->ড D->ঢ  f->ত F->থ  g->গ G->ঘ\n"
            "                h->হ H->ঃ  j->জ J->ঝ  k->ক K->খ  l->ল L->ং  ;->ঁ\n"
            "Row 4 (bottom): z->য় Z->য  x->শ X->ঢ়  c->চ C->ছ  v->আ V->ঋ  b->ব B->ভ\n"
            "                n->ন N->ণ  m->ম M->ঞ  /->্ (hasanta)  .->।\n";
    }

private:
    std::unordered_map<char, std::string> map_;

    void init_map() {
        map_ = {
            // Digits
            {'0', "০"}, {'1', "১"}, {'2', "২"}, {'3', "৩"}, {'4', "৪"},
            {'5', "৫"}, {'6', "৬"}, {'7', "৭"}, {'8', "৮"}, {'9', "৯"},

            // Top row
            {'q', "দ"}, {'Q', "ধ"},
            {'w', "ূ"}, {'W', "ঊ"},
            {'e', "ী"}, {'E', "ঈ"},
            {'r', "র"}, {'R', "ড়"},
            {'t', "ট"}, {'T', "ঠ"},
            {'y', "এ"}, {'Y', "ঐ"},
            {'u', "ু"}, {'U', "উ"},
            {'i', "ি"}, {'I', "ই"},
            {'o', "ও"}, {'O', "ঔ"},
            {'p', "প"}, {'P', "ফ"},
            {'[', "ে"}, {'{', "ৈ"},
            {']', "ো"}, {'}', "ৌ"},

            // Home row
            {'a', "া"}, {'A', "অ"},
            {'s', "স"}, {'S', "ষ"},
            {'d', "ড"}, {'D', "ঢ"},
            {'f', "ত"}, {'F', "থ"},
            {'g', "গ"}, {'G', "ঘ"},
            {'h', "হ"}, {'H', "ঃ"},
            {'j', "জ"}, {'J', "ঝ"},
            {'k', "ক"}, {'K', "খ"},
            {'l', "ল"}, {'L', "ং"},
            {';', "ঁ"}, {':', "ঃ"},

            // Bottom row
            {'z', "য়"}, {'Z', "য"},
            {'x', "শ"}, {'X', "ঢ়"},
            {'c', "চ"}, {'C', "ছ"},
            {'v', "আ"}, {'V', "ঋ"},
            {'b', "ব"}, {'B', "ভ"},
            {'n', "ন"}, {'N', "ণ"},
            {'m', "ম"}, {'M', "ঞ"},

            // Joiner & punctuation
            {'/', "্"}, {'?', "্"},
            {'.', "।"}, {'\\', "ৎ"},
            {'|', "।"}, {'`', "ৃ"},
        };
    }
};

} // namespace kb
