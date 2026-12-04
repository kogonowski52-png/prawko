import java.net.URI
import java.security.KeyFactory
import java.security.interfaces.RSAPublicKey
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import javax.inject.Inject
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
    id("androidx.room")
}

val demoMode = providers.gradleProperty("prawkoDemo").map(String::toBooleanStrict).getOrElse(false)
val stablePreview = providers.gradleProperty("prawkoStablePreview").map(String::toBooleanStrict).getOrElse(false)
val previewMode = stablePreview || providers.gradleProperty("prawkoLocalPreview").map(String::toBooleanStrict).getOrElse(false)
val playRelease = providers.gradleProperty("prawkoPlay").map(String::toBooleanStrict).getOrElse(false)
val playVersionCode = providers.gradleProperty("prawkoPlayVersionCode").orElse("0").map(String::toInt)
val playVersionName = providers.gradleProperty("prawkoPlayVersionName").getOrElse("1.4.0")
val playCatalogSha = providers.gradleProperty("prawkoPlayCatalogSha256").getOrElse("").trim().lowercase()
val privacyUrl = providers.gradleProperty("prawkoPlayPrivacyUrl").getOrElse("").trim()
val premiumVerifyUrl = providers.gradleProperty("prawkoPremiumVerifyUrl")
    .orElse(providers.environmentVariable("PRAWKO_PREMIUM_VERIFY_URL")).getOrElse("").trim()
val premiumPublicKey = providers.gradleProperty("prawkoPremiumPublicKey")
    .orElse(providers.environmentVariable("PRAWKO_PREMIUM_PUBLIC_KEY")).getOrElse("").trim()
val rightsConfirmed = providers.gradleProperty("prawkoPlayRightsConfirmed").getOrElse("false")
val stableVersionCode = providers.gradleProperty("prawkoPreviewVersionCode").map(String::toInt)
    .map { code -> code.also { require(it in 1..2_100_000_000) { "Invalid prawkoPreviewVersionCode" } } }
    .orElse(1)
val catalogPath = providers.gradleProperty("prawkoCatalogDir").orNull
val mediaIndexSha = providers.gradleProperty("prawkoMediaIndexSha256")
    .orElse(providers.environmentVariable("PRAWKO_MEDIA_INDEX_SHA256"))
    .getOrElse("").trim().lowercase()
require(!previewMode || mediaIndexSha.isEmpty() || Regex("[a-f0-9]{64}").matches(mediaIndexSha)) {
    "prawkoMediaIndexSha256 must be the 64 hex digits of the original SHA256SUMS file"
}
require(!demoMode || !previewMode) { "Use either prawkoDemo or prawkoLocalPreview" }
require(!playRelease || (!demoMode && !previewMode)) { "Play cannot be built with DEMO or Katalog TEST." }
require(catalogPath == null || (!demoMode && !previewMode)) {
    "Bundled catalogs cannot be combined with prawkoDemo or prawkoLocalPreview"
}
if (playRelease) {
    require(premiumVerifyUrl.isEmpty() == premiumPublicKey.isEmpty()) { "Configure both Premium verifier values or leave both empty." }
    if (premiumVerifyUrl.isNotEmpty()) {
        val uri = URI(premiumVerifyUrl)
        require(uri.scheme == "https" && uri.host != null && uri.userInfo == null && uri.fragment == null && uri.query == null) {
            "Set a direct HTTPS endpoint for Premium without credentials or URL parameters."
        }
        val key = runCatching {
            KeyFactory.getInstance("RSA").generatePublic(
                X509EncodedKeySpec(Base64.getDecoder().decode(premiumPublicKey)),
            ) as RSAPublicKey
        }.getOrNull()
        require(key != null && key.modulus.bitLength() >= 2048) { "Set a Base64 DER RSA public key of at least 2048 bits." }
    }
    require(Regex("[0-9]{1,6}\\.[0-9]{1,6}\\.[0-9]{1,6}").matches(playVersionName)) { "Use a version name such as 1.0.0." }
    require(playCatalogSha.isEmpty() || Regex("[a-f0-9]{64}").matches(playCatalogSha)) { "Invalid Play catalog SHA-256." }
    if (privacyUrl.isNotEmpty()) {
        val uri = URI(privacyUrl)
        require(uri.scheme == "https" && uri.host != null && uri.userInfo == null && uri.fragment == null && uri.query == null) {
            "Set a public HTTPS privacy policy URL without credentials or URL parameters."
        }
    }
}

fun buildConfigString(text: String): String = "\"${text.replace("\\", "\\\\").replace("\"", "\\\"")}\""

android {
    namespace = "pl.prawko.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "pl.prawko.app"
        minSdk = 24
        targetSdk = 36
        versionCode = 1
        versionName = "1.5.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        buildConfigField("boolean", "PRAWKO_DEMO", "false")
        buildConfigField("String", "PLAY_CATALOG_SHA256", "\"\"")
        buildConfigField("String", "PLAY_PRIVACY_URL", "\"\"")
        manifestPlaceholders["appLabel"] = "@string/app_name"
    }

    buildTypes {
        debug {
            if (demoMode) {
                applicationIdSuffix = ".demo"
                versionNameSuffix = "-DEMO"
                buildConfigField("boolean", "PRAWKO_DEMO", "true")
                resValue("string", "app_name_demo", "Prawko DEMO")
                manifestPlaceholders["appLabel"] = "@string/app_name_demo"
            }
            if (previewMode) {
                applicationIdSuffix = if (stablePreview) ".catalogtest" else ".preview"
                versionNameSuffix = "-Katalog-TEST"
                resValue("string", "app_name", if (stablePreview) "Prawko Katalog TEST 2027" else "Prawko Katalog TEST")
                buildConfigField("String", "PRAWKO_MEDIA_INDEX_SHA256", "\"$mediaIndexSha\"")
                if (stablePreview) signingConfig = null
            }
        }
        release {
            if (playRelease) {
                manifestPlaceholders["appLabel"] = "Zdajko"
                buildConfigField("String", "PREMIUM_VERIFY_URL", buildConfigString(premiumVerifyUrl))
                buildConfigField("String", "PREMIUM_PUBLIC_KEY", buildConfigString(premiumPublicKey))
                buildConfigField("String", "PRAWKO_MEDIA_INDEX_SHA256", buildConfigString(mediaIndexSha))
                buildConfigField("String", "PLAY_CATALOG_SHA256", buildConfigString(playCatalogSha))
                buildConfigField("String", "PLAY_PRIVACY_URL", buildConfigString(privacyUrl))
            }
        }
    }

    sourceSets {
        named("debug") {
            java.srcDir("src/noPlayBilling/java")
            java.srcDir(if (previewMode) "src/catalogPreview/java" else "src/noCatalogPreview/java")
            java.srcDir(if (previewMode) "src/mediaNetwork/java" else "src/noMediaNetwork/java")
            if (previewMode) manifest.srcFile("src/mediaNetwork/AndroidManifest.xml")
        }
        named("release") {
            java.srcDir(if (playRelease) "src/playBilling/java" else "src/noPlayBilling/java")
            java.srcDir("src/noCatalogPreview/java")
            java.srcDir(if (playRelease) "src/mediaNetwork/java" else "src/noMediaNetwork/java")
            if (playRelease) {
                manifest.srcFile("src/mediaNetwork/AndroidManifest.xml")
                res.srcDir("src/play/res")
            }
        }
        if (previewMode) {
            named("androidTest") { java.srcDir("src/catalogPreviewAndroidTest/java") }
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

if (playRelease) {
    androidComponents.beforeVariants(androidComponents.selector().withBuildType("debug")) { variant ->
        variant.enable = false
    }
    androidComponents.onVariants(androidComponents.selector().withBuildType("release")) { variant ->
        variant.outputs.forEach { output ->
            output.versionCode.set(playVersionCode)
            output.versionName.set(playVersionName)
        }
    }
}

if (stablePreview) {
    androidComponents.onVariants(androidComponents.selector().withBuildType("debug")) { variant ->
        variant.outputs.forEach { output -> output.versionCode.set(stableVersionCode) }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

room {
    schemaDirectory("$projectDir/schemas")
}

dependencies {
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.1.5")
    val composeBom = platform("androidx.compose:compose-bom:2025.10.01")
    implementation(composeBom)
    androidTestImplementation(composeBom)

    implementation("androidx.activity:activity-compose:1.12.1")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.core:core-ktx:1.17.0")
    implementation("androidx.datastore:datastore-preferences:1.2.0")
    implementation("androidx.exifinterface:exifinterface:1.4.2")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.10.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.10.0")
    implementation("androidx.media3:media3-exoplayer:1.9.1")
    implementation("androidx.media3:media3-ui:1.9.1")
    implementation("androidx.navigation:navigation-compose:2.9.6")
    implementation("androidx.room:room-runtime:2.8.4")
    implementation("com.google.code.gson:gson:2.13.2")
    if (playRelease) add("releaseImplementation", "com.android.billingclient:billing:9.1.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    ksp("androidx.room:room-compiler:2.8.4")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.2")
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    androidTestImplementation("androidx.test:runner:1.7.0")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
    debugImplementation("androidx.compose.ui:ui-tooling")
}

abstract class StagePlayCatalog : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val catalog: RegularFileProperty

    @get:OutputDirectory
    abstract val assets: DirectoryProperty

    @get:Inject
    abstract val fileOperations: FileSystemOperations

    @TaskAction
    fun stage() {
        fileOperations.sync {
            from(catalog) { into("catalog") }
            into(assets)
        }
    }
}

val catalogFile = catalogPath?.let { rootProject.file(it).resolve("questions.json") }
if (playRelease) {
    val python = if (System.getProperty("os.name").startsWith("Windows")) listOf("py", "-3") else listOf("python3")
    val verifyPlayCatalog by tasks.registering(Exec::class) {
        val validator = rootProject.file("tools/prepare_play_catalog.py")
        commandLine(python + listOf(validator.absolutePath, "validate", catalogFile?.absolutePath.orEmpty(), "--sha256", playCatalogSha))
        doFirst {
            require(rightsConfirmed == "true") { "Confirm distribution rights for the questions and hosted media before building a Play release." }
            require(catalogFile?.isFile == true) { "Provide the authorised questions.json via -PprawkoCatalogDir." }
            require(Regex("[a-f0-9]{64}").matches(playCatalogSha)) { "Set -PprawkoPlayCatalogSha256 to the approved catalog digest." }
            require(Regex("[a-f0-9]{64}").matches(mediaIndexSha)) { "Set PRAWKO_MEDIA_INDEX_SHA256 to the approved original SHA256SUMS digest." }
            require(privacyUrl.isNotEmpty()) { "Set -PprawkoPlayPrivacyUrl to the public privacy policy." }
            require(playVersionCode.get() in 1..2_100_000_000) { "Set -PprawkoPlayVersionCode to a new Play version code." }
        }
    }
    val verifyTheoryCourse by tasks.registering(Exec::class) {
        dependsOn(verifyPlayCatalog)
        val validator = rootProject.file("tools/theory_course.py")
        commandLine(python + listOf(validator.absolutePath, "validate", "--questions", catalogFile?.absolutePath.orEmpty()))
    }
    // Reject packaging without the approved catalog and its validated theory material.
    tasks.matching { it.name == "mergeReleaseAssets" }.configureEach {
        dependsOn(verifyTheoryCourse)
    }
    if (catalogFile != null) {
        val stageCatalogAssets by tasks.registering(StagePlayCatalog::class) {
            catalog.fileValue(catalogFile)
            dependsOn(verifyPlayCatalog)
        }
        androidComponents.onVariants(androidComponents.selector().withBuildType("release")) { variant ->
            variant.sources.assets?.addGeneratedSourceDirectory(stageCatalogAssets, StagePlayCatalog::assets)
        }
        tasks.withType<Test>().configureEach {
            systemProperty("prawko.play.catalog", catalogFile.absolutePath)
        }
    }
} else if (catalogFile != null) {
    require(catalogFile.isFile) { "prawkoCatalogDir must contain questions.json." }
    val catalogAssets = layout.buildDirectory.dir("generated/catalog-assets")
    val stageCatalogAssets by tasks.registering(Sync::class) {
        into(catalogAssets)
        from(catalogFile) { into("catalog") }
        includeEmptyDirs = false
    }
    android.sourceSets.named("main") { assets.srcDir(catalogAssets) }
    tasks.named("preBuild") { dependsOn(stageCatalogAssets) }
}
