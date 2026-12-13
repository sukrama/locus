// Host test for the assembler shim: prints bytes for the four target modes.
#include <cstdint>
#include <cstdio>

extern "C" int locus_assemble(int arch, const char *text, uint64_t address,
                              uint8_t *out, int out_cap, char *err,
                              int err_cap);

int main() {
  struct Case { int arch; const char *name; const char *text; };
  const Case cases[] = {
      {0, "aarch64", "mov w0, #1\nret\n"},
      {1, "arm", "mov r0, #1\nbx lr\n"},
      {2, "thumb", "movs r0, #1\nbx lr\n"},
      {3, "x86_64", "mov eax, 1\nret\n"},
      {0, "aarch64-label", "b done\nmov w0, #2\ndone:\nret\n"},
      {3, "x86_64-bad", "mov eax,\n"},
  };
  int failures = 0;
  for (const Case &c : cases) {
    uint8_t out[256];
    char err[512] = {};
    int n = locus_assemble(c.arch, c.text, 0, out, sizeof(out), err, sizeof(err));
    std::printf("%s: ", c.name);
    if (n < 0) {
      std::printf("ERROR %s", err);
      if (c.arch != 3 || c.name[7] != 'b') failures++;
    } else {
      for (int i = 0; i < n; i++) std::printf("%02x", out[i]);
      std::printf(" (%d bytes)\n", n);
    }
  }
  return failures;
}
