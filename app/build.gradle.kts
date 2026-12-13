import com.android.build.api.artifact.SingleArtifact
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import com.android.build.api.variant.FilterConfiguration

plugins {
    alias(libs.plugins.locus.android.application)
    alias(libs.plugins.locus.android.compose)
    alias(libs.plugins.locus.hilt)
    alias(libs.plugins.kotlin.serialization)
}

// The ABIs Locus ships, each with the digit its version code ends in (see androidComponents below).
// Only 64-bit: proot and LiteRT-LM ship arm64-v8a and x86_64 libraries only, so Locus can't run on a
// 32-bit device. Digits 1 and 2 are kept for armeabi-v7a and x86 should they ever ship.
val abiDigits = mapOf("arm64-v8a" to 3, "x86_64" to 4)

// `-Plocus.store=play`: the Google Play build (docs/research/google-play.md §6, §9). An app bundle
// (`:app:bundleRelease`) instead of per-ABI APKs, no self-update (Play's Device and Network Abuse policy),
// and no REQUEST_INSTALL_PACKAGES (src/play/AndroidManifest.xml), which Play allows only for the uses it lists.
val store = providers.gradleProperty("locus.store").orNull?.trim()?.lowercase() ?: "github"
require(store == "github" || store == "play") { "locus.store must be github or play, was $store" }
val playStore = store == "play"

android {
    namespace = "dev.locus"

    defaultConfig {
        applicationId = "dev.locus"
        // The canonical version, read from source by every build (F-Droid's included). Bump both
        // before tagging; the release workflow fails if the tag isn't v<versionName>. See docs/RELEASING.md.
        // This is the base code: each APK gets versionCode * 10 + its ABI's digit (abiDigits above).
        versionCode = 10
        versionName = "0.3.0"
        // The scheme the browser sign-in page returns to (LoopbackRedirect.returnUri); debug has its own.
        manifestPlaceholders["returnScheme"] = "locus"
        // res/xml/shortcuts.xml names the app's own package, which debug builds change (docs/design/android-bridge.md).
        resValue("string", "locus_application_id", "dev.locus")
        // The opt-in GitHub update check (docs/design/updates.md). On by default for GitHub release
        // builds; a build for a store that updates Locus itself passes `-Plocus.updateCheck=false`,
        // which removes the toggle, the daily check and the installer path.
        val updateCheck = if (playStore) "false" else providers.gradleProperty("locus.updateCheck").orNull?.trim()?.lowercase() ?: "true"
        require(updateCheck == "true" || updateCheck == "false") { "locus.updateCheck must be true or false, was $updateCheck" }
        buildConfigField("boolean", "UPDATE_CHECK_ENABLED", updateCheck)

        // Instrumentation tests (docs/TESTING.md): a Hilt test application that starts as LocusApplication
        // does, with a scripted model provider. They run against the debug app (dev.locus.debug), never
        // the release one.
        // A bundle has no ABI splits: Play cuts it per device. Only the 64-bit ABIs the APKs ship go in.
        if (playStore) ndk { abiFilters += abiDigits.keys }
        testInstrumentationRunner = "dev.locus.testing.LocusTestRunner"
    }

    buildFeatures {
        resValues = true
        buildConfig = true
    }

    // Per-app language (docs/design/localization.md). AGP writes the LocaleConfig Android 13+ shows in
    // App info → Language from the res/values-* folders; res/resources.properties names the default
    // folder's language. localeFilters keeps it, and the APK, to Locus's own languages: libraries ship
    // many more, and Android would offer a language Locus's own screens don't speak.
    androidResources {
        generateLocaleConfig = true
        localeFilters += listOf("en", "es", "pt", "b+zh+Hans")
    }

    testOptions {
        // JVM tests (src/test, Robolectric) read the merged manifest and resources: which component an
        // intent reaches, the static shortcuts (docs/TESTING.md).
        unitTests.isIncludeAndroidResources = true
        // Each test in its own process (https://developer.android.com/training/testing/instrumented-tests/androidx-test-libraries/runner#use-android).
        // Hilt builds a new graph per test, and two DataStores on one file in one process throw; the
        // process-death and restore tests also need a real new process between their two phases. No
        // clearPackageData: those phases keep their files, and every test wipes Locus's data itself.
        execution = "ANDROIDX_TEST_ORCHESTRATOR"
        animationsDisabled = true
    }

    // One APK per ABI (https://developer.android.com/build/configure-apk-splits), only for abiDigits'
    // ABIs. Leaving out armeabi-v7a and x86 also drops the 32-bit SQLite, DataStore and graphics
    // libraries that dependencies bring. No universal APK; docs/RELEASING.md says why.
    // `-Plocus.abi=arm64-v8a` builds just that ABI's APK (F-Droid's recipe builds one per build entry).
    splits {
        abi {
            isEnable = !playStore
            reset()
            val abis = providers.gradleProperty("locus.abi").orNull?.split(',')?.map(String::trim) ?: abiDigits.keys
            require(abiDigits.keys.containsAll(abis)) { "locus.abi must be among ${abiDigits.keys}, was $abis" }
            include(*abis.toTypedArray())
            isUniversalApk = false
        }
    }

    // The dependency-info block is a Google-signed blob only Google Play can read; F-Droid's
    // scanner flags it and it gets in the way of reproducible builds.
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    // Signing a release build, in order:
    // - `-Plocus.unsigned=true`: no signature (app-<abi>-release-unsigned.apk). The release workflow's
    //   build job uses this; a separate job signs with apksigner, so the build never sees the key
    //   (docs/RELEASING.md). F-Droid's recipe uses it too, then copies the published APK's signature
    //   onto the unsigned build (docs/FDROID.md).
    // - LOCUS_KEYSTORE_FILE (+ LOCUS_KEYSTORE_PASSWORD, LOCUS_KEY_ALIAS) set: signed with that key, for
    //   a maintainer building a signed release locally.
    // - Otherwise: the local debug key, so anyone's `assembleRelease` gives an installable APK.
    // Debug builds never use the release key: a debuggable APK with the release signature would
    // install over Locus and let anyone with adb read its data.
    val unsignedRelease = providers.gradleProperty("locus.unsigned").orNull?.trim()?.lowercase() == "true"
    val ciKeystore = System.getenv("LOCUS_KEYSTORE_FILE")?.let(::file)?.takeIf { it.isFile && !unsignedRelease }
    if (ciKeystore != null) {
        signingConfigs.create("locus") {
            storeFile = ciKeystore
            storePassword = System.getenv("LOCUS_KEYSTORE_PASSWORD")
            keyAlias = System.getenv("LOCUS_KEY_ALIAS")
            keyPassword = System.getenv("LOCUS_KEYSTORE_PASSWORD")
        }
    }

    buildTypes {
        debug {
            // A separate app, "Locus Debug" (src/debug/res), that never installs over the real one or
            // shares its data. Provider authorities use ${applicationId}, so they follow the suffix.
            applicationIdSuffix = ".debug"
            manifestPlaceholders["returnScheme"] = "locus-debug"
            resValue("string", "locus_application_id", "dev.locus.debug")
            // en-XA (long, accented) and ar-XB (right to left) in the phone's language list, to find text
            // that isn't a resource yet or doesn't fit (docs/design/localization.md).
            isPseudoLocalesEnabled = true
        }
        release {
            if (playStore) sourceSets.getByName("release").manifest.srcFile("src/play/AndroidManifest.xml")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // See "Signing a release build" above.
            signingConfig = when {
                unsignedRelease -> null
                ciKeystore != null -> signingConfigs.getByName("locus")
                else -> signingConfigs.named("debug").get()
            }
        }
    }

    packaging {
        resources {
            excludes.add("/META-INF/{AL2.0,LGPL2.1}")
            // Jakarta Mail, Jakarta Activation and jakarta.inject all ship these; Angus Mail's Android notes say pick one.
            pickFirsts.add("META-INF/LICENSE.md")
            pickFirsts.add("META-INF/NOTICE.md")
        }
        // The Linux runtime ships executables named lib*.so; they must be extracted to the native
        // library directory at install time, the only place Android lets an app run files from.
        jniLibs {
            useLegacyPackaging = true
        }
    }
}

// The JVM tests (src/test) run Robolectric at SDK 36, which reaches into FileDescriptor internals on
// JDK 17+ (the same flags AndroidScreenshotsConventionPlugin gives the screenshot modules).
tasks.withType<Test>().configureEach {
    jvmArgs("--add-exports=java.base/jdk.internal.access=ALL-UNNAMED", "--add-opens=java.base/java.io=ALL-UNNAMED")
}

// Per-ABI version codes: versionCode * 10 + the ABI's digit, so 0.1.4 (base 5) ships 53 (arm64-v8a)
// and 54 (x86_64). The version decides first, so a newer release always outranks an older one whatever
// the ABI; within a release, x86_64 outranks arm64-v8a, so a store picks the native APK on x86_64
// devices that can also translate ARM. F-Droid's recipe mirrors this with VercodeOperation
// `10 * %c + 3` and `10 * %c + 4` (docs/FDROID.md); the release workflow names the APKs by ABI.
androidComponents {
    onVariants { variant ->
        val base = checkNotNull(android.defaultConfig.versionCode)
        variant.outputs.forEach { output ->
            val abi = output.filters.find { it.filterType == FilterConfiguration.FilterType.ABI }?.identifier
            // The Play bundle has one output for every ABI: digit 0, below each release's APK codes
            // and above every older release's, so versions still decide.
            if (playStore) {
                output.versionCode.set(base * 10)
                return@forEach
            }
            val digit = checkNotNull(abiDigits[abi]) { "No version code digit for ABI $abi" }
            output.versionCode.set(base * 10 + digit)
        }
        // A minified build must keep the classes Locus finds by name at run time (r8-kept-names.txt);
        // R8 renaming or removing one only fails on a phone (SSH broke this way), so it fails the build here.
        if (variant.isMinifyEnabled) {
            val cap = variant.name.replaceFirstChar(Char::uppercase)
            val verify = tasks.register<VerifyR8KeptNames>("verify${cap}R8KeptNames") {
                mapping.set(variant.artifacts.get(SingleArtifact.OBFUSCATION_MAPPING_FILE))
                names.set(layout.projectDirectory.file("r8-kept-names.txt"))
                report.set(layout.buildDirectory.file("reports/r8/${variant.name}-kept-names.txt"))
            }
            tasks.matching { it.name == "assemble$cap" || it.name == "bundle$cap" }.configureEach { dependsOn(verify) }
        }
    }
}

/**
 * Fails when a class listed in [names] doesn't keep its own name in R8's [mapping] (`name -> name:`),
 * whether R8 renamed, repackaged or removed it.
 */
abstract class VerifyR8KeptNames : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val mapping: RegularFileProperty

    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val names: RegularFileProperty

    @get:OutputFile
    abstract val report: RegularFileProperty

    @TaskAction
    fun verify() {
        val wanted = names.get().asFile.readLines().map(String::trim).filter { it.isNotEmpty() && !it.startsWith("#") }
        val kept = HashSet<String>()
        mapping.get().asFile.forEachLine { line ->
            if (line.isEmpty() || line[0] == ' ' || line[0] == '#' || !line.endsWith(":")) return@forEachLine
            val from = line.substringBefore(" -> ", "")
            if (from.isNotEmpty() && line.substringAfter(" -> ").removeSuffix(":") == from) kept += from
        }
        val missing = wanted.filterNot { it in kept }
        if (missing.isNotEmpty()) {
            throw GradleException(
                "R8 renamed or removed classes that are looked up by name at run time:\n" +
                    missing.joinToString("\n") { "  $it" } +
                    "\nAdd keep rules for them (see the comments in app/r8-kept-names.txt).",
            )
        }
        report.get().asFile.writeText(wanted.joinToString("\n", postfix = "\n") { "kept $it" })
    }
}

dependencies {
    constraints {
        // Guava comes in through androidx.javascriptengine (32.0.1-android); 33.7.2 fixes
        // GHSA-xxph-c9ww-hj94 (CVE-2026-102554, unbounded allocation when deserializing CompactHashMap).
        // Locus never deserializes Java objects, but the APK shouldn't ship a flagged version.
        implementation(libs.guava)
    }
    implementation(projects.core.data)
    implementation(projects.core.designsystem)
    // The lock screen and the system prompt (docs/design/app-lock.md).
    implementation(projects.core.ui)
    implementation(projects.feature.chat)
    implementation(projects.feature.settings)
    implementation(projects.feature.workspace)
    // MainActivity stops the terminal sessions when the app is closed.
    implementation(projects.core.terminal)
    implementation(projects.feature.activity)
    implementation(projects.feature.browser)
    implementation(projects.feature.library)
    implementation(projects.feature.tasks)
    implementation(projects.feature.onboarding)
    implementation(projects.feature.analytics)

    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtimeCompose)
    implementation(libs.androidx.lifecycle.viewModel.navigation3)
    implementation(libs.androidx.navigation3.runtime)
    implementation(libs.androidx.navigation3.ui)
    implementation(libs.androidx.hilt.lifecycle.viewModelCompose)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.androidx.hilt.work)
    implementation(libs.androidx.work.runtime)
    // The home-screen widget (docs/design/android-bridge.md).
    implementation(libs.androidx.glance.appwidget)
    implementation(libs.androidx.glance.material3)

    // JVM tests (Robolectric): navigation, DI wiring and the ways in (share, automation, the tile).
    // Run with the rest by ./gradlew unitTests (docs/TESTING.md).
    testImplementation(projects.core.testing)
    testImplementation(libs.junit)
    testImplementation(libs.kotlin.test)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.hilt.android.testing)
    kspTest(libs.hilt.compiler)

    // Instrumentation tests: ./gradlew :app:connectedDebugAndroidTest (docs/TESTING.md).
    androidTestImplementation(projects.core.testing)
    // DropdownsTest drives core/browser's page helper and browser_select flow in a real WebView.
    androidTestImplementation(projects.core.browser)
    androidTestImplementation(libs.kotlin.test)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.rules)
    androidTestImplementation(libs.androidx.test.core)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.espresso.core)
    androidTestImplementation(libs.androidx.test.uiautomator)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.work.testing)
    androidTestImplementation(libs.hilt.android.testing)
    androidTestImplementation(libs.ktor.client.okhttp)
    androidTestImplementation(libs.kotlinx.coroutines.android)
    androidTestImplementation(libs.androidx.lifecycle.process)
    kspAndroidTest(libs.hilt.compiler)
    androidTestUtil(libs.androidx.test.orchestrator)
    androidTestUtil(libs.androidx.test.services)
}

// ARSCLib bundles desktop stubs of framework classes (android.util.AttributeSet,
// android.content.res.XmlResourceParser, org.xmlpull.v1.*). In the APK they collide with the real
// framework classes and Compose vector loading crashes at startup, so strip them from every jar.
abstract class StripFrameworkStubs : TransformAction<TransformParameters.None> {
    @get:InputArtifact
    abstract val inputArtifact: Provider<FileSystemLocation>

    override fun transform(outputs: TransformOutputs) {
        val input = inputArtifact.get().asFile
        val output = outputs.file(input.nameWithoutExtension + "-" + input.absolutePath.hashCode().toUInt().toString(16) + ".jar")
        ZipInputStream(input.inputStream().buffered()).use { zip ->
            ZipOutputStream(output.outputStream().buffered()).use { out ->
                var entry = zip.nextEntry
                while (entry != null) {
                    if (!entry.name.startsWith("android/") && !entry.name.startsWith("org/xmlpull/")) {
                        out.putNextEntry(ZipEntry(entry.name))
                        zip.copyTo(out)
                        out.closeEntry()
                    }
                    entry = zip.nextEntry
                }
            }
        }
    }
}

val frameworkStubsStripped = Attribute.of("locus.frameworkStubsStripped", Boolean::class.javaObjectType)

dependencies {
    attributesSchema {
        attribute(frameworkStubsStripped)
    }
    artifactTypes.getByName("jar") {
        attributes.attribute(frameworkStubsStripped, false)
    }
    registerTransform(StripFrameworkStubs::class) {
        from.attribute(ArtifactTypeDefinition.ARTIFACT_TYPE_ATTRIBUTE, "jar")
            .attribute(frameworkStubsStripped, false)
        to.attribute(ArtifactTypeDefinition.ARTIFACT_TYPE_ATTRIBUTE, "jar")
            .attribute(frameworkStubsStripped, true)
    }
}

// Only the app's own classpaths: transforming android.jar itself would strip the platform.
configurations.configureEach {
    if (name.endsWith("RuntimeClasspath") || name.endsWith("CompileClasspath")) {
        attributes.attribute(frameworkStubsStripped, true)
    }
}
