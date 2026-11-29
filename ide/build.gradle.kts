import org.jetbrains.intellij.platform.gradle.TestFrameworkType

plugins {
    id("java")
    kotlin("jvm")
    kotlin("plugin.compose")
    id("org.jetbrains.intellij.platform")
}

repositories {
    mavenCentral()
    intellijPlatform {
        defaultRepositories()
    }
}

dependencies {
    implementation(project(":core"))

    intellijPlatform {
        intellijIdeaCommunity("2025.2")
        bundledPlugin("com.intellij.java")
        testFramework(TestFrameworkType.Platform)
        // 引入平台自带的 Compose 运行时与 Jewel UI 组件（2025.1+ 提供）。
        composeUI()
        // Jewel 的 Markdown 渲染组件，composeUI() 默认不包含。
        bundledModule("intellij.platform.jewel.markdown.core")
        bundledModule("intellij.platform.jewel.markdown.ideLafBridgeStyling")
    }
}

intellijPlatform {
    pluginConfiguration {
        ideaVersion {
            sinceBuild = "242"
        }
    }
}

tasks.named("buildSearchableOptions") {
    enabled = false
}

kotlin {
    jvmToolchain(21)
}
