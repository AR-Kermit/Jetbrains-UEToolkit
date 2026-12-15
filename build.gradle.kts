// Online development path. The offline build used for this machine is tools/build.py, which compiles with the
// JBR shipped inside the installed Rider and does not need Gradle or network access.
plugins {
    id("java")
    id("org.jetbrains.intellij.platform") version "2.10.5"
}

group = "com.uecpp"
val pluginDescriptor = file("src/main/resources/META-INF/plugin.xml").readText()
version = pluginDescriptor.substringAfter("<version>").substringBefore("</version>").trim()

repositories {
    mavenCentral()
    intellijPlatform {
        defaultRepositories()
    }
}

dependencies {
    intellijPlatform {
        // Adjust to the exact Rider build when a newer one is used: "2026.3" resolves to the latest 2026.3.x.
        rider("2026.3")
        testFramework(org.jetbrains.intellij.platform.gradle.TestFrameworkType.Platform)
    }
}

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(21)
    }
}

intellijPlatform {
    pluginConfiguration {
        id = pluginDescriptor.substringAfter("<id>").substringBefore("</id>").trim()
        name = "UE Toolkit"
        version = project.version.toString()
        ideaVersion {
            sinceBuild = "263"
            untilBuild = "263.*"
        }
        vendor {
            name = "AR_Kermit"
        }
    }
    buildSearchableOptions = false
}

tasks {
    test {
        useJUnitPlatform()
    }
}

tasks.named<ProcessResources>("processResources") {
    // icons live in src/main/resources/icons, plugin.xml declares them with the /icons prefix
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
}
