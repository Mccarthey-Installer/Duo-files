plugins { id("com.android.application"); kotlin("android"); id("org.jetbrains.kotlin.plugin.compose") }
val store = System.getenv("KEYSTORE_FILE")
android {
    namespace = "app.duofiles.manager"
    compileSdk = 35
    defaultConfig {
        applicationId = "app.duofiles.manager"; minSdk = 26; targetSdk = 35
        versionCode = 33; versionName = "0.3.27"
    }
    signingConfigs {
        if (store != null) create("duo") {
            storeFile = file(store); storePassword = System.getenv("KEYSTORE_PASSWORD")
            keyAlias = "duofiles"; keyPassword = System.getenv("KEYSTORE_PASSWORD")
        }
    }
    buildTypes { release { signingConfig = signingConfigs.findByName("duo") } }
    buildFeatures { compose = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        isCoreLibraryDesugaringEnabled = true
    }
    kotlinOptions { jvmTarget = "17" }
}
dependencies {
    implementation(project(":core:files"))
    implementation("net.lingala.zip4j:zip4j:2.11.5")
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("io.github.Rosemoe.sora-editor:editor:0.23.5")
    implementation("io.github.Rosemoe.sora-editor:language-textmate:0.23.5")
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.1.5")
}
