import java.util.Properties

plugins { id("com.android.application"); id("org.jetbrains.kotlin.android") }
val releaseSigningFile = file(providers.gradleProperty("cherySigningProperties")
    .orElse(providers.environmentVariable("CHERY_SIGNING_PROPERTIES"))
    .getOrElse(System.getProperty("user.home") + "/.android/chery-control-release/signing.properties"))
val releaseCredentials = Properties().apply {
    if (releaseSigningFile.isFile) releaseSigningFile.inputStream().use { load(it) }
}
// Map keys are read from local/CI configuration; never stored in the repository.
val mapConfigFile = file(providers.environmentVariable("CHERY_MAP_PROPERTIES")
    .getOrElse(System.getProperty("user.home") + "/.android/chery-control-release/maps.properties"))
val mapCredentials = Properties().apply { if(mapConfigFile.isFile) mapConfigFile.inputStream().use {load(it)} }
fun webMapKey(): String = providers.environmentVariable("CHERY_AMAP_WEB_KEY")
    .getOrElse(mapCredentials.getProperty("amapWebKey", "")).also {
        require(it.isEmpty() || Regex("[A-Za-z0-9]{16,128}").matches(it)) {"Invalid local Web map key configuration"}
    }
fun webMapServiceHost(): String = providers.environmentVariable("CHERY_AMAP_WEB_SERVICE_HOST")
    .getOrElse(mapCredentials.getProperty("amapWebServiceHost", "")).also {
        require(it.isEmpty() || Regex("https://[A-Za-z0-9.-]+(?::443)?/_AMapService").matches(it)) {"Web map serviceHost must be an HTTPS proxy URL ending in /_AMapService"}
    }
fun androidMapKey(): String = providers.environmentVariable("CHERY_AMAP_ANDROID_KEY")
    .getOrElse(mapCredentials.getProperty("amapAndroidKey", "")).also {
        require(it.isEmpty() || Regex("[A-Za-z0-9]{16,128}").matches(it)) {"Invalid local Android map key configuration"}
    }

val bundledVehicleSDKVersion = rootProject.file("../sdk/chery-vehicle-sdk/android/VERSION").readText().trim().also {
    require(Regex("[0-9]+\\.[0-9]+\\.[0-9]+").matches(it)) {"Invalid bundled vehicle SDK version"}
}
android {
    namespace = "io.github.cherycontrol"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.keytour.carkey" // 通用开源版包名：可与官方 App 并存安装
        minSdk = 26
        targetSdk = 35
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        versionCode = 1_000_027
        versionName = "0.6.19"
        resValue("string", "vehicle_sdk_version", bundledVehicleSDKVersion)
        // 只保留 64 位原生库：高德 3D 地图引擎的 32 位 .so 约 6.4 MB，去掉后安装包明显变小。
        ndk { abiFilters += listOf("arm64-v8a") }
    }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    // 高德 3D 地图 SDK 的 .so 体积较大：压缩打包以减小更新包下载量（安装时解压到应用目录）。
    packaging { jniLibs { useLegacyPackaging = true } }
    kotlinOptions { jvmTarget = "17" }
    // 旧版 Ingeek 蓝牙模块已移除；HomeKey 等兼容实现来自 src/noBle
    sourceSets["main"].java.srcDir("src/noBle/java")
    sourceSets["test"].resources.srcDir("../../sdk/chery-vehicle-sdk/android/src/main/assets")
    sourceSets["test"].resources.srcDir("../../sdk/chery-vehicle-sdk/android/src/test/resources")
    signingConfigs {
        create("release") {
            storeFile = file(releaseCredentials.getProperty("storeFile",
                System.getProperty("user.home") + "/.android/chery-control-release/chery-control-release.p12"))
            storePassword = releaseCredentials.getProperty("storePassword")
            keyAlias = releaseCredentials.getProperty("keyAlias", "chery-control")
            keyPassword = releaseCredentials.getProperty("keyPassword")
            storeType = "PKCS12"
        }
    }
    buildTypes {
        debug {
            // Local UI validation keeps the original certificate; map rendering still needs a Web Key.
            if(providers.gradleProperty("cheryMapValidation").orNull=="true") signingConfig=signingConfigs.getByName("release")
            resValue("string", "amap_web_key", webMapKey())
            resValue("string", "amap_web_service_host", webMapServiceHost())
            resValue("string", "amap_android_key", androidMapKey())
        }
        release {
            resValue("string", "amap_web_key", webMapKey())
            resValue("string", "amap_web_service_host", webMapServiceHost())
            resValue("string", "amap_android_key", androidMapKey())
            isMinifyEnabled = false
            isDebuggable = false
            signingConfig = signingConfigs.getByName("release")
        }
    }
}
dependencies {
    implementation("com.amap.api:3dmap:10.0.600")
    // 高德搜索 SDK 9.7.1（逆地理编码）：与 3dmap 10.0.600 重复的 2 个核心类（AMapUtilCoreApi / NetProxy，签名完全一致）
    // 已从本地 jar 中剔除，运行时使用 3dmap 自带的同名类，避免 Duplicate class。来源与处理见 app/libs/README-amap-search.md。
    implementation(files("libs/amap-search-9.7.1-nocore.jar"))
    implementation(project(":chery-sdk"))
    implementation(project(":jetour-ble"))
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("junit:junit:4.13.2")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}

