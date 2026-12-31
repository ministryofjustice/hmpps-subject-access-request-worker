plugins {
  id("uk.gov.justice.hmpps.gradle-spring-boot") version "11.1.7"
  kotlin("plugin.spring") version "2.5.0"
  kotlin("plugin.jpa") version "2.5.0"
}

configurations {
  testImplementation { exclude(group = "org.junit.vintage") }
}

dependencyCheck {
  suppressionFiles.add("hmpps-sar-worker-suppressions.xml")
}

// okhttp only used by the AWS SDK kotlin library so okay to pin
ext["okhttp.version"] = "5.0.0-alpha.14"
ext["kotlin-coroutines.version"] = "1.11.0"

// Keep these versions pinned when running useLatestVersions.
val pdfboxVersion = ":2.0.37"
val jsoupVersion = ":1.23.2"
val pngjVersion = ":2.1.2.1"

dependencies {
  implementation("uk.gov.justice.service.hmpps:hmpps-kotlin-spring-boot-starter:3.1.0")
  implementation("uk.gov.justice.service.hmpps:hmpps-subject-access-request-lib:2.12.4")
  implementation("org.springframework.boot:spring-boot-starter-webclient")
  implementation("org.springframework.boot:spring-boot-starter-webflux")
  implementation("org.springframework.boot:spring-boot-starter-data-jpa")
  implementation("org.springframework.boot:spring-boot-starter-flyway")
  implementation("org.json:json:20261213")
  implementation("org.jetbrains.kotlinx:kotlinx-coroutines-reactor")
  implementation("com.itextpdf:itext7-core:9.8.2")
  implementation("com.itextpdf:html2pdf:6.3.4")
  implementation("org.springframework.boot:spring-boot-starter-mustache")
  implementation("org.springframework.boot:spring-boot-jackson2")
  implementation("com.github.spullara.mustache.java:compiler:0.9.14")
  implementation("com.github.jknack:handlebars:4.6.1")
  implementation("org.apache.commons:commons-lang3:3.22.0")
  implementation("com.fasterxml.jackson.dataformat:jackson-dataformat-yaml:2.23.1")
  implementation("io.sentry:sentry-spring-boot-4:8.69.1")
  implementation("io.sentry:sentry-logback:8.69.1")
  implementation("commons-io:commons-io:2.22.0")
  implementation("aws.sdk.kotlin:s3:1.10.2")
  implementation("org.springdoc:springdoc-openapi-starter-webmvc-ui:3.2.1")
  // Temporarily pin swagger-ui for dompurify issues CVE-2026-11680(2-4)
  constraints {
    implementation("org.webjars:swagger-ui:5.34.1")
  }

  runtimeOnly("org.flywaydb:flyway-core")
  runtimeOnly("com.h2database:h2:2.6.260")
  runtimeOnly("org.postgresql:postgresql:42.7.15")
  runtimeOnly("org.flywaydb:flyway-database-postgresql")
  implementation("org.apache.commons:commons-csv:1.14.1")
  implementation("com.fasterxml.jackson.module:jackson-module-kotlin:2.23.1")
  implementation("com.github.ben-manes.caffeine:caffeine:3.3.1")
  implementation("net.javacrumbs.shedlock:shedlock-provider-jdbc-template:7.13.0")
  implementation("com.openhtmltopdf:openhtmltopdf-pdfbox:1.0.10")

  // Override versions to address CVE-2026-33929
  implementation("org.apache.pdfbox:pdfbox$pdfboxVersion")
  implementation("org.apache.pdfbox:fontbox$pdfboxVersion")
  implementation("org.apache.pdfbox:xmpbox$pdfboxVersion")
  implementation("org.jsoup:jsoup$jsoupVersion")
  implementation("com.alexdupre:pngj$pngjVersion")

  testImplementation("uk.gov.justice.service.hmpps:hmpps-kotlin-spring-boot-starter-test:3.1.0")
  testImplementation("org.springframework.boot:spring-boot-starter-data-jpa-test")
  testImplementation("org.springframework.boot:spring-boot-starter-webclient-test")
  testImplementation("org.springframework.boot:spring-boot-starter-webflux-test")
  testImplementation("org.wiremock:wiremock-standalone:3.13.3")
  testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test")
  testImplementation("com.opencsv:opencsv:5.12.0")
  testImplementation("org.testcontainers:testcontainers:2.0.5")
  testImplementation("org.testcontainers:junit-jupiter:1.21.4")
}

kotlin {
  jvmToolchain(25)
}

springBoot {
  mainClass.set("uk.gov.justice.digital.hmpps.subjectaccessrequestworker.SubjectAccessRequestWorkerKt")
}

tasks {
  register<JavaExec>("pdfVolumePoc") {
    group = "verification"
    description = "Assemble ordered local PDF partials into size-limited volumes (offline POC)"
    classpath = sourceSets["test"].runtimeClasspath
    mainClass = "uk.gov.justice.digital.hmpps.subjectaccessrequestworker.poc.PdfVolumePocKt"
  }
  withType<org.jetbrains.kotlin.gradle.tasks.KotlinCompile> {
    compilerOptions.jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_25
  }
  register<BacklogRequestImport>("importBacklog") {
    group = "backlog"
    description = "Import SAR backlog requests from a CSV input file"
    classpath = sourceSets["main"].runtimeClasspath
    mainClass = "uk.gov.justice.digital.hmpps.subjectaccessrequestworker.backlog.utils.BacklogRequestImporterKt"
    environment = mapOf(
      "IMPORT_REPORT_CSV" to project.rootDir.resolve("src/main/resources/backlog-import-results.csv"),
      "ERROR_LOG" to project.rootDir.resolve("src/main/resources/backlog-import-errors.csv"),
    )
  }
}

abstract class BacklogRequestImport : JavaExec() {
  private lateinit var token: String
  private lateinit var csv: String
  private lateinit var version: String
  private var env: String? = null

  @Option(
    option = "token",
    description = "preprod auth token",
  )
  fun setToken(token: String) {
    this.token = token
  }

  @Option(
    option = "csv",
    description = "Input CSV file of requests to import",
  )
  fun setCsv(csv: String) {
    this.csv = csv
  }

  @Option(
    option = "importVersion",
    description = "The version to assign to the imported requests",
  )
  fun setVersion(version: String) {
    this.version = version
  }

  @Option(
    option = "env",
    description = "target env for the script",
  )
  fun setEnv(env: String) {
    this.env = env
  }

  @Input
  fun getToken(): String = token

  @Input
  fun getCsv(): String = csv

  @Input
  fun getVersion(): String = version

  @Optional
  @Input
  fun getEnv(): String? = env

  @TaskAction
  fun import() {
    args(this.version, this.csv, this.token, this.env ?: "dev")
  }
}
