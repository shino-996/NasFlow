plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "dev.shino.nasflow"
    compileSdk = 36
    defaultConfig {
        applicationId = "dev.shino.nasflow"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true }
    packaging.resources.merges += setOf("META-INF/LICENSE.txt", "META-INF/NOTICE.txt")
    packaging.resources.excludes += setOf(
        "META-INF/DEPENDENCIES", "META-INF/INDEX.LIST", "META-INF/versions/**/OSGI-INF/MANIFEST.MF"
    )
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2025.09.01"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.animation:animation")
    implementation("androidx.compose.material:material-icons-extended:1.7.8")
    implementation("androidx.activity:activity-compose:1.11.0")
    implementation("androidx.core:core-ktx:1.17.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.4")
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.9.4")
    implementation("androidx.datastore:datastore-preferences:1.1.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    implementation("com.hierynomus:smbj:0.14.0")
    // Only use SRVSVC on the NAS the user explicitly connected to.
    implementation("com.rapid7.client:dcerpc:0.12.13") {
        exclude(group = "com.google.guava", module = "guava")
    }
    implementation("com.google.guava:guava:33.4.8-android")
    implementation("org.apache.commons:commons-lang3:3.18.0")
    implementation("commons-io:commons-io:2.19.0")
    implementation("io.coil-kt.coil3:coil-compose:3.3.0")
    implementation("com.squareup.okio:okio:3.15.0")
    testImplementation("junit:junit:4.13.2")
}
