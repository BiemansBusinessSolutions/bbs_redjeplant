plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

val sharedDir = rootProject.layout.projectDirectory.dir("../../shared")
val plantDbDir = rootProject.layout.projectDirectory.dir("plant-db")
val idModelDir = rootProject.layout.projectDirectory.dir("id-model")

// Assets taken straight from shared/ (care rules, user-DB migrations and their lock, the plant-DB public key)
// the models that cut a plant out of its photo, the signed plant-DB release with its thumbnails (scripts/fetch-plant-db.sh) and the identification model
// (scripts/fetch-id-model.sh). Nothing is copied into the source tree.
val sharedAssets = tasks.register<Sync>("sharedAssets") {
    into(layout.buildDirectory.dir("generated/rjp-assets"))
    from(sharedDir.dir("care-rules/rules")) { into("care-rules") }
    from(sharedDir.file("drawings/recipes.json")) { into("drawings") }
    from(sharedDir.dir("i18n")) { include("checks.*.json"); into("checks") }
    from(sharedDir.dir("user-db/migrations")) { into("user-db/migrations") }
    from(sharedDir.file("user-db/migrations.lock.json")) { into("user-db") }
    from(sharedDir.file("plant-db/keys/plant-db-mldsa65.pub.pem")) { into("plant-db") }
    from(plantDbDir) {
        include("plant.db", "manifest.json", "manifest.sig")
        into("plant-db")
    }
    from(plantDbDir.dir("thumbs")) { into("plant-photos") }
    from(sharedDir.file("identification/model.json")) { into("identify") }
    from(idModelDir) { into("identify") }
    from(sharedDir.file("sync/plants.txt")) { into("sync") }
    from(sharedDir.dir("cutout")) {
        exclude("README.md")
        into("cutout")
    }
    doLast {
        val db = destinationDir.resolve("plant-db/plant.db")
        check(db.isFile) { "No bundled plant DB. Run apps/android/scripts/fetch-plant-db.sh first." }
        check(destinationDir.resolve("plant-photos").isDirectory) { "No thumbnails. Run apps/android/scripts/fetch-plant-db.sh again." }
        check(destinationDir.resolve("identify/preprocess.json").isFile) { "No identification model. Run apps/android/scripts/fetch-id-model.sh first." }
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
        for ((lang, dir) in listOf("nl" to "values", "en" to "values-en", "fr" to "values-fr", "de" to "values-de")) {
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

// The colours of shared/design-tokens/tokens.json as colour resources (rjp_background, ...), light and dark.
// The window background and Compose both use them.
val tokenColours = tasks.register("tokenColours") {
    val input = sharedDir.file("design-tokens/tokens.json")
    val output = layout.buildDirectory.dir("generated/rjp-colours")
    inputs.file(input).withPathSensitivity(PathSensitivity.RELATIVE)
    outputs.dir(output)
    doLast {
        val out = output.get().asFile
        out.deleteRecursively()
        @Suppress("UNCHECKED_CAST")
        val tokens = groovy.json.JsonSlurper().parse(input.asFile) as Map<String, Map<String, Map<String, Map<String, String>>>>
        for ((theme, dir) in listOf("light" to "values", "dark" to "values-night")) {
            val colours = tokens.getValue("color").getValue(theme)
            val xml = buildString {
                appendLine("<?xml version=\"1.0\" encoding=\"utf-8\"?>")
                appendLine("<!-- Generated from shared/design-tokens/tokens.json. Do not edit. -->")
                appendLine("<resources>")
                for ((name, token) in colours) appendLine("    <color name=\"rjp_${name.replace('-', '_')}\">${token.getValue("\$value")}</color>")
                appendLine("</resources>")
            }
            out.resolve(dir).mkdirs()
            out.resolve("$dir/token_colours.xml").writeText(xml)
        }
    }
}

// The icons for toxicity, light and water of shared/icons/facts.json as drawables (fact_pets_none, ...).
val factIcons = tasks.register("factIcons") {
    val input = sharedDir.file("icons/facts.json")
    val output = layout.buildDirectory.dir("generated/rjp-icons")
    inputs.file(input).withPathSensitivity(PathSensitivity.RELATIVE)
    outputs.dir(output)
    doLast {
        val out = output.get().asFile
        out.deleteRecursively()
        val dir = out.resolve("drawable").apply { mkdirs() }
        val json = groovy.json.JsonSlurper().parse(input.asFile) as Map<*, *>
        val colours = json["colors"] as Map<*, *>
        val (_, _, width, height) = (json["viewBox"] as String).split(" ")
        for ((name, paths) in json["icons"] as Map<*, *>) {
            val xml = buildString {
                appendLine("<?xml version=\"1.0\" encoding=\"utf-8\"?>")
                appendLine("<!-- Generated from shared/icons/facts.json. Do not edit. -->")
                appendLine("<vector xmlns:android=\"http://schemas.android.com/apk/res/android\" android:width=\"${width}dp\" android:height=\"${height}dp\" android:viewportWidth=\"$width\" android:viewportHeight=\"$height\">")
                for (path in (paths as List<*>).map { it as Map<*, *> }) {
                    appendLine("    <path android:fillColor=\"${colours[path["fill"]] ?: error("no colour ${path["fill"]}")}\" android:pathData=\"${path["d"]}\" />")
                }
                appendLine("</vector>")
            }
            dir.resolve("fact_${(name as String).replace('.', '_')}.xml").writeText(xml)
        }
    }
}

// The line icons of the buttons, of shared/icons/actions.json, as drawables (action_water, ...). They take the colour of the text.
val actionIcons = tasks.register("actionIcons") {
    val input = sharedDir.file("icons/actions.json")
    val output = layout.buildDirectory.dir("generated/rjp-action-icons")
    inputs.file(input).withPathSensitivity(PathSensitivity.RELATIVE)
    outputs.dir(output)
    doLast {
        val out = output.get().asFile
        out.deleteRecursively()
        val dir = out.resolve("drawable").apply { mkdirs() }
        val json = groovy.json.JsonSlurper().parse(input.asFile) as Map<*, *>
        val (_, _, width, height) = (json["viewBox"] as String).split(" ")
        for ((name, paths) in json["icons"] as Map<*, *>) {
            val xml = buildString {
                appendLine("<?xml version=\"1.0\" encoding=\"utf-8\"?>")
                appendLine("<!-- Generated from shared/icons/actions.json. Do not edit. -->")
                appendLine("<vector xmlns:android=\"http://schemas.android.com/apk/res/android\" android:width=\"${width}dp\" android:height=\"${height}dp\" android:viewportWidth=\"$width\" android:viewportHeight=\"$height\">")
                for (path in paths as List<*>) {
                    appendLine("    <path android:strokeColor=\"#000000\" android:strokeWidth=\"${json["strokeWidth"]}\" android:strokeLineCap=\"round\" android:strokeLineJoin=\"round\" android:pathData=\"$path\" />")
                }
                appendLine("</vector>")
            }
            dir.resolve("action_$name.xml").writeText(xml)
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
        versionName = "1.0.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    androidResources {
        localeFilters += listOf("nl", "en", "fr", "de")
        // The plant DB is opened from a copy in app storage, so keep it uncompressed in the APK.
        noCompress += "db"
        // Compressing the model saves next to nothing, and it would have to be unpacked for every photo.
        noCompress += "onnx"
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

    // Screenshots of the real app without a device (src/test, ScreenshotTest). They are pictures to look at
    // and for the store listing, not a check: `./gradlew :app:testDebugUnitTest`, then app/build/screenshots/.
    testOptions.unitTests {
        isIncludeAndroidResources = true
        all {
            it.systemProperty("robolectric.graphicsMode", "NATIVE")
            it.systemProperty("robolectric.pixelCopyRenderMode", "hardware")
            it.systemProperty("roborazzi.test.record", "true")
            it.systemProperty("rjp.shared", sharedDir.asFile.absolutePath)
            it.maxHeapSize = "3g"
            it.outputs.dir(layout.buildDirectory.dir("screenshots")).withPropertyName("screenshots")
        }
    }

    // The photos and what the model must say about them, for IdentifyDeviceTest.
    sourceSets["androidTest"].assets.directories += sharedDir.dir("conformance/identification").asFile.path
    sourceSets["androidTest"].assets.directories += sharedDir.dir("conformance/cutout").asFile.path
    sourceSets["main"].assets.directories += sharedAssets.map { it.destinationDir.path }.get()
    sourceSets["main"].res.directories += layout.buildDirectory.dir("generated/rjp-res").get().asFile.path
    sourceSets["main"].res.directories += layout.buildDirectory.dir("generated/rjp-colours").get().asFile.path
    sourceSets["main"].res.directories += layout.buildDirectory.dir("generated/rjp-icons").get().asFile.path
    sourceSets["main"].res.directories += layout.buildDirectory.dir("generated/rjp-action-icons").get().asFile.path
}

// The Android builds of the bundled SQLite and ONNX Runtime do not load on a computer; their JVM builds have the same classes.
configurations.matching { it.name.endsWith("UnitTestRuntimeClasspath") }.configureEach {
    exclude(group = "androidx.sqlite", module = "sqlite-bundled-android")
    exclude(group = "com.microsoft.onnxruntime", module = "onnxruntime-android")
}

tasks.named("preBuild") { dependsOn(sharedAssets, domainStrings, tokenColours, factIcons, actionIcons) }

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
    implementation(libs.onnxruntime.android)
    implementation(libs.billing.ktx)
    constraints { implementation(libs.androidx.fragment) }
    implementation(libs.zxing.core)
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.compose)
    implementation(libs.androidx.camera.lifecycle)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons.core)
    implementation(libs.compose.ui.tooling.preview)
    debugImplementation(libs.compose.ui.tooling)
    debugImplementation(libs.compose.ui.test.manifest)
    testImplementation(testFixtures(project(":core")))
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.ui.test.junit4)
    testImplementation(libs.androidx.test.ext.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.roborazzi)
    testImplementation(libs.roborazzi.compose)
    testRuntimeOnly(libs.androidx.sqlite.bundled.jvm)
    testRuntimeOnly(libs.onnxruntime.jvm)
    androidTestImplementation(platform(libs.compose.bom))
    androidTestImplementation(libs.compose.ui.test.junit4)
    androidTestImplementation(libs.compose.ui.test.junit4.accessibility)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.work.testing)
    androidTestImplementation(libs.bouncycastle.prov)
}
