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
        applicationId = "com.keytour.carkey" // 閫氱敤寮€婧愮増鍖呭悕锛氬彲涓庡畼鏂?App 骞跺瓨瀹夎
        minSdk = 26
        targetSdk = 35
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        versionCode = 1_000_032
        versionName = "0.6.24"
        resValue("string", "vehicle_sdk_version", bundledVehicleSDKVersion)
        // 鍙繚鐣?64 浣嶅師鐢熷簱锛氶珮寰?3D 鍦板浘寮曟搸鐨?32 浣?.so 绾?6.4 MB锛屽幓鎺夊悗瀹夎鍖呮槑鏄惧彉灏忋€?
        ndk { abiFilters += listOf("arm64-v8a") }
    }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    // 楂樺痉 3D 鍦板浘 SDK 鐨?.so 浣撶Н杈冨ぇ锛氬帇缂╂墦鍖呬互鍑忓皬鏇存柊鍖呬笅杞介噺锛堝畨瑁呮椂瑙ｅ帇鍒板簲鐢ㄧ洰褰曪級銆?
    packaging { jniLibs { useLegacyPackaging = true } }
    kotlinOptions { jvmTarget = "17" }
    // 鏃х増 Ingeek 钃濈墮妯″潡宸茬Щ闄わ紱HomeKey 绛夊吋瀹瑰疄鐜版潵鑷?src/noBle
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
    // 楂樺痉鎼滅储 SDK 9.7.1锛堥€嗗湴鐞嗙紪鐮侊級锛氫笌 3dmap 10.0.600 閲嶅鐨?2 涓牳蹇冪被锛圓MapUtilCoreApi / NetProxy锛岀鍚嶅畬鍏ㄤ竴鑷达級
    // 宸蹭粠鏈湴 jar 涓墧闄わ紝杩愯鏃朵娇鐢?3dmap 鑷甫鐨勫悓鍚嶇被锛岄伩鍏?Duplicate class銆傛潵婧愪笌澶勭悊瑙?app/libs/README-amap-search.md銆?
    implementation(files("libs/amap-search-9.7.1-nocore.jar"))
    implementation(project(":chery-sdk"))
    implementation(project(":jetour-ble"))
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("junit:junit:4.13.2")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}

