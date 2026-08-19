plugins {
    kotlin("multiplatform") version "2.0.20"
}

group = "quill"
version = "0.1.0"

repositories {
    mavenCentral()
}

kotlin {
    jvm()
    js(IR) {
        nodejs()
        browser {
            commonWebpackConfig {
                outputFileName = "quill.js"
            }
        }
        binaries.executable()
    }
    sourceSets {
        val commonMain by getting
        val jvmMain by getting
        val jsMain by getting
    }
}

// Runnable fat jar: quill.jar
val jvmJar = tasks.named<Jar>("jvmJar") {
    archiveFileName.set("quill.jar")
    manifest { attributes["Main-Class"] = "quill.MainKt" }
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
    from({
        kotlin.targets.getByName("jvm").compilations.getByName("main")
            .runtimeDependencyFiles!!.map { if (it.isDirectory) it else zipTree(it) }
    })
}

// Differential fuzz testing: interpreter vs Python vs wasm backends.
tasks.register<JavaExec>("diffTest") {
    dependsOn(jvmJar)
    group = "verification"
    description = "Fuzz random programs through interpreter/Python/wasm backends and diff outputs"
    classpath = files(jvmJar.get().archiveFile)
    mainClass.set("quill.MainKt")
    args = listOf("fuzz", (project.findProperty("fuzzCount") as String? ?: "25"))
    workingDir = projectDir
}
