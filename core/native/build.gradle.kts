plugins {
    alias(libs.plugins.locus.android.library)
}

// The native engine behind the APK tools' disassembly and assembly (docs/design/apk-tools.md,
// phase 4): Capstone (BSD-3-Clause) disassembles, Keystone (GPL-2.0-only, accepted by the
// maintainer for this fork) assembles, both through one JNI library, liblocusnative.so. Their
// sources are not vendored: tools/fetch-native-sources.sh downloads the pinned tarballs, checks
// their sha256 and unpacks them into .native-src/ (gitignored), which CMake builds from. Run
// that script once before building; CI does, with the unpacked trees cached.
android {
    namespace = "dev.locus.core.nativeengine"
    // Same NDK as core:terminal and CI: native output depends on it. Defined once, in
    // gradle/libs.versions.toml, which the workflows read too.
    ndkVersion = libs.versions.ndk.get()

    defaultConfig {
        consumerProguardFiles("consumer-rules.pro")
        ndk {
            // The ABIs Locus ships (abiDigits in app/build.gradle.kts). These are the host ABIs
            // the engine runs on; it analyses ARM64, ARM32 and x86_64 code regardless.
            abiFilters += listOf("arm64-v8a", "x86_64")
        }
        externalNativeBuild {
            cmake {
                arguments += "-DLOCUS_NATIVE_SRC=${rootDir}/core/native/.native-src"
                cppFlags += listOf("-std=c++17", "-Os", "-ffile-prefix-map=${rootDir.absolutePath}=.")
                cFlags += listOf("-Os", "-ffile-prefix-map=${rootDir.absolutePath}=.")
            }
        }
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
        }
    }
}

dependencies {
    api(projects.core.agent)
}

// Capstone/Keystone sources are fetched pinned (sha256-verified), never vendored:
// tools/fetch-native-sources.sh unpacks them into .native-src/ for the CMake build.
// Running it from Gradle keeps every workflow and local build working without a
// separate fetch step; it is a no-op once the pinned trees are in place.
val fetchNativeSources = tasks.register<Exec>("fetchNativeSources") {
    description = "Downloads the pinned Capstone and Keystone sources for liblocusnative.so."
    workingDir = rootDir
    commandLine("bash", "tools/fetch-native-sources.sh")
    // Declared outputs instead of an onlyIf closure: the build runs with the
    // configuration cache, which cannot serialize script-object references.
    inputs.file(rootDir.resolve("tools/fetch-native-sources.sh"))
    outputs.files(
        layout.projectDirectory.file(".native-src/capstone/.locus-pinned"),
        layout.projectDirectory.file(".native-src/keystone/.locus-pinned"),
    )
}
tasks.named("preBuild") { dependsOn(fetchNativeSources) }
