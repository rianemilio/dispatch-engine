plugins {
  id("org.springframework.boot") version "4.2.1"
}

dependencies {
  implementation(platform(org.springframework.boot.gradle.plugin.SpringBootPlugin.BOM_COORDINATES))
  implementation("org.springframework.boot:spring-boot-starter-webmvc")
  implementation("org.springframework.boot:spring-boot-starter-jdbc")
  implementation("org.springframework.boot:spring-boot-starter-flyway")
  implementation("org.springframework.boot:spring-boot-starter-security-oauth2-resource-server")
  implementation("org.springframework.boot:spring-boot-starter-validation")
  implementation("org.flywaydb:flyway-database-postgresql")
  implementation("com.github.kagkarlsson:db-scheduler:17.3.0")
  runtimeOnly("org.postgresql:postgresql")

  testImplementation(platform("org.testcontainers:testcontainers-bom:2.0.5"))
  testImplementation("org.springframework.boot:spring-boot-starter-test")
  testImplementation("org.testcontainers:testcontainers-postgresql")
  testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.withType<Test>().configureEach {
  // Testcontainers finds Docker on its own; with rootless Podman we point it at the user socket.
  val podmanSocket = file("/run/user/${System.getenv("UID") ?: "1000"}/podman/podman.sock")
  if (System.getenv("DOCKER_HOST") == null && podmanSocket.exists()) {
    environment("DOCKER_HOST", "unix://${podmanSocket.path}")
    environment("TESTCONTAINERS_RYUK_DISABLED", "true")
  }
}
