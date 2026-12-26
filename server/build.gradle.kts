plugins {
    application
    id("org.jetbrains.kotlin.jvm") version "2.1.20"
    id("org.jetbrains.kotlin.plugin.serialization") version "2.1.20"
}
kotlin { jvmToolchain(17) }
application { mainClass.set("app.keevo.server.MainKt") }
distributions {
    main {
        contents {
            from("tools/keevo_backup.py") { into("tools") }
            from(listOf("deploy/keevo.service", "deploy/server.env.example")) { into("deploy") }
        }
    }
}
dependencies {
    implementation(project(":core"))
    implementation("io.ktor:ktor-server-netty:3.1.3")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.8.1")
    implementation("org.xerial:sqlite-jdbc:3.51.3.0")
    runtimeOnly("org.slf4j:slf4j-simple:2.0.17")
    testImplementation("io.ktor:ktor-server-test-host:3.1.3")
    testImplementation("junit:junit:4.13.2")
}
