import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    sourceSets.getByName("main").kotlin.srcDir("../shared")
    namespace = "com.example.scannermemelc"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "ro.hackstage.checkin"
        minSdk = 24
        targetSdk = 37
        versionCode = 2
        versionName = "2.0.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    // Optional local demo certificate. Release builds use platform trust only.
    val gate = rootProject.file(providers.gradleProperty("gateConfigDir").getOrElse("database/.proxy/android"))
    val gateCert = gate.resolve("res/raw/gate_server.pem")
    val gateHost = if (gateCert.isFile()) {
        val cert = gateCert.inputStream().use {
            CertificateFactory.getInstance("X.509").generateCertificate(it)
        } as X509Certificate
        cert.subjectAlternativeNames.first { it.first() == 7 || it.first() == 2 }[1] as String
    } else null
    if (gate.resolve("AndroidManifest.xml").isFile) {
        sourceSets.getByName("debug") {
            manifest.srcFile(gate.resolve("AndroidManifest.xml"))
            res.srcDir(gate.resolve("res"))
        }
    }

    // Local research assets only. Never include these weights in the release APK.
    sourceSets.getByName("debug").assets.srcDir("face-models")
    sourceSets.getByName("androidTest").assets.srcDir("face-test-assets")
    defaultConfig.buildConfigField("String", "GATE_URL", "\"\"")
    defaultConfig.buildConfigField("String", "REQUIRED_SERVER_VERSION", "\"2.0.0\"")
    buildTypes {
        debug {
            if (gateHost != null) buildConfigField("String", "GATE_URL", "\"https://$gateHost:8443\"")
        }
        release {
            optimization {
                enable = true
                packageScope = setOf("androidx.**", "kotlin.**", "kotlinx.**")
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.24.3")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.work.runtime)
    implementation(libs.androidx.navigationevent.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.camera.core)
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.view)
    implementation(libs.mlkit.barcode.scanning)
    implementation(libs.mlkit.text.recognition)
    implementation(libs.mlkit.face.detection)
    implementation(libs.jmrtd)
    implementation("dev.keiji.jp2k:jp2k-decoder-android:0.3.0")
    implementation(libs.scuba.sc.android)
    implementation(libs.kotlinx.coroutines.android)
    testImplementation(libs.junit)
    testImplementation("org.json:json:20240303")
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
}
