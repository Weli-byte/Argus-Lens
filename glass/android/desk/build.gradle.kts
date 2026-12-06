// Masaüstü "telefon": gerçek glass.core çekirdeğini JVM'de çalıştırır, relay'e telefon olarak bağlanır.
// Gerçek telefon olmadan sürüş/dikkat kararlarını simülasyonda izlemek için (tools/fake_sensors.py).
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    kotlin("jvm")
    application
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin { compilerOptions { jvmTarget.set(JvmTarget.JVM_17) } }

dependencies { implementation(project(":core")) }

application {
    mainClass.set("glass.desk.MainKt")
    applicationName = "desk"
}
