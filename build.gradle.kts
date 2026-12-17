// For the standalone offline build with Rider's JBR, see tools/build.py.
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
        val riderHome = providers.gradleProperty("riderHome").orNull
        if (riderHome != null) {
            local(file(riderHome))
        } else {
            rider("2024.3") { useInstaller = false }
        }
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
    from("LICENSE") { into("META-INF") }
    // icons live in src/main/resources/icons, plugin.xml declares them with the /icons prefix
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
}
