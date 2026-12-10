plugins { id("com.android.application"); id("org.jetbrains.kotlin.android") }
android {
    namespace = "com.trackmyfocus"
    compileSdk = 36
    defaultConfig { applicationId = "com.trackmyfocus"; minSdk = 27; targetSdk = 36; versionCode = 2; versionName = "0.1.1" }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
}
