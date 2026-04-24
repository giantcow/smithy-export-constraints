import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    kotlin("jvm") version "2.3.0"
    `java-library`
    `maven-publish`
}

group = "dev.giantcow.smithy"
version = "0.1.0"

val smithyVersion = "1.69.0"

repositories {
    mavenCentral()
}

dependencies {
    compileOnly("software.amazon.smithy:smithy-build:$smithyVersion")
    compileOnly("software.amazon.smithy:smithy-model:$smithyVersion")
    testImplementation("software.amazon.smithy:smithy-build:$smithyVersion")
    testImplementation("software.amazon.smithy:smithy-model:$smithyVersion")
    testImplementation(kotlin("test"))
}

kotlin {
    jvmToolchain(21)

    compilerOptions {
        // Smithy is still on 17
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

tasks.withType<JavaCompile>().configureEach {
    options.release.set(17)
}

tasks.test {
    useJUnitPlatform()
}

publishing {
    publications {
        create<MavenPublication>("gpr") {
            from(components["java"])
        }
    }

    repositories {
        maven {
            name = "GitHubPackages"
            url = uri("https://maven.pkg.github.com/giantcow/smithy-export-constraints")
            credentials {
                username = project.findProperty("gpr.user") as String? ?: System.getenv("USERNAME")
                password = project.findProperty("gpr.key") as String? ?: System.getenv("TOKEN")
            }
        }
    }
}
