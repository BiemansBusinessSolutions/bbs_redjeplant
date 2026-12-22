plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

val sharedDir = rootProject.layout.projectDirectory.dir("../../shared")
val plantDbDir = rootProject.layout.projectDirectory.dir("plant-db")

// Assets taken straight from shared/ (care rules, user-DB migrations and their lock, the plant-DB public key)
// and the signed plant-DB release fetched by scripts/fetch-plant-db.sh. Nothing is copied into the source tree.
val sharedAssets = tasks.register<Sync>("sharedAssets") {
    into(layout.buildDirectory.dir("generated/rjp-assets"))
    from(sharedDir.dir("care-rules/rules")) { into("care-rules") }
    from(sharedDir.dir("user-db/migrations")) { into("user-db/migrations") }
    from(sharedDir.file("user-db/migrations.lock.json")) { into("user-db") }
    from(sharedDir.file("plant-db/keys/plant-db-mldsa65.pub.pem")) { into("plant-db") }
    from(plantDbDir) {
        include("plant.db", "manifest.json", "manifest.sig")
        into("plant-db")
    }
    doLast {
        val db = destinationDir.resolve("plant-db/plant.db")
        check(db.isFile) { "No bundled plant DB. Run apps/android/scripts/fetch-plant-db.sh first." }
    }
}

// The care vocabulary (care events, causes, actions, symptoms) as string resources, generated from
// shared/i18n/domain.<lang>.json so all apps use the same words. Keys: dots become underscores.
val domainStrings = tasks.register("domainStrings") {
    val input = sharedDir.dir("i18n")
    val output = layout.buildDirectory.dir("generated/rjp-res")
    inputs.dir(input).withPathSensitivity(PathSensitivity.RELATIVE)
    outputs.dir(output)
    doLast {
        val out = output.get().asFile
        out.deleteRecursively()
        for ((lang, dir) in listOf("nl" to "values", "en" to "values-en")) {
            @Suppress("UNCHECKED_CAST")
            val entries = groovy.json.JsonSlurper().parse(input.file("domain.$lang.json").asFile) as Map<String, String>
            val xml = buildString {
                appendLine("<?xml version=\"1.0\" encoding=\"utf-8\"?>")
                appendLine("<!-- Generated from shared/i18n/domain.$lang.json. Do not edit. -->")
                appendLine("<resources>")
                for ((key, value) in entries.toSortedMap()) {
                    require(Regex("^[a-z0-9_.]+$").matches(key)) { "bad i18n key $key" }
                    val text = value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                        .replace("'", "\\'").replace("\"", "\\\"")
                    appendLine("    <string name=\"${key.replace('.', '_')}\">$text</string>")
                }
                appendLine("</resources>")
            }
            out.resolve(dir).mkdirs()
            out.resolve("$dir/domain_strings.xml").writeText(xml)
        }
    }
}

android {
    namespace = "nl.redjeplant.app"
    // Compose 1.13 (BOM 2026.12) needs the 37.1+ APIs. The target stays on API level 37.
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "nl.redjeplant.app" // Permanent (decided 2026-12-18).
        minSdk = 29
        targetSdk = 37
        versionCode = providers.environmentVariable("RJP_VERSION_CODE").orElse("1").get().toInt()
        versionName = "0.1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    androidResources {
        localeFilters += listOf("nl", "en")
        // The plant DB is opened from a copy in app storage, so keep it uncompressed in the APK.
        noCompress += "db"
    }

    signingConfigs {
        // The upload key comes from CI (GitHub environment `play`) only; it never enters the repo.
        val keystore = providers.environmentVariable("RJP_UPLOAD_KEYSTORE").orNull
        if (keystore != null) {
            create("upload") {
                storeFile = file(keystore)
                storePassword = providers.environmentVariable("RJP_UPLOAD_KEYSTORE_PASSWORD").get()
                keyAlias = providers.environmentVariable("RJP_UPLOAD_KEY_ALIAS").get()
                keyPassword = providers.environmentVariable("RJP_UPLOAD_KEY_PASSWORD").get()
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("upload")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }

    sourceSets["main"].assets.directories += sharedAssets.map { it.destinationDir.path }.get()
    sourceSets["main"].res.directories += layout.buildDirectory.dir("generated/rjp-res").get().asFile.path
}

tasks.named("preBuild") { dependsOn(sharedAssets, domainStrings) }

dependencies {
    implementation(project(":core"))
    implementation(libs.androidx.sqlite.bundled)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.work.runtime)
    implementation(libs.kotlinx.coroutines.android)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons.core)
    implementation(libs.compose.ui.tooling.preview)
    debugImplementation(libs.compose.ui.tooling)
    debugImplementation(libs.compose.ui.test.manifest)
    androidTestImplementation(platform(libs.compose.bom))
    androidTestImplementation(libs.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.work.testing)
}
