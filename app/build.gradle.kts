import javax.inject.Inject

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

val buildNumber = providers.environmentVariable("VERSION_CODE").orNull?.toIntOrNull() ?: 1
val keystorePath = providers.environmentVariable("KEYSTORE_FILE").orNull?.takeIf { it.isNotBlank() }
val minimumSdk = 26

android {
    namespace = "io.github.parsainnerd.musicplayer"
    compileSdk = 36
    ndkVersion = "30.0.16248370"

    defaultConfig {
        applicationId = "io.github.parsainnerd.musicplayer"
        minSdk = minimumSdk
        targetSdk = 36
        versionCode = buildNumber
        versionName = "0.1.$buildNumber"
        ndk { abiFilters += "arm64-v8a" }
    }

    signingConfigs {
        if (keystorePath != null) {
            create("release") {
                storeFile = file(keystorePath)
                storePassword = providers.environmentVariable("KEYSTORE_PASSWORD").orNull
                keyAlias = providers.environmentVariable("KEY_ALIAS").orNull
                keyPassword = providers.environmentVariable("KEY_PASSWORD").orNull
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (keystorePath != null) signingConfig = signingConfigs.getByName("release")
        }
    }

    androidResources { localeFilters += listOf("en", "fa") }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
}

/** Compiles the Rust core for the phone with cargo-ndk (always the release profile). */
abstract class CargoNdkTask : DefaultTask() {
    @get:Inject abstract val execOperations: ExecOperations

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val sources: ConfigurableFileCollection

    @get:Internal abstract val rustDirectory: DirectoryProperty
    @get:Internal abstract val ndkDirectory: DirectoryProperty
    @get:Input abstract val apiLevel: Property<Int>
    @get:OutputDirectory abstract val outputDir: DirectoryProperty

    @TaskAction
    fun compile() {
        execOperations.exec {
            workingDir = rustDirectory.get().asFile
            environment("ANDROID_NDK_HOME", ndkDirectory.get().asFile.absolutePath)
            commandLine(
                "cargo", "ndk",
                "--target", "arm64-v8a",
                "--platform", apiLevel.get().toString(),
                "--output-dir", outputDir.get().asFile.absolutePath,
                "build", "--release", "--locked", "--lib",
            )
        }
    }
}

/**
 * Generates the Kotlin bindings from a debug build of the library for this computer.
 * The phone library is stripped, so it cannot be used as the bindgen input.
 */
abstract class UniffiBindgenTask : DefaultTask() {
    @get:Inject abstract val execOperations: ExecOperations

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val sources: ConfigurableFileCollection

    @get:Internal abstract val rustDirectory: DirectoryProperty
    @get:OutputDirectory abstract val outputDir: DirectoryProperty

    @TaskAction
    fun generate() {
        val rust = rustDirectory.get().asFile
        val target = rust.resolve("target")
        val output = outputDir.get().asFile
        output.deleteRecursively()
        output.mkdirs()
        execOperations.exec {
            workingDir = rust
            commandLine("cargo", "build", "--locked", "--lib", "--target-dir", target.absolutePath)
        }
        val library = target.resolve("debug").resolve(System.mapLibraryName("musiccore"))
        execOperations.exec {
            workingDir = rust
            commandLine(
                "cargo", "run", "--locked", "--target-dir", target.absolutePath,
                "--features", "bindgen", "--bin", "uniffi-bindgen", "--",
                "generate", "--library", library.absolutePath,
                "--language", "kotlin", "--no-format",
                "--out-dir", output.absolutePath,
            )
        }
    }
}

val rustRoot = rootProject.layout.projectDirectory.dir("rust")
val rustSources = files(
    rustRoot.dir("src"),
    rustRoot.file("Cargo.toml"),
    rustRoot.file("Cargo.lock"),
    rustRoot.file("uniffi.toml"),
)

androidComponents {
    onVariants { variant ->
        val suffix = variant.name.replaceFirstChar { it.uppercase() }

        val cargo = tasks.register<CargoNdkTask>("cargoNdk$suffix") {
            sources.from(rustSources)
            rustDirectory.set(rustRoot)
            ndkDirectory.set(androidComponents.sdkComponents.ndkDirectory)
            apiLevel.set(minimumSdk)
        }
        checkNotNull(variant.sources.jniLibs).addGeneratedSourceDirectory(cargo, CargoNdkTask::outputDir)

        val bindgen = tasks.register<UniffiBindgenTask>("uniffiBindgen$suffix") {
            sources.from(rustSources)
            rustDirectory.set(rustRoot)
            // Both variants share rust/target, so do not run two cargo builds at once.
            mustRunAfter(cargo)
        }
        checkNotNull(variant.sources.kotlin).addGeneratedSourceDirectory(bindgen, UniffiBindgenTask::outputDir)
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2026.06.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.animation:animation")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.13.1")
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.10.0")
    implementation("androidx.profileinstaller:profileinstaller:1.4.1")
    implementation("net.java.dev.jna:jna:5.19.1@aar")
    implementation("androidx.media3:media3-exoplayer:1.11.2")
    implementation("androidx.media3:media3-session:1.11.2")
    testImplementation("junit:junit:4.13.2")
}
