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
        // 必须与「实际安装并运行插件的 IDE」保持同一 build：Compose/Jewel 的平台内部 API
        // 在小版本之间也会变签名（例如 2025.2.4 给 List.Unordered.create 加了 markerMinWidth），
        // 编译目标落后就会在运行时抛 NoSuchMethodError。
        intellijIdeaCommunity("2025.2.4")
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
            // 代码按 2025.2.4（252.27397）的 Jewel 桥接 API 编译，早于该 build 会缺方法。
            sinceBuild = "252.27397"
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
