plugins {
    id("quality-kit.root")
    alias(libs.plugins.androidTest) apply false
    alias(libs.plugins.baselineprofile) apply false
    alias(libs.plugins.androidApplication) apply false
    alias(libs.plugins.androidKotlinMultiplatformLibrary) apply false
    alias(libs.plugins.androidx.navigation.safeargs) apply false
    alias(libs.plugins.kotlin.multiplatform) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.compose.multiplatform) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.google.protobuf) apply false
}

tasks.register<Delete>("clean") {
    delete(rootProject.layout.buildDirectory)
}

// this builds the list of languages to use for Android versions below 13
tasks.register("buildLanguages") {
    val resDir = layout.projectDirectory.dir("app/src/main/res")
    val outputFile = layout.projectDirectory.file("app/src/main/res/values/languages.xml")
    inputs.dir(resDir)
    outputs.file(outputFile)

    doLast {
        val locales =
            (resDir.asFile
                    .listFiles()
                    ?.filter {
                        it.nameWithoutExtension.startsWith("values-") &&
                            File(it, "strings.xml").exists()
                    }
                    ?.map { it.nameWithoutExtension.removePrefix("values-") }
                    .orEmpty() +
                    "en") // en is the default locale, its values file has no -en suffix
                .sorted()

        val localesConfig =
            "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n" +
                "<resources>\n" +
                "<string-array name=\"languageCodes\">\n" +
                locales.joinToString("\n") { "  <item>$it</item>" } +
                "\n" +
                "</string-array>\n" +
                "</resources>"

        val target = outputFile.asFile
        target.parentFile?.mkdirs()
        target.bufferedWriter().use { it.write(localesConfig) }
    }
}
