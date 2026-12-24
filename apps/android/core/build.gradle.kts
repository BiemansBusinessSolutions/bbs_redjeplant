// Platform-free logic shared by the app: IDs, the care engine, plant-DB verification and queries, and the
// user-DB migration runner. Plain Kotlin on the JVM, so the shared conformance vectors run as unit tests.
plugins {
    alias(libs.plugins.kotlin.jvm)
    `java-test-fixtures`
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    api(libs.androidx.sqlite)
    api(libs.kotlinx.serialization.json)
    implementation(libs.bouncycastle.prov)
    testImplementation(libs.junit)
    testImplementation(libs.androidx.sqlite.bundled)
}

val sharedDir = rootProject.layout.projectDirectory.dir("../../shared")

tasks.test {
    // The vectors, rules and migrations are read straight from shared/, the single source of truth.
    systemProperty("rjp.shared", sharedDir.asFile.absolutePath)
    // The bundled plant DB, fetched by scripts/fetch-plant-db.sh. CI requires it; locally it is optional.
    systemProperty("rjp.plantDb", rootProject.layout.projectDirectory.dir("plant-db").asFile.absolutePath)
    // The identification model's plant list and vectors, fetched by scripts/fetch-id-model.sh. The same goes for these.
    systemProperty("rjp.idModel", rootProject.layout.projectDirectory.dir("id-model").asFile.absolutePath)
    systemProperty("rjp.requirePlantDb", providers.environmentVariable("CI").orElse("").get())
    inputs.dir(sharedDir).withPropertyName("shared").withPathSensitivity(PathSensitivity.RELATIVE)
}
