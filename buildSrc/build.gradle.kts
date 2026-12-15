plugins { `java-library` }

dependencies {
    implementation("org.ow2.asm:asm:9.9")
    testImplementation(libs.junit)
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

// Build tooling participates in ordinary app verification and assembly.
tasks.named("jar") { dependsOn(tasks.test) }
