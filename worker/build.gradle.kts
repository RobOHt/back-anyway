plugins { kotlin("multiplatform"); kotlin("plugin.serialization") }

kotlin {
    js {
        nodejs()
        useEsModules()
        binaries.executable()
        compilerOptions { target = "es2015" }
    }
    sourceSets {
        jsMain.dependencies {
            implementation(project(":engine"))
            implementation("org.jetbrains.kotlinx:kotlinx-html:0.12.0")
            implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.13.0")
        }
        jsTest.dependencies { implementation(kotlin("test")) }
    }
}

tasks.withType<org.jetbrains.kotlin.gradle.targets.js.testing.KotlinJsTest>().configureEach {
    environment("ROOT", rootDir.path)
    inputs.files(rootProject.fileTree("data"), rootProject.file("study/results.json"), rootProject.file("study/agents.json"))
    testLogging.showStandardStreams = true
}
