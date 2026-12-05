plugins { id("com.android.application"); id("org.jetbrains.kotlin.android") }
android {
    namespace = "dk.stockday.app"
    compileSdk = 35
    defaultConfig { applicationId = "dk.stockday.app"; minSdk = 26; targetSdk = 35; versionCode = 31; versionName = "0.3.10"; testInstrumentationRunner = "dk.stockday.app.WidgetTargetInstrumentation" }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    buildTypes { release { isMinifyEnabled = false } }
}
kotlin { jvmToolchain(17) }
dependencies {
    implementation("androidx.work:work-runtime-ktx:2.10.1")
    implementation("androidx.swiperefreshlayout:swiperefreshlayout:1.2.0")
    implementation("com.google.android.material:material:1.13.0")
    implementation("androidx.recyclerview:recyclerview:1.4.0")
    testImplementation("junit:junit:4.13.2")
}
