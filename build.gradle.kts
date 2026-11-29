plugins {
    java
    kotlin("jvm") version "2.2.20" apply false
    kotlin("plugin.compose") version "2.2.20" apply false
    id("org.jetbrains.intellij.platform") version "2.19.0" apply false
}

allprojects {
    group = "com.example"
    version = "1.0-SNAPSHOT"
}

tasks.named("classes") {
    dependsOn(":core:classes", ":ide:classes")
}

tasks.named("test") {
    dependsOn(":core:test", ":ide:test")
}
