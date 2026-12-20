package com.example.core.about

data class LibraryLicense(
    val name: String,
    val groupArtifact: String,
    val licenseName: String,
    val version: String,
    val url: String,
)

/**
 * Complete list of open-source runtime libraries bundled inside the Dropr APK/AAB.
 * Policy: only Apache-2.0, MIT, or BSD licenses are shipped (zero GPL/AGPL/LGPL).
 * Test-only dependencies (JUnit 4 / EPL-1.0, Robolectric / MIT) are excluded from the
 * end-user APK/AAB and therefore omitted from the runtime attribution list.
 */
object Licenses {
    val allowedLicenses = setOf("Apache-2.0", "MIT", "BSD-3-Clause", "BSD-2-Clause")

    val all: List<LibraryLicense> = listOf(
        LibraryLicense(
            name = "AndroidX Core KTX",
            groupArtifact = "androidx.core:core-ktx",
            licenseName = "Apache-2.0",
            version = "1.18.0",
            url = "https://developer.android.com/jetpack/androidx",
        ),
        LibraryLicense(
            name = "AndroidX Activity Compose",
            groupArtifact = "androidx.activity:activity-compose",
            licenseName = "Apache-2.0",
            version = "1.10.1",
            url = "https://developer.android.com/jetpack/androidx",
        ),
        LibraryLicense(
            name = "Jetpack Compose BOM & Material 3",
            groupArtifact = "androidx.compose:compose-bom",
            licenseName = "Apache-2.0",
            version = "2026.06.01",
            url = "https://developer.android.com/jetpack/compose",
        ),
        LibraryLicense(
            name = "AndroidX CameraX",
            groupArtifact = "androidx.camera:camera-*",
            licenseName = "Apache-2.0",
            version = "1.5.0",
            url = "https://developer.android.com/media/camera/camerax",
        ),
        LibraryLicense(
            name = "AndroidX Lifecycle",
            groupArtifact = "androidx.lifecycle:lifecycle-*",
            licenseName = "Apache-2.0",
            version = "2.8.7",
            url = "https://developer.android.com/jetpack/androidx",
        ),
        LibraryLicense(
            name = "AndroidX Room",
            groupArtifact = "androidx.room:room-*",
            licenseName = "Apache-2.0",
            version = "2.7.0",
            url = "https://developer.android.com/training/data-storage/room",
        ),
        LibraryLicense(
            name = "AndroidX DataStore Preferences",
            groupArtifact = "androidx.datastore:datastore-preferences",
            licenseName = "Apache-2.0",
            version = "1.1.7",
            url = "https://developer.android.com/topic/libraries/architecture/datastore",
        ),
        LibraryLicense(
            name = "AndroidX Biometric",
            groupArtifact = "androidx.biometric:biometric",
            licenseName = "Apache-2.0",
            version = "1.1.0",
            url = "https://developer.android.com/jetpack/androidx/releases/biometric",
        ),
        LibraryLicense(
            name = "Kotlinx Coroutines",
            groupArtifact = "org.jetbrains.kotlinx:kotlinx-coroutines-*",
            licenseName = "Apache-2.0",
            version = "1.10.2",
            url = "https://github.com/Kotlin/kotlinx.coroutines",
        ),
        LibraryLicense(
            name = "ZXing Core",
            groupArtifact = "com.google.zxing:core",
            licenseName = "Apache-2.0",
            version = "3.5.3",
            url = "https://github.com/zxing/zxing",
        ),
        LibraryLicense(
            name = "Coil Compose",
            groupArtifact = "io.coil-kt:coil-compose",
            licenseName = "Apache-2.0",
            version = "2.7.0",
            url = "https://github.com/coil-kt/coil",
        ),
        LibraryLicense(
            name = "OkHttp & Okio (via Coil)",
            groupArtifact = "com.squareup.okhttp3 / com.squareup.okio",
            licenseName = "Apache-2.0",
            version = "4.x",
            url = "https://square.github.io/okhttp/",
        ),
    )
}
