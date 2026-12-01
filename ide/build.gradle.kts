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

    // 纯 JVM 的单测（如 ToolText 的搜串规则）不需要跑平台，但与 core 一致用 JUnit 5；
    // 平台测试框架的 JUnit5TestSessionListener 仍然直接引用 junit.framework.TestCase，
    // 所以 JUnit 4 也必须留在测试 classpath 上。
    testImplementation("org.junit.jupiter:junit-jupiter:5.11.4")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
    testImplementation("junit:junit:4.13.2")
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

tasks.test {
    useJUnitPlatform()
}

kotlin {
    jvmToolchain(21)
}
