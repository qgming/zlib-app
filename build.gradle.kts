plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.kotlin.compose) apply false
}

val kotlinMetadataVersion = libs.versions.kotlin.get()

subprojects {
    configurations.configureEach {
        // Hilt 2.61 pulls an older unshaded kotlin-metadata-jvm; align it with Kotlin 2.5.0.
        resolutionStrategy.force("org.jetbrains.kotlin:kotlin-metadata-jvm:$kotlinMetadataVersion")
    }
}


