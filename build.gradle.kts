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
        // Compile against the oldest supported API, including for local development.
        rider("2024.3")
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
            sinceBuild = pluginDescriptor.substringAfter("since-build=\"").substringBefore('"')
            untilBuild = pluginDescriptor.substringAfter("until-build=\"").substringBefore('"')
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
