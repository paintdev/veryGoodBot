plugins {
    kotlin("jvm") version "2.4.20"
    id("com.gradleup.shadow") version "9.6.1"
}

tasks.jar {
    manifest {
        attributes(
            "Main-Class" to "gb.paintdev.MainKt"
        )
    }
}

group = "gb.paintdev"
version = "b1.4.0-solar-eclipse-u1"

repositories {
    mavenCentral()
}

dependencies {
    implementation("net.dv8tion:JDA:6.7.0")
    testImplementation(kotlin("test"))
}

kotlin {
    jvmToolchain(26)
}

tasks.test {
    useJUnitPlatform()
}