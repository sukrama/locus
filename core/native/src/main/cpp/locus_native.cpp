// JNI bridge to Capstone (disassembly) and Keystone (assembly) for the APK tools
// (docs/design/apk-tools.md, phase 4). The Kotlin side is
// dev.locus.core.nativeengine.JniNativeEngine; arch/mode integers are the NativeArch/NativeMode
// ordinals: arch 0=ARM64, 1=ARM32, 2=x86_64; mode 0=default, 1=ARM, 2=Thumb.
//
// Disassembly returns one string per instruction, tab-separated:
// address, size, mnemonic, operands, bytes as hex. Assembly returns the machine code, or
// throws IllegalArgumentException with Keystone's own error text.

#include <jni.h>

#include <cstdint>
#include <cstdio>
#include <cstring>
#include <string>
#include <vector>

#include "capstone/capstone.h"
#include "keystone/keystone.h"

namespace {

bool capstoneArch(int arch, int mode, cs_arch* outArch, cs_mode* outMode) {
    switch (arch) {
        case 0: *outArch = CS_ARCH_ARM64; *outMode = CS_MODE_LITTLE_ENDIAN; return true;
        case 1:
            *outArch = CS_ARCH_ARM;
            *outMode = mode == 2 ? CS_MODE_THUMB : CS_MODE_ARM;
            return true;
        case 2: *outArch = CS_ARCH_X86; *outMode = CS_MODE_64; return true;
        default: return false;
    }
}

bool keystoneArch(int arch, int mode, ks_arch* outArch, int* outMode) {
    switch (arch) {
        case 0: *outArch = KS_ARCH_ARM64; *outMode = KS_MODE_LITTLE_ENDIAN; return true;
        case 1:
            *outArch = KS_ARCH_ARM;
            *outMode = mode == 2 ? KS_MODE_THUMB : KS_MODE_ARM;
            return true;
        case 2: *outArch = KS_ARCH_X86; *outMode = KS_MODE_64; return true;
        default: return false;
    }
}

void throwIllegalArgument(JNIEnv* env, const std::string& message) {
    jclass cls = env->FindClass("java/lang/IllegalArgumentException");
    if (cls != nullptr) env->ThrowNew(cls, message.c_str());
}

std::string hexBytes(const uint8_t* bytes, size_t size) {
    static const char* digits = "0123456789abcdef";
    std::string out;
    out.reserve(size * 2);
    for (size_t i = 0; i < size; i++) {
        out += digits[bytes[i] >> 4];
        out += digits[bytes[i] & 0xf];
    }
    return out;
}

}  // namespace

extern "C" JNIEXPORT jobjectArray JNICALL
Java_dev_locus_core_nativeengine_JniNativeEngine_nativeDisassemble(
        JNIEnv* env, jobject /*thiz*/, jint arch, jint mode, jbyteArray code,
        jlong address, jint count) {
    cs_arch csArch;
    cs_mode csMode;
    if (!capstoneArch(arch, mode, &csArch, &csMode)) {
        throwIllegalArgument(env, "unsupported architecture " + std::to_string(arch));
        return nullptr;
    }
    if (code == nullptr || count <= 0) {
        throwIllegalArgument(env, "no code to disassemble");
        return nullptr;
    }
    jsize codeSize = env->GetArrayLength(code);
    std::vector<uint8_t> bytes(static_cast<size_t>(codeSize));
    env->GetByteArrayRegion(code, 0, codeSize, reinterpret_cast<jbyte*>(bytes.data()));

    csh handle;
    cs_err err = cs_open(csArch, csMode, &handle);
    if (err != CS_ERR_OK) {
        throwIllegalArgument(env, std::string("Capstone could not open: ") + cs_strerror(err));
        return nullptr;
    }
    cs_insn* insns = nullptr;
    size_t decoded = cs_disasm(handle, bytes.data(), bytes.size(),
                               static_cast<uint64_t>(address),
                               static_cast<size_t>(count), &insns);
    if (decoded == 0) {
        cs_err decodeErr = cs_errno(handle);
        cs_close(&handle);
        throwIllegalArgument(env, std::string("Capstone decoded nothing: ") + cs_strerror(decodeErr));
        return nullptr;
    }
    jclass stringClass = env->FindClass("java/lang/String");
    jobjectArray result = env->NewObjectArray(static_cast<jsize>(decoded), stringClass, nullptr);
    for (size_t i = 0; i < decoded; i++) {
        char head[64];
        std::snprintf(head, sizeof(head), "%llu\t%u\t",
                      static_cast<unsigned long long>(insns[i].address),
                      static_cast<unsigned>(insns[i].size));
        std::string line = std::string(head) + insns[i].mnemonic + "\t" + insns[i].op_str +
                           "\t" + hexBytes(insns[i].bytes, insns[i].size);
        env->SetObjectArrayElement(result, static_cast<jsize>(i), env->NewStringUTF(line.c_str()));
    }
    cs_free(insns, decoded);
    cs_close(&handle);
    return result;
}

extern "C" JNIEXPORT jbyteArray JNICALL
Java_dev_locus_core_nativeengine_JniNativeEngine_nativeAssemble(
        JNIEnv* env, jobject /*thiz*/, jint arch, jint mode, jstring assembly, jlong address) {
    ks_arch ksArch;
    int ksMode;
    if (!keystoneArch(arch, mode, &ksArch, &ksMode)) {
        throwIllegalArgument(env, "unsupported architecture " + std::to_string(arch));
        return nullptr;
    }
    if (assembly == nullptr) {
        throwIllegalArgument(env, "no assembly given");
        return nullptr;
    }
    const char* text = env->GetStringUTFChars(assembly, nullptr);
    ks_engine* ks = nullptr;
    ks_err err = ks_open(ksArch, ksMode, &ks);
    if (err != KS_ERR_OK) {
        env->ReleaseStringUTFChars(assembly, text);
        throwIllegalArgument(env, std::string("Keystone could not open: ") + ks_strerror(err));
        return nullptr;
    }
    if (arch == 2) {
        // Intel syntax, as patch snippets are usually written; Keystone defaults to it too,
        // but saying so keeps the result independent of that default.
        ks_option(ks, KS_OPT_SYNTAX, KS_OPT_SYNTAX_INTEL);
    }
    unsigned char* encoding = nullptr;
    size_t encodingSize = 0;
    size_t statements = 0;
    int ok = ks_asm(ks, text, static_cast<uint64_t>(address), &encoding, &encodingSize, &statements);
    env->ReleaseStringUTFChars(assembly, text);
    if (ok != 0) {
        ks_err asmErr = ks_errno(ks);
        ks_close(ks);
        throwIllegalArgument(env, std::string(ks_strerror(asmErr)) + " (after " +
                                      std::to_string(statements) + " statement(s))");
        return nullptr;
    }
    jbyteArray result = env->NewByteArray(static_cast<jsize>(encodingSize));
    env->SetByteArrayRegion(result, 0, static_cast<jsize>(encodingSize),
                            reinterpret_cast<const jbyte*>(encoding));
    ks_free(encoding);
    ks_close(ks);
    return result;
}
