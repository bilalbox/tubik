#include <cstdio>
#include <string>

bool run_component_tests(const std::string& fixtures_dir);
bool run_parity_and_policy_tests(const std::string& fixtures_dir, const std::string& assets_dir);
bool run_frame_contract_tests(const std::string& assets_dir);

int main(int argc, char** argv) {
    if (argc < 3) {
        std::fprintf(stderr, "Usage: %s <fixtures_dir> <assets_dir>\n", argv[0]);
        return 2;
    }
    const std::string fixtures_dir = argv[1];
    const std::string assets_dir = argv[2];

    if (!run_component_tests(fixtures_dir)) {
        std::fprintf(stderr, "Component tests FAILED\n");
        return 1;
    }
    if (!run_parity_and_policy_tests(fixtures_dir, assets_dir)) {
        std::fprintf(stderr, "Parity and policy tests FAILED\n");
        return 1;
    }
    if (!run_frame_contract_tests(assets_dir)) {
        std::fprintf(stderr, "Frame contract tests FAILED\n");
        return 1;
    }
    std::printf("ALL tubik_dsp_tests PASSED\n");
    return 0;
}
