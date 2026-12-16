plugins { id("com.android.application"); id("org.jetbrains.kotlin.android"); id("com.google.devtools.ksp") }
android {
    namespace = "com.trackmyfocus"
    compileSdk = 36
    defaultConfig { applicationId = "com.trackmyfocus"; minSdk = 27; targetSdk = 36; versionCode = 4; versionName = "0.2.0"; testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner" }
    val stableKey = System.getenv("ANDROID_KEYSTORE_PATH")
    if (!stableKey.isNullOrBlank()) {
        signingConfigs.create("development") {
            storeFile = file(stableKey)
            storePassword = requireNotNull(System.getenv("ANDROID_KEYSTORE_PASSWORD"))
            keyAlias = requireNotNull(System.getenv("ANDROID_KEY_ALIAS"))
            keyPassword = requireNotNull(System.getenv("ANDROID_KEY_PASSWORD"))
        }
        buildTypes.getByName("debug").signingConfig = signingConfigs.getByName("development")
    }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
}

 dependencies {
 implementation("androidx.room:room-runtime:2.7.2")
 implementation("androidx.room:room-ktx:2.7.2")
 ksp("androidx.room:room-compiler:2.7.2")
 implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
 testImplementation("junit:junit:4.13.2")
 androidTestImplementation("androidx.test:runner:1.6.2")
 androidTestImplementation("androidx.test.ext:junit:1.2.1")
 }
 ksp { arg("room.schemaLocation", "$projectDir/schemas") }
