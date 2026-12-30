plugins { kotlin("multiplatform"); kotlin("plugin.serialization") }

kotlin {
    jvmToolchain(21)
    jvm()
    js { nodejs(); useEsModules() }
    sourceSets {
        commonMain.dependencies { implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.13.0") }
        commonTest.dependencies { implementation(kotlin("test")) }
    }
}
