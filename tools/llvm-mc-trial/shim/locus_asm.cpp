// Minimal assembler shim over LLVM MC: text in, machine bytes out.
// Trial for Locus APK native patching. English only.
#include "llvm/ADT/SmallVector.h"
#include "llvm/MC/MCAsmBackend.h"
#include "llvm/MC/MCAsmInfo.h"
#include "llvm/MC/MCCodeEmitter.h"
#include "llvm/MC/MCContext.h"
#include "llvm/MC/MCInstrInfo.h"
#include "llvm/MC/MCObjectFileInfo.h"
#include "llvm/MC/MCObjectStreamer.h"
#include "llvm/MC/MCObjectWriter.h"
#include "llvm/MC/MCParser/AsmLexer.h"
#include "llvm/MC/MCParser/MCAsmParser.h"
#include "llvm/MC/MCParser/MCTargetAsmParser.h"
#include "llvm/MC/MCRegisterInfo.h"
#include "llvm/MC/MCStreamer.h"
#include "llvm/MC/MCSubtargetInfo.h"
#include "llvm/MC/TargetRegistry.h"
#include "llvm/Support/MemoryBuffer.h"
#include "llvm/Support/SourceMgr.h"
#include "llvm/Support/TargetSelect.h"
#include "llvm/TargetParser/Triple.h"

#include <cstdint>
#include <cstring>
#include <memory>
#include <string>

using namespace llvm;

extern "C" {

// arch: 0 = AArch64, 1 = ARM, 2 = Thumb, 3 = x86_64.
// Returns byte count written to out, or -1 on error (message in err).
__attribute__((visibility("default"))) int locus_assemble(int arch, const char *text, uint64_t address,
                   uint8_t *out, int out_cap, char *err, int err_cap) {
  static bool initialized = false;
  if (!initialized) {
    LLVMInitializeAArch64TargetInfo();
    LLVMInitializeAArch64TargetMC();
    LLVMInitializeAArch64AsmParser();
    LLVMInitializeARMTargetInfo();
    LLVMInitializeARMTargetMC();
    LLVMInitializeARMAsmParser();
    LLVMInitializeX86TargetInfo();
    LLVMInitializeX86TargetMC();
    LLVMInitializeX86AsmParser();
    initialized = true;
  }

  const char *tripleStr = nullptr;
  const char *cpu = "";
  const char *features = "";
  switch (arch) {
  case 0: tripleStr = "aarch64-linux-android"; cpu = "generic"; break;
  case 1: tripleStr = "armv7a-linux-androideabi"; cpu = "generic"; break;
  case 2: tripleStr = "thumbv7a-linux-androideabi"; cpu = "generic"; break;
  case 3: tripleStr = "x86_64-linux-android"; cpu = "x86-64"; break;
  default:
    if (err && err_cap > 0) std::snprintf(err, err_cap, "unknown arch %d", arch);
    return -1;
  }
  (void)address; // Snippets are position-relative; absolute fixups resolve to 0-based.

  Triple triple(tripleStr);
  std::string lookupErr;
  const Target *target = TargetRegistry::lookupTarget(triple, lookupErr);
  if (!target) {
    if (err && err_cap > 0) std::snprintf(err, err_cap, "%s", lookupErr.c_str());
    return -1;
  }

  std::unique_ptr<MCRegisterInfo> mri(target->createMCRegInfo(tripleStr));
  MCTargetOptions options;
  std::unique_ptr<MCAsmInfo> mai(target->createMCAsmInfo(*mri, tripleStr, options));
  std::unique_ptr<MCSubtargetInfo> sti(
      target->createMCSubtargetInfo(tripleStr, cpu, features));
  std::unique_ptr<MCInstrInfo> mii(target->createMCInstrInfo());

  SourceMgr srcMgr;
  std::string source = arch == 3 ? std::string(".intel_syntax noprefix\n") + text : std::string(text);
  auto buffer = MemoryBuffer::getMemBuffer(source, "snippet");
  srcMgr.AddNewSourceBuffer(std::move(buffer), SMLoc());

  MCContext ctx(triple, mai.get(), mri.get(), sti.get(), &srcMgr);
  std::unique_ptr<MCObjectFileInfo> mofi(target->createMCObjectFileInfo(ctx, false));
  ctx.setObjectFileInfo(mofi.get());

  SmallVector<char, 4096> objectBytes;
  raw_svector_ostream objectStream(objectBytes);
  std::unique_ptr<MCCodeEmitter> emitter(target->createMCCodeEmitter(*mii, ctx));
  std::unique_ptr<MCAsmBackend> backend(
      target->createMCAsmBackend(*sti, *mri, options));
  auto buffered = std::make_unique<buffer_ostream>(objectStream);
  auto writer = backend->createObjectWriter(*buffered);
  std::unique_ptr<MCStreamer> streamer(target->createMCObjectStreamer(
      triple, ctx, std::move(backend), std::move(writer),
      std::move(emitter), *sti));

  std::unique_ptr<MCAsmParser> parser(
      createMCAsmParser(srcMgr, ctx, *streamer, *mai));
  std::unique_ptr<MCTargetAsmParser> targetParser(
      target->createMCAsmParser(*sti, *parser, *mii, options));
  if (!targetParser) {
    if (err && err_cap > 0) std::snprintf(err, err_cap, "no asm parser");
    return -1;
  }
  parser->setTargetParser(*targetParser);

  std::string diagText;
  srcMgr.setDiagHandler(
      [](const SMDiagnostic &diag, void *ctxPtr) {
        auto *acc = static_cast<std::string *>(ctxPtr);
        *acc += diag.getMessage().str();
        *acc += '\n';
      },
      &diagText);

  streamer->initSections(false, *sti);
  bool failed = parser->Run(true);
  if (failed) {
    if (err && err_cap > 0)
      std::snprintf(err, err_cap, "%s", diagText.c_str());
    return -1;
  }
  streamer.reset();
  buffered.reset();

  // Minimal ELF section scan for .text: avoids linking LLVMObject (and IR).
  const uint8_t *elf = reinterpret_cast<const uint8_t *>(objectBytes.data());
  size_t elfSize = objectBytes.size();
  auto fail = [&](const char *msg) {
    if (err && err_cap > 0) std::snprintf(err, err_cap, "%s", msg);
    return -1;
  };
  if (elfSize < 64 || elf[0] != 0x7f || elf[1] != 'E' || elf[2] != 'L' ||
      elf[3] != 'F')
    return fail("assembler did not produce an ELF object");
  bool is64 = elf[4] == 2;
  bool little = elf[5] == 1;
  auto u16 = [&](size_t off) -> uint64_t {
    return little ? (elf[off] | (elf[off + 1] << 8))
                  : ((elf[off] << 8) | elf[off + 1]);
  };
  auto u32 = [&](size_t off) -> uint64_t {
    uint64_t v = 0;
    for (int i = 0; i < 4; i++)
      v |= uint64_t(elf[off + (little ? i : 3 - i)]) << (8 * i);
    return v;
  };
  auto u64 = [&](size_t off) -> uint64_t {
    uint64_t v = 0;
    for (int i = 0; i < 8; i++)
      v |= uint64_t(elf[off + (little ? i : 7 - i)]) << (8 * i);
    return v;
  };
  uint64_t shoff = is64 ? u64(0x28) : u32(0x20);
  uint64_t shentsize = u16(is64 ? 0x3a : 0x2e);
  uint64_t shnum = u16(is64 ? 0x3c : 0x30);
  uint64_t shstrndx = u16(is64 ? 0x3e : 0x32);
  if (shoff == 0 || shentsize == 0 || shnum == 0)
    return fail("ELF object has no sections");
  auto sectionField = [&](uint64_t index, int field) -> uint64_t {
    // field: 0 name, 1 type, 2 offset, 3 size
    size_t base = static_cast<size_t>(shoff + index * shentsize);
    if (is64) {
      switch (field) {
      case 0: return u32(base);
      case 1: return u32(base + 4);
      case 2: return u64(base + 24);
      default: return u64(base + 32);
      }
    }
    switch (field) {
    case 0: return u32(base);
    case 1: return u32(base + 4);
    case 2: return u32(base + 16);
    default: return u32(base + 20);
    }
  };
  uint64_t strOff = sectionField(shstrndx, 2);
  for (uint64_t i = 0; i < shnum; i++) {
    if (sectionField(i, 1) != 1) // SHT_PROGBITS
      continue;
    const char *name =
        reinterpret_cast<const char *>(elf + strOff + sectionField(i, 0));
    if (std::strcmp(name, ".text") != 0)
      continue;
    uint64_t off = sectionField(i, 2);
    uint64_t size = sectionField(i, 3);
    if (off + size > elfSize)
      return fail("text section out of bounds");
    if (static_cast<int>(size) > out_cap)
      return fail("output exceeds cap");
    std::memcpy(out, elf + off, static_cast<size_t>(size));
    return static_cast<int>(size);
  }
  if (err && err_cap > 0) std::snprintf(err, err_cap, "no text section");
  return -1;
}

} // extern "C"
