import com.android.build.gradle.api.ApplicationVariant
import com.android.build.gradle.api.BaseVariantOutput
import com.android.build.gradle.internal.api.BaseVariantOutputImpl
import org.gradle.api.Action
import com.example.build.VersionInfo
import com.example.build.Versioning
import java.util.Properties

val versionInfo = rootProject.extra["appVersionInfo"] as VersionInfo
val keystoreProperties = Properties().apply {
    val keystorePropertiesFile = rootProject.file("keystore.properties")
    if (keystorePropertiesFile.exists()) {
        keystorePropertiesFile.inputStream().use(::load)
    }
}

fun parseBooleanProperty(value: String?): Boolean = value?.equals("true", ignoreCase = true) == true

fun stringPropertyOrEnv(name: String, defaultValue: String = ""): String {
    return (project.findProperty(name) as? String)
        ?: (keystoreProperties.getProperty(name) as? String)
        ?: System.getenv(name)
        ?: defaultValue
}

fun escapeBuildConfigString(value: String): String {
    return value
        .replace("\\", "\\\\")
        .replace("\"", "\\\"")
}

val includeGitHash = parseBooleanProperty(project.findProperty("includeGitHash") as? String)
    || parseBooleanProperty(System.getenv("INCLUDE_GIT_HASH"))
val galleryAutoSave = project.findProperty("galleryAutoSave") == "true"
val candidateSingleAutoSaveEnabled = !galleryAutoSave && parseBooleanProperty(
    project.findProperty("candidateSingleAutoSaveEnabled") as? String
)
val candidateMultiAutoSaveEnabled = !galleryAutoSave && parseBooleanProperty(
    project.findProperty("candidateMultiAutoSaveEnabled") as? String
)
val gitHash = if (includeGitHash) Versioning.currentGitHash(project) else null
val resolvedVersionName = versionInfo.formatted(versionInfo.metadata, gitHash)
val sanitizedVersionName = Versioning.sanitizeForFilename(resolvedVersionName)
val websiteUrl = stringPropertyOrEnv(
    "WEBSITE_URL",
    "https://chetank2.github.io/coupontracker/"
)
val privacyPolicyUrl = stringPropertyOrEnv(
    "PRIVACY_POLICY_URL",
    "https://chetank2.github.io/coupontracker/privacy.html"
)
val nativeCmakeArguments = stringPropertyOrEnv("android.externalNativeBuild.cmake.arguments")
val resolvedNativeCmakeArguments = nativeCmakeArguments
    .split(';')
    .map { it.trim() }
    .filter { it.isNotEmpty() }
val llmBackend = when {
    nativeCmakeArguments.contains("-DUSE_LLAMACPP_RUNTIME=ON") -> "llama.cpp"
    nativeCmakeArguments.contains("-DUSE_MLC_RUNTIME=ON") -> "MLC"
    else -> "MLC"
}

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("kotlin-kapt")
    id("kotlin-parcelize")
    id("androidx.navigation.safeargs.kotlin")
    id("com.google.dagger.hilt.android")
}

android {
    ndkVersion = "27.0.12077973"
    namespace = "com.example.coupontracker"
    compileSdk = 36

    val supportedAbis = if (llmBackend == "llama.cpp") {
        listOf("arm64-v8a")
    } else {
        listOf("arm64-v8a", "armeabi-v7a", "x86_64")
    }

    defaultConfig {
        applicationId = "com.example.coupontracker"
        minSdk = 24
        targetSdk = 36
        versionCode = versionInfo.versionCode()
        versionName = resolvedVersionName
        buildConfigField("String", "APP_VERSION", "\"$resolvedVersionName\"")
        buildConfigField("String", "WEBSITE_URL", "\"${escapeBuildConfigString(websiteUrl)}\"")
        buildConfigField("String", "PRIVACY_POLICY_URL", "\"${escapeBuildConfigString(privacyPolicyUrl)}\"")
        buildConfigField("String", "LLM_BACKEND", "\"${escapeBuildConfigString(llmBackend)}\"")
        buildConfigField(
            "boolean",
            "CANDIDATE_SINGLE_AUTO_SAVE_ENABLED",
            candidateSingleAutoSaveEnabled.toString()
        )
        buildConfigField(
            "boolean",
            "CANDIDATE_MULTI_AUTO_SAVE_ENABLED",
            candidateMultiAutoSaveEnabled.toString()
        )
        buildConfigField("boolean", "ALLOW_PLAINTEXT_SECURE_PREFERENCES", "false")

        testInstrumentationRunner = "com.example.coupontracker.HiltTestRunner"

        // Native library configuration
        ndk {
            abiFilters.clear()
            abiFilters += supportedAbis
        }

        // Only explicit legacy GGUF builds use the ARM64-only llama.cpp binaries.
        externalNativeBuild {
            cmake {
                cppFlags += listOf("-std=c++17", "-frtti", "-fexceptions")
                arguments += listOf("-DANDROID_STL=c++_shared", "-DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON")
                if (llmBackend == "MLC") arguments += "-DUSE_MLC_RUNTIME=ON"
                arguments += resolvedNativeCmakeArguments
            }
        }

        // Room schema export location
        javaCompileOptions {
            annotationProcessorOptions {
                arguments += mapOf(
                    "room.schemaLocation" to "$projectDir/schemas",
                    "room.incremental" to "true"
                )
            }
        }

        // Enable split APKs for different languages and densities
        bundle {
            language {
                enableSplit = true
            }
            density {
                enableSplit = true
            }
            abi {
                enableSplit = true
            }
        }
    }

    signingConfigs {
        getByName("debug") {
            // Using the debug keystore for release builds during testing
            storeFile = file("${System.getProperty("user.home")}/.android/debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }

        val releaseKeystorePath = stringPropertyOrEnv("RELEASE_KEYSTORE_PATH")
        val releaseKeystorePassword = stringPropertyOrEnv("RELEASE_KEYSTORE_PASSWORD")
        val releaseKeyAlias = stringPropertyOrEnv("RELEASE_KEY_ALIAS")
        val releaseKeyPassword = stringPropertyOrEnv("RELEASE_KEY_PASSWORD")

        val releaseSigningConfigured = listOf(
            releaseKeystorePath,
            releaseKeystorePassword,
            releaseKeyAlias,
            releaseKeyPassword
        ).all { it.isNotBlank() }

        if (releaseSigningConfigured) {
            create("release") {
                val keystoreFile = file(releaseKeystorePath)
                if (!keystoreFile.exists()) {
                    project.logger.warn("Release keystore file does not exist at $keystoreFile – release build will fail until corrected.")
                }
                storeFile = keystoreFile
                storePassword = releaseKeystorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
                enableV1Signing = true
                enableV2Signing = true
                enableV3Signing = true
                enableV4Signing = true
            }
        } else {
            project.logger.info("Release signing config not provided – release variant will remain unsigned until RELEASE_KEYSTORE_* properties are set.")
        }
    }

    buildTypes {
        release {
            buildConfigField("boolean", "GALLERY_AUTO_SAVE_ENABLED", "false")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            signingConfig = signingConfigs.findByName("release")
            // Candidate auto-save is not release-ready. Gradle properties may open
            // the gates for explicit debug/device experiments, never for release.
            buildConfigField("boolean", "CANDIDATE_SINGLE_AUTO_SAVE_ENABLED", "false")
            buildConfigField("boolean", "CANDIDATE_MULTI_AUTO_SAVE_ENABLED", "false")
        }
        debug {
            buildConfigField("boolean", "GALLERY_AUTO_SAVE_ENABLED", galleryAutoSave.toString())
            isMinifyEnabled = false
            isShrinkResources = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            // Must be changed explicitly for a local diagnostic build. Production code never
            // infers plaintext storage from emulator/device identity.
            buildConfigField("boolean", "ALLOW_PLAINTEXT_SECURE_PREFERENCES", "false")
        }
    }

    buildFeatures {
        aidl = true
        viewBinding = true
        compose = true
        dataBinding = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        isCoreLibraryDesugaringEnabled = true
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    sourceSets {
        getByName("main") {
            jniLibs.setSrcDirs(if (llmBackend == "llama.cpp") listOf("src/main/jniLibs") else listOf("libs/mlc_llm/lib"))
        }
        getByName("test") {
            java.srcDir("tests")
            resources.srcDir("tests/fixtures")
            resources.srcDir("${rootDir}/benchmark/goldenset")
        }
        getByName("androidTest") {
            // Room's MigrationTestHelper loads exported schemas from test assets.
            assets.srcDir("$projectDir/schemas")
        }
    }

    kapt {
        correctErrorTypes = true
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
        }

        // Configure ProGuard for tests
        packaging {
            jniLibs {
                useLegacyPackaging = true
            }
        }
    }

    // We'll use the main proguard-rules.pro file for tests as well

    composeOptions {
        kotlinCompilerExtensionVersion = "1.5.8"
    }

    // Add packaging options to handle duplicate files
    packaging {
        resources {
            excludes.add("META-INF/LICENSE.md")
            excludes.add("META-INF/LICENSE-notice.md")
            excludes.add("META-INF/DEPENDENCIES")
            excludes.add("META-INF/LICENSE")
            excludes.add("META-INF/LICENSE.txt")
            excludes.add("META-INF/license.txt")
            excludes.add("META-INF/NOTICE")
            excludes.add("META-INF/NOTICE.txt")
            excludes.add("META-INF/notice.txt")
            excludes.add("META-INF/ASL2.0")
            excludes.add("META-INF/*.kotlin_module")
            excludes.add("META-INF/INDEX.LIST")
            excludes.add("META-INF/io.netty.versions.properties")
            pickFirsts.add("META-INF/INDEX.LIST")
        }
        jniLibs {
            useLegacyPackaging = false
        }
    }

    // Configure splits for APK size reduction
    splits {
        abi {
            isEnable = true
            reset()
            include(*supportedAbis.toTypedArray())
            isUniversalApk = true
        }
    }

    // CMake build configuration
    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    // Note: Modern Android applications use the renderscript-toolkit library
    // instead of the deprecated renderscript support mode
    applicationVariants.all(
        Action<ApplicationVariant> {
            val buildType = this.buildType.name.lowercase()
            val versionForFiles = sanitizedVersionName
            this.outputs.all(
                Action<BaseVariantOutput> {
                    val output = this as BaseVariantOutputImpl
                    val abi = output.filters.firstOrNull()?.identifier ?: "universal"
                    val extension = output.outputFileName.substringAfterLast('.', "")
                    val baseName = listOf("app", abi, buildType, "v$versionForFiles").joinToString(separator = "-")
                    output.outputFileName = if (extension.isNotEmpty()) "$baseName.$extension" else baseName
                }
            )
        }
    )
}

val releaseTasksRequested = gradle.startParameter.taskNames.any { taskName ->
    taskName.contains("Release") &&
        (taskName.startsWith("assemble", ignoreCase = true) || taskName.startsWith("bundle", ignoreCase = true))
}

if (releaseTasksRequested && android.signingConfigs.findByName("release") == null) {
    throw org.gradle.api.GradleException(
        "Release signing config is not configured. Set RELEASE_KEYSTORE_* properties to build signed release artifacts."
    )
}

// Retain the Maven Java API and resources, replacing only its pre-flexible-page JNI files.
val tessOriginal = configurations.create("tessOriginal") { isTransitive = false }
val tessAligned = layout.buildDirectory.file("nativeOcr/tess-two.aar")
val rebuildOcr by tasks.registering(Exec::class) {
    val script = rootProject.file("scripts/build_indus_tess.py")
    inputs.file(script)
    inputs.files(tessOriginal)
    inputs.property("ndk", android.ndkVersion)
    outputs.file(tessAligned)
    doFirst {
        commandLine("python3", script, android.sdkDirectory.resolve("ndk/${android.ndkVersion}"),
            tessOriginal.singleFile, tessAligned.get().asFile)
    }
}

dependencies {
    // Core Android
    implementation("androidx.core:core-ktx:1.12.0")
    implementation("androidx.appcompat:appcompat:1.6.1")
    implementation("com.google.android.material:material:1.11.0")
    implementation("androidx.constraintlayout:constraintlayout:2.1.4")

    // Navigation Component
    implementation("androidx.navigation:navigation-fragment-ktx:2.7.7")
    implementation("androidx.navigation:navigation-ui-ktx:2.7.7")

    // Room
    implementation("androidx.room:room-runtime:2.6.1")
    implementation("androidx.room:room-ktx:2.6.1")
    kapt("androidx.room:room-compiler:2.6.1")

    // Hilt
    implementation("com.google.dagger:hilt-android:2.50")
    kapt("com.google.dagger:hilt-android-compiler:2.50")

    // WorkManager with Hilt
    implementation("androidx.work:work-runtime-ktx:2.9.0")
    implementation("androidx.hilt:hilt-work:1.1.0")
    kapt("androidx.hilt:hilt-compiler:1.1.0")
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.0.4")

    // Glide
    implementation("com.github.bumptech.glide:glide:4.16.0")
    kapt("com.github.bumptech.glide:compiler:4.16.0")

    // CameraX
    implementation("androidx.camera:camera-camera2:1.4.2")
    implementation("androidx.camera:camera-lifecycle:1.4.2")
    implementation("androidx.camera:camera-view:1.4.2")

    // OCR Libraries - Fully offline Tesseract OCR
    add(tessOriginal.name, "com.rmtheis:tess-two:9.1.0")
    implementation(files(tessAligned).builtBy(rebuildOcr))
    
    // ML Kit Text Recognition (offline, more reliable than Tesseract)
    implementation("com.google.mlkit:text-recognition:16.0.1")
    
    // Kotlin coroutines support for Google Play Services tasks
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-play-services:1.7.3")
    
    // Keep barcode scanning if needed (uses bundled model)
    implementation("com.google.mlkit:barcode-scanning:17.3.0")
    // LiteRT-LM ships Java 21 classes. Keep it off the Java 17 compiler classpath.
    runtimeOnly("com.google.ai.edge.litertlm:litertlm-android:0.18.1") {
        // Otherwise Android aligns the app's Kotlin compiler classpath to Kotlin 2.4.
        exclude(group = "org.jetbrains.kotlin")
        exclude(group = "org.jetbrains.kotlinx")
    }
    runtimeOnly(kotlin("reflect"))
    implementation("com.google.mediapipe:tasks-genai:0.10.27")
    implementation("com.google.mediapipe:tasks-core:0.10.14")

    implementation("com.google.code.gson:gson:2.10.1")

    // OkHttp for API calls
    implementation("com.squareup.okhttp3:okhttp:4.12.0")

    // Retrofit for API calls
    implementation("com.squareup.retrofit2:retrofit:2.9.0")
    implementation("com.squareup.retrofit2:converter-gson:2.9.0")
    implementation("com.squareup.okhttp3:logging-interceptor:4.12.0")

    // Testing
    testImplementation(kotlin("test"))
    testImplementation(kotlin("test-junit"))
    testImplementation("junit:junit:4.13.2")
    testImplementation("io.mockk:mockk:1.13.9")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.7.3")
    testImplementation("androidx.arch.core:core-testing:2.2.0")
    testImplementation("androidx.test:core:1.5.0")
    testImplementation("app.cash.turbine:turbine:1.0.0")
    testImplementation("org.robolectric:robolectric:4.11.1")
    testImplementation("org.json:json:20231013")
    testImplementation("androidx.test:core:1.5.0")
    testImplementation("androidx.test:core-ktx:1.5.0")
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")

    // Android Testing
    androidTestImplementation("androidx.test.ext:junit:1.1.5")
    androidTestImplementation("androidx.test.espresso:espresso-core:3.5.1")
    androidTestImplementation("androidx.arch.core:core-testing:2.2.0")
    androidTestImplementation("androidx.test:runner:1.5.2")
    androidTestImplementation("androidx.test:rules:1.5.0")
    androidTestImplementation("androidx.navigation:navigation-testing:2.7.7")
    androidTestImplementation("androidx.room:room-testing:2.6.1")
    androidTestImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.7.3")
    androidTestImplementation("io.mockk:mockk-android:1.13.9")
    androidTestImplementation("app.cash.turbine:turbine:1.0.0")
    androidTestImplementation("com.google.truth:truth:1.1.5")
    androidTestImplementation("com.google.dagger:hilt-android-testing:2.50")
    kaptAndroidTest("com.google.dagger:hilt-android-compiler:2.50")
    androidTestImplementation("androidx.work:work-testing:2.9.0")
    androidTestImplementation("androidx.compose.ui:ui-test-junit4:1.6.2")

    // Compose
    implementation("androidx.compose.ui:ui:1.6.2")
    implementation("androidx.compose.material3:material3:1.2.0")
    implementation("androidx.compose.ui:ui-tooling-preview:1.6.2")
    implementation("androidx.activity:activity-compose:1.8.2")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.7.0")
    implementation("androidx.navigation:navigation-compose:2.7.7")
    implementation("androidx.hilt:hilt-navigation-compose:1.1.0")
    implementation("androidx.compose.material:material-icons-extended:1.6.2")
    debugImplementation("androidx.compose.ui:ui-tooling:1.6.2")
    debugImplementation("androidx.compose.ui:ui-test-manifest:1.6.2")

    // Coil for image loading
    implementation("io.coil-kt:coil-compose:2.5.0")

    // Accompanist for permissions
    implementation("com.google.accompanist:accompanist-permissions:0.32.0")

    // Kotlin Coroutines
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.7.3")

    // We've removed Google Cloud Vision API dependencies as we're using on-device OCR only

    // Image Processing Libraries

    // Instead of using OpenCV from Maven, we'll use Android's built-in image processing capabilities
    implementation("androidx.core:core-ktx:1.12.0") // Already included above, contains some image processing utilities
    implementation("androidx.exifinterface:exifinterface:1.3.7") // For image metadata handling

    // Tesseract OCR removed to reduce APK size
    // implementation("com.rmtheis:tess-two:9.1.0")

    // TensorFlow Lite for model inference
    implementation("com.google.ai.edge.litert:litert:1.4.1")
    implementation("org.tensorflow:tensorflow-lite-support:0.4.4") {
        exclude(group = "org.tensorflow", module = "tensorflow-lite")
        exclude(group = "org.tensorflow", module = "tensorflow-lite-api")
    }
    implementation("org.tensorflow:tensorflow-lite-metadata:0.4.4")
    // GPU support is optional, only include if needed
    // implementation("org.tensorflow:tensorflow-lite-gpu:2.12.0")

    // Security
    implementation("androidx.security:security-crypto:1.1.0-alpha06")

    // Reddit API
    implementation("com.squareup.retrofit2:retrofit:2.9.0")
    implementation("com.squareup.retrofit2:converter-gson:2.9.0")
    implementation("com.squareup.okhttp3:logging-interceptor:4.12.0")

    // Enhanced CameraX for scanning
    implementation("androidx.camera:camera-core:1.4.2")
    implementation("androidx.camera:camera-camera2:1.4.2")
    implementation("androidx.camera:camera-lifecycle:1.4.2")
    implementation("androidx.camera:camera-view:1.4.2")
}

tasks.register("testClasses") {
    group = "verification"
    description = "Alias for CI scripts expecting the JVM Gradle `testClasses` task."
    dependsOn("testDebugUnitTest")
}
