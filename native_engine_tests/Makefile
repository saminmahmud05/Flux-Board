CXX      := g++
CXXFLAGS := -std=c++17 -Wall -Wextra -Wpedantic -O2 -Iinclude

APP_BIN  := build/keyboard_app
TEST_BIN := build/test_keyboard

.PHONY: all test clean run

all: $(APP_BIN)

$(APP_BIN): src/main.cpp include/keyboard_app.hpp include/avro_engine.hpp include/bangla_fixed_layout.hpp include/utf8_util.hpp
	@mkdir -p build
	$(CXX) $(CXXFLAGS) src/main.cpp -o $(APP_BIN)

$(TEST_BIN): tests/test_keyboard.cpp include/keyboard_app.hpp include/avro_engine.hpp include/bangla_fixed_layout.hpp include/utf8_util.hpp
	@mkdir -p build
	$(CXX) $(CXXFLAGS) tests/test_keyboard.cpp -o $(TEST_BIN)

test: $(TEST_BIN)
	./$(TEST_BIN)

run: $(APP_BIN)
	./$(APP_BIN)

clean:
	rm -rf build
